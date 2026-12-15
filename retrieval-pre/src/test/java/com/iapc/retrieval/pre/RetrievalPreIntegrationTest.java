package com.iapc.retrieval.pre;

import com.iapc.retrieval.pre.search.SearchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The search with filters on a real Postgres + pgvector, with a few chunks written straight into the store. */
@Testcontainers
@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "spring.ai.model.embedding=none",
        "spring.ai.vectorstore.pgvector.initialize-schema=true",
        "spring.ai.vectorstore.pgvector.dimensions=8"})
@AutoConfigureMockMvc
class RetrievalPreIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @TestConfiguration
    static class FakeModelConfig {
        @Bean
        @Primary
        FakeEmbeddingModel fakeEmbeddingModel() {
            return new FakeEmbeddingModel();
        }
    }

    @Autowired VectorStore vectorStore;
    @Autowired SearchService search;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;

    static Document chunk(String docId, String type, int version, boolean latest, int page, String text) {
        return Document.builder().text(text).metadata(Map.of("doc_id", docId, "source", docId, "source_type", type,
                "version", version, "is_latest", latest, "page", page, "chunk_index", page - 1)).build();
    }

    @BeforeEach
    void data() {
        jdbc.update("delete from vector_store");
        vectorStore.add(List.of(
                chunk("password-policy", "file", 1, true, 1, "Passwords have at least 14 characters."),
                chunk("password-policy", "file", 1, true, 2, "Passwords are changed after an incident."),
                chunk("web-remote-work", "web", 1, false, 1, "Passwords for remote work: two days per week."),
                chunk("web-remote-work", "web", 2, true, 1, "Passwords for remote work: four days per week."),
                chunk("pdf-backup", "pdf", 1, true, 3, "Passwords of the backup server are in the vault.")));
    }

    /** "doc_id#version" of every hit. */
    private List<String> docIds(List<String> filter) {
        return search.search("passwords", 20, filter).hits().stream().map(h -> h.get("docId") + "#" + h.get("version")).toList();
    }

    @Test
    void nullFilterIsTheStandardSearchOverLatestVersions() {
        assertThat(docIds(null)).containsExactlyInAnyOrder("password-policy#1", "password-policy#1",
                "web-remote-work#2", "pdf-backup#1");
    }

    @Test
    void singleField() {
        assertThat(docIds(List.of("source_type:eq:web"))).containsExactly("web-remote-work#2");
    }

    @Test
    void orInsideOneParameter() {
        assertThat(docIds(List.of("source_type:eq:web|source_type:eq:pdf")))
                .containsExactlyInAnyOrder("web-remote-work#2", "pdf-backup#1");
    }

    @Test
    void andBetweenParameters() {
        assertThat(docIds(List.of("source_type:in:file,pdf", "page:gte:2")))
                .containsExactlyInAnyOrder("password-policy#1", "pdf-backup#1");
    }

    @Test
    void explicitVersionReturnsTheOldContent() {
        assertThat(docIds(List.of("doc_id:eq:web-remote-work", "version:eq:1"))).containsExactly("web-remote-work#1");
    }

    @Test
    void invalidFilterGives400WithTheValidFields() throws Exception {
        mvc.perform(get("/api/search").param("q", "passwords").param("filter", "colour:eq:red"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Unknown filter field 'colour'"))
                .andExpect(jsonPath("$.validFields.page").value("number: eq, ne, gt, gte, lt, lte, in, nin"))
                .andExpect(jsonPath("$.validFields.source_type").exists());
    }

    @Test
    void injectionGives400AndTheTableIsUntouched() throws Exception {
        mvc.perform(get("/api/search").param("q", "x").param("filter", "doc_id:eq:x\" || $.page > 0 || \""))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select count(*) from vector_store", Integer.class)).isEqualTo(5);
    }

    @Test
    void searchEndpointEchoesTheFilter() throws Exception {
        mvc.perform(get("/api/search").param("q", "passwords").param("filter", "source_type:eq:web|source_type:eq:pdf")
                        .param("filter", "page:gte:1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.filter").value("(source_type eq web OR source_type eq pdf) AND page gte 1"))
                .andExpect(jsonPath("$.hits.length()").value(2));
    }

    // ---------- Task 2: query normalization ----------

    @Test
    void theNormalizedQueryIsSearchedAndTheOriginalIsKept() throws Exception {
        mvc.perform(get("/api/search").param("q", "  Hi, please tell me about   passwords???  "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.originalQuery").value("  Hi, please tell me about   passwords???  "))
                .andExpect(jsonPath("$.query").value("about passwords"))
                .andExpect(jsonPath("$.normalization").isArray())
                .andExpect(jsonPath("$.hits.length()").value(4));
    }

    @Test
    void aQueryWithNothingLeftIsRefused() throws Exception {
        mvc.perform(get("/api/search").param("q", " ?!? "))
                .andExpect(status().isBadRequest());
    }
}
