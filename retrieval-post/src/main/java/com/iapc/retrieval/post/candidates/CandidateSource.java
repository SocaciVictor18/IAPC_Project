package com.iapc.retrieval.post.candidates;

import java.util.List;

/** Where the first (vector) results come from. In the app: retrieval-pre; in tests: a fake. */
public interface CandidateSource {

    Candidates search(String query, int k, List<String> filters);

    /** The question as retrieval-pre normalized it, and the chunks it found (best vector score first). */
    record Candidates(String query, List<Candidate> chunks) {
    }
}
