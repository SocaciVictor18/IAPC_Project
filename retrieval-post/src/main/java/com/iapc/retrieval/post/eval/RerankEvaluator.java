package com.iapc.retrieval.post.eval;

import com.iapc.retrieval.post.candidates.Candidate;
import com.iapc.retrieval.post.candidates.CandidateSource;
import com.iapc.retrieval.post.config.PostProperties;
import com.iapc.retrieval.post.rerank.CrossEncoderReranker;
import com.iapc.retrieval.post.rerank.RerankResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Story 4 Task 1: does the reranker help? For every golden question the same top-N candidates are scored twice:
 * in the vector order and in the reranked order. Metrics on the first k results:
 * MRR = mean of 1/rank of the first relevant result, recall@k = share of questions with a relevant result in the top k.
 */
@Service
public class RerankEvaluator {

    private static final Logger log = LoggerFactory.getLogger(RerankEvaluator.class);

    private final CandidateSource source;
    private final CrossEncoderReranker reranker;
    private final PostProperties props;
    private final ResourceLoader resources;
    private final JsonMapper json = JsonMapper.builder().build();

    public RerankEvaluator(CandidateSource source, CrossEncoderReranker reranker, PostProperties props,
                           ResourceLoader resources) {
        this.source = source;
        this.reranker = reranker;
        this.props = props;
        this.resources = resources;
    }

    public GoldenSet goldenSet() {
        try (InputStream in = resources.getResource(props.getGoldenSet()).getInputStream()) {
            return json.readValue(in, GoldenSet.class);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read the golden set " + props.getGoldenSet(), e);
        }
    }

    public Map<String, Object> evaluate() {
        GoldenSet gs = goldenSet();
        int k = gs.k() > 0 ? gs.k() : props.getTopK();
        List<Map<String, Object>> perQuestion = new ArrayList<>();
        double rrBefore = 0;
        double rrAfter = 0;
        int hitBefore = 0;
        int hitAfter = 0;
        int fallbacks = 0;
        long rerankMs = 0;
        for (GoldenSet.Question q : gs.questions()) {
            CandidateSource.Candidates found = source.search(q.question(), props.getCandidates(), gs.filter());
            RerankResult rr = reranker.rerank(found.query(), found.chunks());
            int before = firstRelevant(q, found.chunks(), k);
            int after = firstRelevant(q, rr.candidates(), k);
            rrBefore += before == 0 ? 0 : 1.0 / before;
            rrAfter += after == 0 ? 0 : 1.0 / after;
            hitBefore += before == 0 ? 0 : 1;
            hitAfter += after == 0 ? 0 : 1;
            fallbacks += rr.reranked() ? 0 : 1;
            rerankMs += rr.latencyMs();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", q.id());
            row.put("question", q.question());
            row.put("rankWithoutRerank", before == 0 ? null : before);
            row.put("rankWithRerank", after == 0 ? null : after);
            perQuestion.add(row);
        }
        int n = gs.questions().size();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("questions", n);
        out.put("candidates", props.getCandidates());
        out.put("k", k);
        out.put("rerankerModel", reranker.model());
        out.put("withoutRerank", new Metrics(round(rrBefore / n), round((double) hitBefore / n)));
        out.put("withRerank", new Metrics(round(rrAfter / n), round((double) hitAfter / n)));
        out.put("rerankFallbacks", fallbacks);
        out.put("avgRerankLatencyMs", n == 0 ? 0 : rerankMs / n);
        out.put("perQuestion", perQuestion);
        log.info("Golden set: {} questions, MRR {} -> {}, recall@{} {} -> {}, avg rerank {} ms, fallbacks {}", n,
                round(rrBefore / n), round(rrAfter / n), k, round((double) hitBefore / n), round((double) hitAfter / n),
                n == 0 ? 0 : rerankMs / n, fallbacks);
        return out;
    }

    /** 1-based rank of the first relevant result in the top k, 0 if there is none. */
    static int firstRelevant(GoldenSet.Question q, List<Candidate> ranked, int k) {
        for (int i = 0; i < Math.min(k, ranked.size()); i++) {
            if (q.isRelevant(ranked.get(i))) {
                return i + 1;
            }
        }
        return 0;
    }

    public record Metrics(double mrr, double recallAtK) {
    }

    private static double round(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
