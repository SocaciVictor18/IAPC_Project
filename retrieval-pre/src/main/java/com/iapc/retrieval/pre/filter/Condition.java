package com.iapc.retrieval.pre.filter;

import java.util.List;
import java.util.stream.Collectors;

/** One validated condition, e.g. page >= 2. The values already have the right Java type (String, Integer, Boolean). */
public record Condition(String field, Operator op, List<Object> values) {

    @Override
    public String toString() {
        String v = op.takesList()
                ? values.stream().map(String::valueOf).collect(Collectors.joining(", ", "[", "]"))
                : String.valueOf(values.getFirst());
        return field + " " + op.code() + " " + v;
    }
}
