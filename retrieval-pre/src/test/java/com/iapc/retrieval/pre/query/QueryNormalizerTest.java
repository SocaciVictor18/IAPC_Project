package com.iapc.retrieval.pre.query;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Duration;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class QueryNormalizerTest {

    private final QueryNormalizer normalizer = new QueryNormalizer(500);

    /** input | expected. Spaces at the edges are kept thanks to the quotes; \\uXXXX, \\n, \\t are unescaped. */
    @ParameterizedTest(name = "[{index}] \"{0}\" -> \"{1}\"")
    @CsvSource(delimiter = '|', quoteCharacter = '"', textBlock = """
            "What is MFA?"                                     | "What is MFA"
            "what is mfa???"                                   | "what is mfa"
            "  How   do I   reset my password ?  "            | "How do I reset my password"
            "Please, what is the backup policy?"               | "what is the backup policy"
            "Hi! Can you tell me who approves access?"         | "who approves access"
            "hello, please could you explain SSO"              | "explain SSO"
            "Kindly show me the incident steps."               | "the incident steps"
            "I would like to know how long logs are kept?!"    | "how long logs are kept"
            "Te rog, spune-mi ce este MFA?"                    | "ce este MFA"
            "Bună, poți să îmi spui cine aprobă accesul?"      | "îmi spui cine aprobă accesul"
            "What is a VPN?"                         | "What is a VPN"
            "Who owns the “data” policy’s scope?" | "Who owns the \\u0022data\\u0022 policy's scope"
            "ﬁle retention ﬂow"                                | "file retention flow"
            "ＭＦＡ ｒｅｓｅｔ"                                   | "MFA reset"
            "zero​width​joiner"                      | "zero width joiner"
            "line\\nbreak\\ttab"                                 | "line break tab"
            "please"                                           | "please"
            "Hi?"                                              | "Hi"
            "What is 2FA , really ?"                           | "What is 2FA, really"
            "Help me understand role-based access – RBAC"      | "role-based access - RBAC"
            "Hint: password length"                            | "Hint: password length"
            "Pleased to see the policy"                        | "Pleased to see the policy"
            """)
    void normalizes(String input, String expected) {
        String in = unescape(input);
        assertThat(normalizer.normalize(in).normalized()).isEqualTo(unescape(expected));
    }

    @ParameterizedTest
    @MethodSource("samples")
    void isIdempotent(String input) {
        String once = normalizer.normalize(input).normalized();
        assertThat(normalizer.normalize(once).normalized()).isEqualTo(once);
    }

    static Stream<String> samples() {
        return Stream.of("Hi, please can you tell me what MFA is???", "  spaces   everywhere  ", "please?", "?!?",
                "ﬁ ligature ...", "Te rog spune-mi", "x".repeat(600) + "?", "a , b ; c ?", "hello hello hello what");
    }

    @Test
    void keepsTheOriginalAndTheRulesThatChangedSomething() {
        NormalizedQuery q = normalizer.normalize("Please,  what is MFA??");

        assertThat(q.original()).isEqualTo("Please,  what is MFA??");
        assertThat(q.normalized()).isEqualTo("what is MFA");
        assertThat(q.rulesApplied()).containsExactly("collapse-whitespace", "repeated-punctuation", "polite-prefix",
                "trailing-punctuation");
    }

    @Test
    void longQueriesAreCut() {
        assertThat(normalizer.normalize("a".repeat(2000)).normalized()).hasSize(500);
    }

    @Test
    void nullIsAnEmptyQuery() {
        assertThat(normalizer.normalize(null).normalized()).isEmpty();
    }

    /** ReDoS: inputs that make bad regexes take seconds must finish quickly here. */
    @ParameterizedTest
    @MethodSource("evilInputs")
    void evilInputsFinishFast(String evil) {
        QueryNormalizer unlimited = new QueryNormalizer(1_000_000); // no truncation, so the regexes see all of it
        assertTimeoutPreemptively(Duration.ofMillis(500), () -> unlimited.normalize(evil));
    }

    static Stream<String> evilInputs() {
        return Stream.of(
                " ".repeat(200_000) + "x",
                "?".repeat(200_000) + "x",
                "please ".repeat(50_000) + "!",
                "hi, ".repeat(50_000),
                "a ".repeat(100_000) + "?",
                ",".repeat(100_000) + " ".repeat(100_000) + "?",
                "​".repeat(200_000) + "x",
                "can you".repeat(50_000));
    }

    private static String unescape(String s) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(i + 1);
                if (n == 'u' && i + 5 < s.length()) {
                    out.append((char) Integer.parseInt(s.substring(i + 2, i + 6), 16));
                    i += 5;
                    continue;
                }
                if (n == 'n' || n == 't') {
                    out.append(n == 'n' ? '\n' : '\t');
                    i++;
                    continue;
                }
            }
            out.append(c);
        }
        return out.toString();
    }
}
