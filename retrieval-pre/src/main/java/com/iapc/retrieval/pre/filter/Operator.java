package com.iapc.retrieval.pre.filter;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;

/** Operators allowed in a filter, as they are written in the URL (page:gte:2). */
public enum Operator {
    EQ("eq"), NE("ne"), GT("gt"), GTE("gte"), LT("lt"), LTE("lte"), IN("in"), NIN("nin");

    private final String code;

    Operator(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public boolean takesList() {
        return this == IN || this == NIN;
    }

    public static Optional<Operator> fromCode(String code) {
        String c = code.toLowerCase(Locale.ROOT);
        return Arrays.stream(values()).filter(o -> o.code.equals(c)).findFirst();
    }
}
