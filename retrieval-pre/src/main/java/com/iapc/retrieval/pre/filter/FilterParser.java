package com.iapc.retrieval.pre.filter;

import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder.Op;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Story 3 Task 1: URL parameters -> validated MetadataFilter -> Spring AI filter expression.
 * Syntax of one parameter: field:op:value (or field:value = eq). "|" = OR inside a parameter,
 * several "filter" parameters = AND, "in"/"nin" take values separated by ",".
 * Every field, operator and value is checked here, so a raw string from the URL never reaches the database.
 */
public final class FilterParser {

    static final int MAX_CONDITIONS = 10;
    static final int MAX_LIST_VALUES = 20;
    // letters, digits and the few signs that appear in ids, URLs and section titles; no quotes or backslashes
    private static final Pattern SAFE_TEXT = Pattern.compile("[\\p{L}\\p{N} _.:/#&()+-]{1,200}");
    private static final Pattern NUMBER = Pattern.compile("-?\\d{1,9}");

    private FilterParser() {
    }

    /** No filter parameter -> null, the search runs without a filter (standard flow). */
    public static MetadataFilter parse(List<String> params) {
        if (params == null || params.stream().allMatch(p -> p == null || p.isBlank())) {
            return null;
        }
        List<List<Condition>> groups = new ArrayList<>();
        int count = 0;
        for (String param : params) {
            if (param == null || param.isBlank()) {
                continue;
            }
            List<Condition> group = new ArrayList<>();
            for (String part : param.split("\\|")) {
                group.add(condition(part.strip()));
                if (++count > MAX_CONDITIONS) {
                    throw new InvalidFilterException("Too many conditions (max " + MAX_CONDITIONS + ")");
                }
            }
            groups.add(group);
        }
        return new MetadataFilter(groups);
    }

    private static Condition condition(String text) {
        String[] parts = text.split(":", 3);
        if (parts.length < 2 || parts[0].isBlank() || parts[parts.length - 1].isBlank()) {
            throw new InvalidFilterException("Invalid filter '" + text + "', expected field:op:value, e.g. page:gte:2");
        }
        String field = parts[0].strip().toLowerCase(Locale.ROOT);
        FilterFields.Type type = FilterFields.FIELDS.get(field);
        if (type == null) {
            throw new InvalidFilterException("Unknown filter field '" + parts[0] + "'");
        }
        // field:value is a short form of field:eq:value
        Operator op = parts.length == 2 ? Operator.EQ : Operator.fromCode(parts[1].strip())
                .orElseThrow(() -> new InvalidFilterException("Unknown operator '" + parts[1] + "'"));
        if (!FilterFields.operatorsFor(type).contains(op)) {
            throw new InvalidFilterException("Operator '" + op.code() + "' is not allowed on " + field + " ("
                    + type.name().toLowerCase() + ")");
        }
        String raw = parts[parts.length - 1].strip();
        List<Object> values = new ArrayList<>();
        for (String v : op.takesList() ? raw.split(",") : new String[]{raw}) {
            values.add(value(field, type, v.strip()));
        }
        if (values.size() > MAX_LIST_VALUES) {
            throw new InvalidFilterException("Too many values for " + field + " (max " + MAX_LIST_VALUES + ")");
        }
        return new Condition(field, op, values);
    }

    private static Object value(String field, FilterFields.Type type, String v) {
        return switch (type) {
            case NUMBER -> {
                if (!NUMBER.matcher(v).matches()) {
                    throw new InvalidFilterException("Value '" + v + "' of " + field + " is not a number");
                }
                yield Integer.parseInt(v);
            }
            case BOOLEAN -> {
                if (!v.equalsIgnoreCase("true") && !v.equalsIgnoreCase("false")) {
                    throw new InvalidFilterException("Value '" + v + "' of " + field + " must be true or false");
                }
                yield Boolean.parseBoolean(v);
            }
            case TEXT -> {
                if (!SAFE_TEXT.matcher(v).matches()) {
                    throw new InvalidFilterException("Value '" + v + "' of " + field
                            + " has characters that are not allowed (or is longer than 200)");
                }
                yield v;
            }
        };
    }

    /**
     * MetadataFilter -> Spring AI expression (typed values, built with FilterExpressionBuilder).
     * If the filter does not talk about versions, only the latest version is searched (Story 2 Task 2).
     */
    public static Filter.Expression toExpression(MetadataFilter filter) {
        FilterExpressionBuilder b = new FilterExpressionBuilder();
        Op all = null;
        if (filter != null) {
            for (List<Condition> group : filter.groups()) {
                Op any = null;
                for (Condition c : group) {
                    Op one = op(b, c);
                    any = any == null ? one : b.or(any, one);
                }
                all = all == null ? any : b.and(all, b.group(any));
            }
        }
        if (filter == null || (!filter.mentions("version") && !filter.mentions("is_latest"))) {
            Op latest = b.eq("is_latest", true);
            all = all == null ? latest : b.and(b.group(all), latest);
        }
        return all.build();
    }

    private static Op op(FilterExpressionBuilder b, Condition c) {
        Object v = c.values().getFirst();
        return switch (c.op()) {
            case EQ -> b.eq(c.field(), v);
            case NE -> b.ne(c.field(), v);
            case GT -> b.gt(c.field(), v);
            case GTE -> b.gte(c.field(), v);
            case LT -> b.lt(c.field(), v);
            case LTE -> b.lte(c.field(), v);
            case IN -> b.in(c.field(), c.values());
            case NIN -> b.nin(c.field(), c.values());
        };
    }
}
