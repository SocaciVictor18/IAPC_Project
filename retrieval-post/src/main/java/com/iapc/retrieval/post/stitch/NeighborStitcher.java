package com.iapc.retrieval.post.stitch;

import com.iapc.retrieval.post.candidates.Candidate;
import com.iapc.retrieval.post.config.PostProperties;
import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Story 4 Task 2: a hit alone often misses the sentence before or after it. For every hit the chunks
 * chunk_index-1 and +1 of the SAME document and version are added, adjacent chunks are glued into one passage,
 * and the overlap the chunker repeated at the start of the next chunk is written only once.
 * A token budget limits the whole context: hits first (in rank order), then neighbors while they still fit.
 */
@Component
public class NeighborStitcher {

    private static final Logger log = LoggerFactory.getLogger(NeighborStitcher.class);
    private static final int MIN_OVERLAP = 20;     // shorter common text is a coincidence, not chunk overlap
    private static final int MAX_OVERLAP = 4000;

    private final NeighborSource source;
    private final Encoding tokenizer = Encodings.newDefaultEncodingRegistry().getEncoding(EncodingType.CL100K_BASE);
    private final int window;

    public NeighborStitcher(NeighborSource source, PostProperties props) {
        this.source = source;
        this.window = Math.max(0, props.getStitch().getWindow());
    }

    public StitchResult stitch(List<Candidate> hits, int tokenBudget) {
        // 1. the chunks we may use, per document version (the hits + the neighbors that exist)
        Map<String, Doc> docs = new LinkedHashMap<>();
        for (int rank = 0; rank < hits.size(); rank++) {
            Candidate hit = hits.get(rank);
            Doc doc = docs.computeIfAbsent(key(hit), k -> new Doc(hit.docId(), hit.version()));
            doc.hits.putIfAbsent(index(hit, rank), rank + 1);
            doc.available.put(index(hit, rank), hit.text());
            doc.scores.merge(index(hit, rank), score(hit), Math::max);
        }
        for (Doc doc : docs.values()) {
            if (doc.version != null && !doc.hitsWithRealIndex().isEmpty() && window > 0) {
                int min = doc.hitsWithRealIndex().getFirst() - window;
                int max = doc.hitsWithRealIndex().getLast() + window;
                source.chunks(doc.docId, doc.version, Math.max(0, min), max).forEach(doc.available::putIfAbsent);
            }
        }

        // 2. budget: every hit first (best rank first), then the neighbors of each hit
        int used = 0;
        boolean budgetReached = false;
        List<Pick> order = new ArrayList<>();
        for (int rank = 0; rank < hits.size(); rank++) {
            order.add(new Pick(docs.get(key(hits.get(rank))), index(hits.get(rank), rank)));
        }
        for (Pick p : order) {
            int t = cost(p.doc.available.get(p.index));
            if (p.doc.selected.containsKey(p.index)) {
                continue;
            }
            if (used + t > tokenBudget) {
                budgetReached = true;
                continue;
            }
            p.doc.selected.put(p.index, p.doc.available.get(p.index));
            used += t;
        }
        for (Pick p : order) {
            if (!p.doc.selected.containsKey(p.index) || p.index < 0) {
                continue; // a hit that did not fit, or a hit without chunk_index: no neighbors
            }
            for (int dir : new int[]{-1, 1}) {          // before the hit, then after it
                for (int d = 1; d <= window; d++) {       // step by step, so a passage never has a hole
                    int n = p.index + dir * d;
                    String text = p.doc.available.get(n);
                    if (text == null) {
                        break;                            // first or last chunk of the document
                    }
                    if (p.doc.selected.containsKey(n)) {
                        continue;
                    }
                    int t = cost(text);
                    if (used + t > tokenBudget) {
                        budgetReached = true;
                        break;
                    }
                    p.doc.selected.put(n, text);
                    used += t;
                }
            }
        }

        // 3. consecutive selected chunks of one doc -> one passage
        List<Passage> passages = new ArrayList<>();
        for (Doc doc : docs.values()) {
            List<Integer> run = new ArrayList<>();
            for (int idx : doc.selected.keySet()) {
                if (!run.isEmpty() && (idx != run.getLast() + 1 || idx < 0)) {
                    passages.add(passage(doc, run));
                    run = new ArrayList<>();
                }
                run.add(idx);
            }
            if (!run.isEmpty()) {
                passages.add(passage(doc, run));
            }
        }
        passages.sort((a, b) -> Integer.compare(a.rank(), b.rank()));
        int total = passages.stream().mapToInt(Passage::tokens).sum();
        log.info("Stitched {} hits into {} passages, {} tokens (budget {}{})", hits.size(), passages.size(), total,
                tokenBudget, budgetReached ? ", reached" : "");
        return new StitchResult(passages, total, tokenBudget, budgetReached);
    }

    private Passage passage(Doc doc, List<Integer> run) {
        String text = null;
        List<Integer> hitChunks = new ArrayList<>();
        int rank = Integer.MAX_VALUE;
        Double score = null;
        for (int idx : run) {
            text = text == null ? doc.selected.get(idx) : merge(text, doc.selected.get(idx));
            if (doc.hits.containsKey(idx)) {
                hitChunks.add(idx);
                rank = Math.min(rank, doc.hits.get(idx));
                Double s = doc.scores.get(idx);
                score = score == null || (s != null && s > score) ? s : score;
            }
        }
        return new Passage(rank, doc.docId, doc.version, run.getFirst(), run.getLast(), hitChunks, score,
                tokens(text), text);
    }

    /**
     * Glues b after a. The chunker starts a chunk with the last sentences of the previous one, so the longest
     * end of a that is also the start of b is written only once.
     */
    static String merge(String a, String b) {
        int max = Math.min(MAX_OVERLAP, Math.min(a.length(), b.length()));
        for (int k = max; k >= MIN_OVERLAP; k--) {
            if (a.regionMatches(a.length() - k, b, 0, k)) {
                return a + b.substring(k);
            }
        }
        return a + "\n" + b;
    }

    /** Tokens of a chunk + 1 for the line break that may glue it to the next one, so the budget is never passed. */
    private int cost(String text) {
        return tokens(text) + 1;
    }

    private int tokens(String text) {
        return text == null ? 0 : tokenizer.countTokens(text);
    }

    private static String key(Candidate c) {
        return c.docId() + "#v" + c.version();
    }

    /** A hit without chunk_index gets a negative fake index, so it stays alone and gets no neighbors. */
    private static int index(Candidate c, int rank) {
        return c.chunkIndex() == null ? -1 - rank : c.chunkIndex();
    }

    private static Double score(Candidate c) {
        return c.rerankScore() != null ? c.rerankScore() : c.score() == null ? 0.0 : c.score();
    }

    private static final class Doc {
        final String docId;
        final Integer version;
        final TreeMap<Integer, Integer> hits = new TreeMap<>();      // chunk_index -> best rank
        final Map<Integer, String> available = new HashMap<>();
        final Map<Integer, Double> scores = new HashMap<>();
        final TreeMap<Integer, String> selected = new TreeMap<>();

        Doc(String docId, Integer version) {
            this.docId = docId;
            this.version = version;
        }

        List<Integer> hitsWithRealIndex() {
            return hits.keySet().stream().filter(i -> i >= 0).toList();
        }
    }

    private record Pick(Doc doc, int index) {
    }

    public record StitchResult(List<Passage> passages, int tokens, int tokenBudget, boolean budgetReached) {
    }
}
