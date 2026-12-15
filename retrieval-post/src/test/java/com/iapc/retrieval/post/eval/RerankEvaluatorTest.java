package com.iapc.retrieval.post.eval;

import com.iapc.retrieval.post.candidates.Candidate;
import com.iapc.retrieval.post.candidates.CandidateSource;
import com.iapc.retrieval.post.config.PostProperties;
import com.iapc.retrieval.post.rerank.CrossEncoderReranker;
import com.iapc.retrieval.post.rerank.FakeTei;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RerankEvaluatorTest {

    static FakeTei tei;

    @BeforeAll
    static void start() throws Exception {
        tei = new FakeTei();
    }

    @AfterAll
    static void stop() {
        tei.close();
    }

    static Candidate c(String id, String docId, String text) {
        return new Candidate(id, docId, 1, 0, 1, "", docId + ".pdf", text, 0.5, null);
    }

    /** Vector search that puts the right answer low: 4th for t1, 2nd for t2. */
    static final List<String> FILTERS_SEEN = new ArrayList<>();
    static final CandidateSource SOURCE = (query, k, filters) -> {
        FILTERS_SEEN.addAll(filters);
        if (query.contains("laptop")) {
            return new CandidateSource.Candidates(query, List.of(
                    c("1", "other", "Laptops are company property."),
                    c("2", "other", "Do what the policy says."),
                    c("3", "devices", "Lock the laptop screen."),
                    c("4", "devices", "A lost laptop must be reported within one hour."),
                    c("5", "other", "Nothing here.")));
        }
        return new CandidateSource.Candidates(query, List.of(
                c("6", "other", "Old passwords leaked."),
                c("7", "secrets", "Passwords are stored in a vault."),
                c("8", "other", "Unrelated text.")));
    };

    static RerankEvaluator evaluator(PostProperties props) {
        props.getReranker().setUrl(tei.url());
        props.setGoldenSet("classpath:eval/test-golden-set.json");
        return new RerankEvaluator(SOURCE, new CrossEncoderReranker(props), props, new DefaultResourceLoader());
    }

    @Test
    void rerankingImprovesMrrOnTheGoldenSet() {
        Map<String, Object> result = evaluator(new PostProperties()).evaluate();

        assertThat(result).containsEntry("questions", 2).containsEntry("k", 3).containsEntry("rerankFallbacks", 0);
        // without rerank: t1 relevant at rank 4 (outside k=3) -> 0, t2 at rank 2 -> 0.5. MRR 0.25, recall 0.5
        assertThat(result.get("withoutRerank")).isEqualTo(new RerankEvaluator.Metrics(0.25, 0.5));
        // with rerank both are first: MRR 1, recall 1
        assertThat(result.get("withRerank")).isEqualTo(new RerankEvaluator.Metrics(1.0, 1.0));
        assertThat(FILTERS_SEEN).contains("source_type:eq:file");
    }

    @Test
    void firstRelevantIgnoresResultsAfterK() {
        GoldenSet.Question q = new GoldenSet.Question("x", "q", List.of(new GoldenSet.Relevant("d", "Answer  HERE")));
        List<Candidate> ranked = List.of(c("1", "d", "no"), c("2", "e", "answer here"), c("3", "d", "the answer\nhere"));

        assertThat(RerankEvaluator.firstRelevant(q, ranked, 3)).isEqualTo(3); // doc must match, spaces/case ignored
        assertThat(RerankEvaluator.firstRelevant(q, ranked, 2)).isZero();
    }

    @Test
    void theRealGoldenSetIsValid() {
        GoldenSet gs = new RerankEvaluator(SOURCE, null, new PostProperties(), new DefaultResourceLoader()).goldenSet();

        assertThat(gs.questions()).hasSizeGreaterThanOrEqualTo(20);
        assertThat(gs.questions()).allSatisfy(q -> {
            assertThat(q.question()).isNotBlank();
            assertThat(q.relevant()).isNotEmpty();
        });
        assertThat(gs.questions()).extracting(GoldenSet.Question::id).doesNotHaveDuplicates();
    }
}
