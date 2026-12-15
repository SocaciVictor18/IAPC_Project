package com.iapc.retrieval.pre.query;

import java.util.List;

/** The question as the user wrote it, the cleaned one that is embedded, and the rules that changed something. */
public record NormalizedQuery(String original, String normalized, List<String> rulesApplied) {
}
