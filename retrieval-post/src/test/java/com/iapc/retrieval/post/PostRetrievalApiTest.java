package com.iapc.retrieval.post;

import com.iapc.retrieval.post.candidates.Candidate;
import com.iapc.retrieval.post.candidates.CandidateSource;
import com.iapc.retrieval.post.rerank.FakeTei;
import com.iapc.retrieval.post.stitch.NeighborSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The whole service through HTTP, with a fake retrieval-pre (20 candidates) and a fake reranker container. */
@SpringBootTest(properties = {"eureka.client.enabled=false", "app.top-k=5",
        "spring.datasource.url=jdbc:postgresql://localhost:1/none"}) // no database: the neighbors come from a fake
@AutoConfigureMockMvc
class PostRetrievalApiTest {

    static final FakeTei TEI = start();

    static FakeTei start() {
        try {
            return new FakeTei();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @AfterAll
    static void stop() {
        TEI.close();
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("app.reranker.url", TEI::url);
    }

    @TestConfiguration
    static class FakeRetrievalPre {
        @Bean
        @Primary
        CandidateSource fakeRetrievalPre() {
            return (query, k, filters) -> {
                List<Candidate> chunks = new ArrayList<>();
                for (int i = 0; i < k; i++) { // the matching chunk comes last from the vector search
                    String text = i == k - 1 ? "A lost laptop must be reported within one hour." : "Filler text " + i;
                    chunks.add(new Candidate("id" + i, "doc", 1, i, 1, "", "doc.pdf", text, 0.9 - i * 0.01, null));
                }
                return new CandidateSource.Candidates(query, chunks);
            };
        }

        @Bean
        @Primary
        NeighborSource fakeNeighbors() {
            return (docId, version, from, to) -> {
                java.util.Map<Integer, String> m = new java.util.TreeMap<>();
                for (int i = Math.max(0, from); i <= Math.min(to, 19); i++) {
                    m.put(i, i == 19 ? "A lost laptop must be reported within one hour." : "Filler text " + i);
                }
                return m;
            };
        }
    }

    @Autowired MockMvc mvc;

    @Test
    void top20AreRerankedDownToTop5() throws Exception {
        TEI.mode = FakeTei.Mode.OK;
        mvc.perform(get("/api/search").param("q", "lost laptop reported"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.candidates").value(20))
                .andExpect(jsonPath("$.reranked").value(true))
                .andExpect(jsonPath("$.results.length()").value(5))
                .andExpect(jsonPath("$.results[0].originalRank").value(20))
                .andExpect(jsonPath("$.results[0].rerankScore").isNumber())
                .andExpect(jsonPath("$.latencyMs.rerank").isNumber())
                .andExpect(jsonPath("$.rerankerModel").value("cross-encoder/ms-marco-MiniLM-L6-v2@abc123"))
                // Task 2: the best hit (chunk 19, the last one) is glued to chunk 18 only
                .andExpect(jsonPath("$.context.passages[0].firstChunk").value(18))
                .andExpect(jsonPath("$.context.passages[0].lastChunk").value(19))
                .andExpect(jsonPath("$.context.tokens").isNumber())
                .andExpect(jsonPath("$.context.tokenBudget").value(1500));
    }

    @Test
    void stitchCanBeSwitchedOffPerRequest() throws Exception {
        mvc.perform(get("/api/search").param("q", "lost laptop").param("stitch", "false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.context").doesNotExist());
    }

    @Test
    void failingRerankerKeepsTheVectorOrder() throws Exception {
        TEI.mode = FakeTei.Mode.ERROR;
        mvc.perform(get("/api/search").param("q", "lost laptop reported"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reranked").value(false))
                .andExpect(jsonPath("$.fallbackReason").exists())
                .andExpect(jsonPath("$.results[0].originalRank").value(1))
                .andExpect(jsonPath("$.results.length()").value(5));
        TEI.mode = FakeTei.Mode.OK;
    }

    @Test
    void rerankCanBeSwitchedOffPerRequest() throws Exception {
        mvc.perform(get("/api/search").param("q", "lost laptop").param("rerank", "false").param("k", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reranked").value(false))
                .andExpect(jsonPath("$.results.length()").value(3));
    }
}
