package com.iapc.retrieval.post.rerank;

import com.iapc.retrieval.post.candidates.Candidate;
import com.iapc.retrieval.post.config.PostProperties;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CrossEncoderRerankerTest {

    static FakeTei tei;

    @BeforeAll
    static void start() throws Exception {
        tei = new FakeTei();
    }

    @AfterAll
    static void stop() {
        tei.close();
    }

    @BeforeEach
    void reset() {
        tei.mode = FakeTei.Mode.OK;
    }

    static Candidate c(String id, String text) {
        return new Candidate(id, "doc", 1, 0, 1, "", "doc.pdf", text, 0.5, null);
    }

    // vector order: the best answer is last
    static final List<Candidate> CANDIDATES = List.of(
            c("a", "Passwords are stored in a vault."),
            c("b", "Lock your screen when you leave."),
            c("c", "A lost laptop must be reported within one hour to wipe it remotely."));

    static CrossEncoderReranker reranker(String url, boolean enabled) {
        PostProperties props = new PostProperties();
        props.getReranker().setUrl(url);
        props.getReranker().setEnabled(enabled);
        props.getReranker().setRevision("abc123");
        props.getReranker().setTimeout(Duration.ofMillis(500));
        return new CrossEncoderReranker(props);
    }

    @Test
    void reordersByTheCrossEncoderScore() {
        RerankResult r = reranker(tei.url(), true).rerank("what to do with a lost laptop", CANDIDATES);

        assertThat(r.reranked()).isTrue();
        assertThat(r.candidates()).extracting(Candidate::id).first().isEqualTo("c");
        assertThat(r.candidates().getFirst().rerankScore()).isGreaterThan(r.candidates().get(1).rerankScore());
        assertThat(r.candidates()).hasSize(3);
        assertThat(r.model()).isEqualTo("cross-encoder/ms-marco-MiniLM-L6-v2@abc123");
    }

    @Test
    void serverErrorKeepsTheOriginalOrder() {
        tei.mode = FakeTei.Mode.ERROR;

        RerankResult r = reranker(tei.url(), true).rerank("lost laptop", CANDIDATES);

        assertThat(r.reranked()).isFalse();
        assertThat(r.fallbackReason()).contains("500");
        assertThat(r.candidates()).isEqualTo(CANDIDATES);
    }

    @Test
    void slowRerankerTimesOutAndKeepsTheOriginalOrder() {
        tei.mode = FakeTei.Mode.SLOW;

        RerankResult r = reranker(tei.url(), true).rerank("lost laptop", CANDIDATES);

        assertThat(r.reranked()).isFalse();
        assertThat(r.candidates()).isEqualTo(CANDIDATES);
        assertThat(r.latencyMs()).isBetween(400L, 1400L); // stopped at the 500 ms timeout, not after 1.5 s
    }

    @Test
    void rerankerDownKeepsTheOriginalOrder() {
        RerankResult r = reranker("http://127.0.0.1:1", true).rerank("lost laptop", CANDIDATES);

        assertThat(r.reranked()).isFalse();
        assertThat(r.candidates()).isEqualTo(CANDIDATES);
    }

    @Test
    void wrongAnswerKeepsTheOriginalOrder() {
        tei.mode = FakeTei.Mode.WRONG_COUNT;

        RerankResult r = reranker(tei.url(), true).rerank("lost laptop", CANDIDATES);

        assertThat(r.reranked()).isFalse();
        assertThat(r.fallbackReason()).contains("expected 3 scores");
    }

    @Test
    void disabledRerankerIsNotCalled() {
        int before = tei.calls;

        RerankResult r = reranker(tei.url(), false).rerank("lost laptop", CANDIDATES);

        assertThat(r.reranked()).isFalse();
        assertThat(r.fallbackReason()).isEqualTo("reranker disabled");
        assertThat(tei.calls).isEqualTo(before);
    }
}
