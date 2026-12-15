package com.iapc.retrieval.pre.filter;

import java.util.List;
import java.util.stream.Collectors;

/**
 * A validated filter: every group must match (AND), inside a group one condition is enough (OR).
 * ?filter=source_type:eq:web|source_type:eq:pdf&filter=page:gte:2  ->  (web OR pdf) AND page >= 2
 */
public record MetadataFilter(List<List<Condition>> groups) {

    public boolean mentions(String field) {
        return groups.stream().flatMap(List::stream).anyMatch(c -> c.field().equals(field));
    }

    /** Readable form for logs and for the answer. */
    public String describe() {
        return groups.stream()
                .map(g -> g.size() == 1 ? g.getFirst().toString()
                        : g.stream().map(Condition::toString).collect(Collectors.joining(" OR ", "(", ")")))
                .collect(Collectors.joining(" AND "));
    }
}
