package com.iapc.retrieval.post.eval;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.iapc.retrieval.post.candidates.Candidate;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** eval/golden-set.json: questions with the chunks that answer them (doc + a phrase from the text). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GoldenSet(String description, List<String> filter, int k, List<Question> questions) {

    private static final Pattern SPACES = Pattern.compile("\\s+");

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Question(String id, String question, List<Relevant> relevant) {

        /** A result is relevant when its doc matches and its text contains the phrase (spaces and case ignored). */
        public boolean isRelevant(Candidate c) {
            String text = simple(c.text());
            return relevant.stream().anyMatch(r -> r.docId().equals(c.docId()) && text.contains(simple(r.phrase())));
        }
    }

    public record Relevant(String docId, String phrase) {
    }

    static String simple(String s) {
        return s == null ? "" : SPACES.matcher(s).replaceAll(" ").toLowerCase(Locale.ROOT);
    }
}
