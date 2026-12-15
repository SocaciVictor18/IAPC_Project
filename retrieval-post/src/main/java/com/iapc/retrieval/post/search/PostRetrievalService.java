package com.iapc.retrieval.post.search;

import com.iapc.retrieval.post.candidates.Candidate;
import com.iapc.retrieval.post.candidates.CandidateSource;
import com.iapc.retrieval.post.config.PostProperties;
import com.iapc.retrieval.post.rerank.CrossEncoderReranker;
import com.iapc.retrieval.post.rerank.RerankResult;
import com.iapc.retrieval.post.stitch.NeighborStitcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Story 4: top-N candidates from retrieval-pre -> cross-encoder rerank -> top-k -> neighbor stitching. */
@Service
public class PostRetrievalService {

    private static final Logger log = LoggerFactory.getLogger(PostRetrievalService.class);

    private final CandidateSource source;
    private final CrossEncoderReranker reranker;
    private final NeighborStitcher stitcher;
    private final PostProperties props;

    public PostRetrievalService(CandidateSource source, CrossEncoderReranker reranker, NeighborStitcher stitcher,
                                PostProperties props) {
        this.source = source;
        this.reranker = reranker;
        this.stitcher = stitcher;
        this.props = props;
    }

    public Map<String, Object> search(String query, Integer k, List<String> filters, boolean rerank, boolean stitch) {
        int topK = Math.min(Math.max(k == null ? props.getTopK() : k, 1), props.getCandidates());
        long start = System.nanoTime();
        CandidateSource.Candidates found = source.search(query, props.getCandidates(), filters);
        long retrievalMs = (System.nanoTime() - start) / 1_000_000;

        RerankResult rr = rerank ? reranker.rerank(found.query(), found.chunks())
                : new RerankResult(found.chunks(), false, "rerank=false", 0, reranker.model());
        List<Candidate> top = rr.candidates().subList(0, Math.min(topK, rr.candidates().size()));

        long stitchStart = System.nanoTime();
        NeighborStitcher.StitchResult context = stitch ? stitcher.stitch(top, props.getStitch().getTokenBudget()) : null;
        long stitchMs = stitch ? (System.nanoTime() - stitchStart) / 1_000_000 : 0;
        long totalMs = (System.nanoTime() - start) / 1_000_000;
        log.info("Post-retrieval q='{}' candidates={} reranked={} top={} retrieval={}ms rerank={}ms",
                found.query(), found.chunks().size(), rr.reranked(), top.size(), retrievalMs, rr.latencyMs());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("query", found.query());
        out.put("candidates", found.chunks().size());
        out.put("reranked", rr.reranked());
        if (rr.fallbackReason() != null) {
            out.put("fallbackReason", rr.fallbackReason());
        }
        out.put("rerankerModel", rr.model());
        out.put("latencyMs", new Latency(retrievalMs, rr.latencyMs(), stitchMs, totalMs));
        out.put("results", results(top, found.chunks()));
        if (context != null) {
            out.put("context", context); // Task 2: the passages to give to the LLM
        }
        return out;
    }

    /** Each result with its rank now and its rank before reranking, so the effect is visible. */
    static List<Map<String, Object>> results(List<Candidate> top, List<Candidate> original) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (int i = 0; i < top.size(); i++) {
            Candidate c = top.get(i);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("rank", i + 1);
            m.put("originalRank", originalRank(c, original));
            m.put("docId", c.docId());
            m.put("version", c.version());
            m.put("chunkIndex", c.chunkIndex());
            m.put("page", c.page());
            m.put("section", c.section());
            m.put("source", c.source());
            m.put("vectorScore", c.score());
            m.put("rerankScore", c.rerankScore());
            m.put("text", c.text());
            out.add(m);
        }
        return out;
    }

    /** Time spent in ms: the vector search (retrieval-pre), the reranking, the stitching and the whole request. */
    public record Latency(long retrieval, long rerank, long stitch, long total) {
    }

    static int originalRank(Candidate c, List<Candidate> original) {
        for (int i = 0; i < original.size(); i++) {
            if (original.get(i).id().equals(c.id())) {
                return i + 1;
            }
        }
        return 0;
    }
}
