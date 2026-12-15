package com.iapc.dynamic.extract;

import java.util.regex.Pattern;

/**
 * Markdown (repo docs, README) -> plain text. Keeps headings ("## Install") and list items,
 * removes badges, images, link targets, HTML tags and formatting characters.
 * All patterns use negated classes ([^)]*), so they run in linear time.
 */
public final class MarkdownExtractor {

    private static final Pattern IMAGE = Pattern.compile("!\\[[^\\]]*]\\([^)]*\\)");
    private static final Pattern LINK = Pattern.compile("\\[([^\\]]*)]\\([^)]*\\)");
    private static final Pattern HTML_TAG = Pattern.compile("<[^>\\n]+>");
    private static final Pattern FORMATTING = Pattern.compile("\\*\\*|__|`");
    private static final Pattern FENCE = Pattern.compile("^\\s*(```|~~~).*");
    private static final Pattern TABLE_SEPARATOR = Pattern.compile("^\\s*\\|?\\s*:?-{3,}.*");
    private static final Pattern LINK_DEFINITION = Pattern.compile("^\\s*\\[[^\\]]+]:\\s*\\S+.*");
    private static final Pattern HEADING = Pattern.compile("^#{1,6}\\s+(.+)$");

    private MarkdownExtractor() {
    }

    public static ExtractedText extract(String markdown, String fallbackTitle) {
        String text = removeHtmlComments(markdown.replace("\r\n", "\n"));
        StringBuilder out = new StringBuilder();
        String title = null;
        for (String line : text.split("\n")) {
            if (FENCE.matcher(line).matches() || TABLE_SEPARATOR.matcher(line).matches()
                    || LINK_DEFINITION.matcher(line).matches()) {
                continue;
            }
            String l = IMAGE.matcher(line).replaceAll("");
            l = LINK.matcher(l).replaceAll("$1");
            l = HTML_TAG.matcher(l).replaceAll("");
            l = FORMATTING.matcher(l).replaceAll("");
            l = l.strip();
            if (title == null && HEADING.matcher(l).matches()) {
                title = l.replaceFirst("^#+\\s+", "");
            }
            out.append(l).append('\n');
        }
        return new ExtractedText(title == null ? fallbackTitle : title, HtmlExtractor.tidy(out.toString()));
    }

    // <!-- ... --> without a regex, so a comment that is never closed cannot make it slow
    private static String removeHtmlComments(String text) {
        StringBuilder out = new StringBuilder();
        int from = 0;
        while (true) {
            int start = text.indexOf("<!--", from);
            if (start < 0) {
                return out.append(text, from, text.length()).toString();
            }
            out.append(text, from, start);
            int end = text.indexOf("-->", start + 4);
            if (end < 0) {
                return out.toString();
            }
            from = end + 3;
        }
    }
}
