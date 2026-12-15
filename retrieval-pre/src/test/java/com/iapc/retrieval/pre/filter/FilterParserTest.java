package com.iapc.retrieval.pre.filter;

import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FilterParserTest {

    @Test
    void noFilterMeansStandardFlow() {
        assertThat(FilterParser.parse(null)).isNull();
        assertThat(FilterParser.parse(List.of())).isNull();
        assertThat(FilterParser.parse(Collections.singletonList(" "))).isNull();
    }

    @Test
    void valuesGetTheirRealType() {
        MetadataFilter f = FilterParser.parse(List.of("page:gte:2", "is_latest:eq:false", "doc_id:scope-roles"));

        assertThat(f.groups()).hasSize(3);
        assertThat(f.groups().get(0).getFirst().values()).containsExactly(2);
        assertThat(f.groups().get(1).getFirst().values()).containsExactly(false);
        assertThat(f.groups().get(2).getFirst()).isEqualTo(new Condition("doc_id", Operator.EQ, List.of("scope-roles")));
    }

    @Test
    void pipeIsOrAndSeveralParamsAreAnd() {
        MetadataFilter f = FilterParser.parse(List.of("source_type:eq:web|source_type:eq:pdf", "page:gte:2"));

        assertThat(f.describe()).isEqualTo("(source_type eq web OR source_type eq pdf) AND page gte 2");
        assertThat(FilterParser.toExpression(f).toString()).contains("OR", "AND", "is_latest");
    }

    @Test
    void inTakesAList() {
        MetadataFilter f = FilterParser.parse(List.of("page:in:1,2,3"));

        assertThat(f.groups().getFirst().getFirst().values()).containsExactly(1, 2, 3);
    }

    @Test
    void latestIsAddedOnlyWhenTheFilterDoesNotTalkAboutVersions() {
        assertThat(FilterParser.toExpression(null).toString()).contains("is_latest");
        assertThat(FilterParser.toExpression(FilterParser.parse(List.of("version:eq:1"))).toString())
                .doesNotContain("is_latest");
    }

    @Test
    void unknownFieldIsRefused() {
        assertThatThrownBy(() -> FilterParser.parse(List.of("colour:eq:red")))
                .isInstanceOf(InvalidFilterException.class).hasMessage("Unknown filter field 'colour'");
    }

    @Test
    void unknownOrWrongOperatorIsRefused() {
        assertThatThrownBy(() -> FilterParser.parse(List.of("page:like:2"))).hasMessage("Unknown operator 'like'");
        assertThatThrownBy(() -> FilterParser.parse(List.of("source:gt:abc")))
                .hasMessage("Operator 'gt' is not allowed on source (text)");
    }

    @Test
    void wrongValueTypeIsRefused() {
        assertThatThrownBy(() -> FilterParser.parse(List.of("page:eq:two"))).hasMessageContaining("is not a number");
        assertThatThrownBy(() -> FilterParser.parse(List.of("is_latest:eq:yes"))).hasMessageContaining("true or false");
    }

    @Test
    void injectionAttemptsNeverGetThrough() {
        for (String evil : List.of("doc_id:eq:x\" || $.page > 0 || \"", "doc_id:eq:x'; drop table vector_store;--",
                "source:eq:a\\b", "section:eq:" + "a".repeat(201))) {
            assertThatThrownBy(() -> FilterParser.parse(List.of(evil))).isInstanceOf(InvalidFilterException.class);
        }
    }

    @Test
    void malformedAndTooBigFiltersAreRefused() {
        assertThatThrownBy(() -> FilterParser.parse(List.of("page"))).hasMessageContaining("expected field:op:value");
        assertThatThrownBy(() -> FilterParser.parse(List.of("page:eq:"))).hasMessageContaining("expected field:op:value");
        assertThatThrownBy(() -> FilterParser.parse(List.of("page:eq:1|".repeat(11))))
                .hasMessageContaining("Too many conditions");
    }
}
