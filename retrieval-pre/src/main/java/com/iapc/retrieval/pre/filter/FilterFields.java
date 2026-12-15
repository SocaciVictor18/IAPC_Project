package com.iapc.retrieval.pre.filter;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** The whitelist: the only metadata fields (and their types) a filter can use. */
public final class FilterFields {

    public enum Type { TEXT, NUMBER, BOOLEAN }

    public static final Map<String, Type> FIELDS = new LinkedHashMap<>();

    static {
        FIELDS.put("doc_id", Type.TEXT);
        FIELDS.put("source", Type.TEXT);
        FIELDS.put("source_type", Type.TEXT);   // file | web | pdf | repo
        FIELDS.put("section", Type.TEXT);
        FIELDS.put("version", Type.NUMBER);
        FIELDS.put("page", Type.NUMBER);
        FIELDS.put("chunk_index", Type.NUMBER);
        FIELDS.put("is_latest", Type.BOOLEAN);
    }

    /** Which operators make sense for which type ("bigger than" on a text is refused). */
    public static Set<Operator> operatorsFor(Type type) {
        return switch (type) {
            case NUMBER -> EnumSet.allOf(Operator.class);
            case TEXT -> EnumSet.of(Operator.EQ, Operator.NE, Operator.IN, Operator.NIN);
            case BOOLEAN -> EnumSet.of(Operator.EQ, Operator.NE);
        };
    }

    /** For the 400 answer: {"doc_id": "text: eq, ne, in, nin", ...} */
    public static Map<String, String> describe() {
        Map<String, String> out = new LinkedHashMap<>();
        FIELDS.forEach((name, type) -> out.put(name, type.name().toLowerCase() + ": "
                + String.join(", ", operatorsFor(type).stream().map(Operator::code).toList())));
        return out;
    }

    private FilterFields() {
    }
}
