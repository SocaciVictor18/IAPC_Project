package com.iapc.retrieval.pre.query;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * Story 3 Task 2: cleans the user's question before it is embedded.
 * The rules run in a fixed order, the regexes are compiled once, and normalize(normalize(q)) == normalize(q).
 * The regexes are simple on purpose (no nested quantifiers, possessive where they repeat), and the input is
 * cut to max-length before them, so a long or evil input cannot make them slow (ReDoS).
 * Case is kept: acronyms like SSO or MFA must stay as they are.
 */
@Component
public class QueryNormalizer {

    private static final Logger log = LoggerFactory.getLogger(QueryNormalizer.class);

    private static final Pattern INVISIBLE = Pattern.compile("[\\p{Cc}\\p{Cf}]++");
    private static final Pattern SINGLE_QUOTES = Pattern.compile("[‘’‚‛`´]");
    private static final Pattern DOUBLE_QUOTES = Pattern.compile("[“”„‟«»]");
    private static final Pattern DASHES = Pattern.compile("[‐-―−]");
    private static final Pattern REPEATED_PUNCTUATION = Pattern.compile("([?!.,;:])\\1++");
    private static final Pattern SPACE_BEFORE_PUNCTUATION = Pattern.compile("\\s++(?=[?!.,;:])");
    private static final Pattern WHITESPACE = Pattern.compile("\\s++");
    // one polite word or phrase at the start, followed by spaces/commas; removed again and again
    private static final Pattern POLITE_PREFIX = Pattern.compile("^(?:hi|hello|hey|dear|please|pls|kindly"
            + "|could you|can you|would you|will you|tell me|show me|explain to me|help me understand"
            + "|i want to know|i would like to know|i'd like to know|i wonder|do you know"
            + "|salut|bun[aă]|te rog|v[aă] rog|po[tț]i s[aă]|pute[tț]i s[aă]|spune-mi|spune[tț]i-mi)"
            + "(?![\\p{L}\\p{N}])[\\s,:;!.-]*+", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private final int maxLength;
    private final List<Rule> rules;

    public QueryNormalizer(@Value("${app.query-max-length:500}") int maxLength) {
        this.maxLength = maxLength;
        // the order matters: clean characters first, then spaces, then the words at the edges
        this.rules = List.of(
                new Rule("unicode-nfkc", s -> Normalizer.normalize(s, Normalizer.Form.NFKC)),
                new Rule("truncate", s -> s.length() > maxLength ? s.substring(0, maxLength) : s),
                new Rule("invisible-chars", s -> INVISIBLE.matcher(s).replaceAll(" ")),
                new Rule("quotes-and-dashes", s -> DASHES.matcher(DOUBLE_QUOTES.matcher(
                        SINGLE_QUOTES.matcher(s).replaceAll("'")).replaceAll("\"")).replaceAll("-")),
                new Rule("collapse-whitespace", s -> WHITESPACE.matcher(s).replaceAll(" ").strip()),
                new Rule("repeated-punctuation", s -> REPEATED_PUNCTUATION.matcher(s).replaceAll("$1")),
                new Rule("space-before-punctuation", s -> SPACE_BEFORE_PUNCTUATION.matcher(s).replaceAll("")),
                new Rule("polite-prefix", QueryNormalizer::stripPolitePrefixes),
                new Rule("trailing-punctuation", QueryNormalizer::stripTrailingPunctuation));
    }

    public NormalizedQuery normalize(String original) {
        String q = original == null ? "" : original;
        List<String> applied = new ArrayList<>();
        for (Rule rule : rules) {
            String next = rule.apply().apply(q);
            if (!next.equals(q)) {
                applied.add(rule.name());
            }
            q = next;
        }
        NormalizedQuery result = new NormalizedQuery(original, q, List.copyOf(applied));
        log.info("Query normalized: original='{}' normalized='{}' rules={}", original, q, applied);
        return result;
    }

    /** "Hi, please can you tell me what X is" -> "what X is". If nothing would be left, the text stays. */
    static String stripPolitePrefixes(String s) {
        String q = s;
        for (int i = 0; i < 10; i++) {               // a fixed limit, so the loop always ends
            String next = POLITE_PREFIX.matcher(q).replaceFirst("");
            if (next.equals(q) || next.codePoints().noneMatch(Character::isLetterOrDigit)) {
                break;
            }
            q = next;
        }
        return q;
    }

    /** "What is MFA?!" -> "What is MFA". A loop instead of a regex like [?!.]+$ (that one is quadratic). */
    static String stripTrailingPunctuation(String s) {
        int end = s.length();
        while (end > 0 && "?!.,;: ".indexOf(s.charAt(end - 1)) >= 0) {
            end--;
        }
        return end == 0 ? s : s.substring(0, end);
    }

    public int maxLength() {
        return maxLength;
    }

    private record Rule(String name, UnaryOperator<String> apply) {
    }
}
