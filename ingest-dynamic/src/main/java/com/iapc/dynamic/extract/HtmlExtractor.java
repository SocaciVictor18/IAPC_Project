package com.iapc.dynamic.extract;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.Locale;
import java.util.Set;

/**
 * HTML page -> clean text. Removes the boilerplate (menus, header, footer, cookie banners, scripts)
 * and keeps the structure the chunker needs: headings as "# Title", list items as "- item", table rows as "a | b".
 */
public final class HtmlExtractor {

    // tags that are never content
    private static final String NOT_CONTENT = "script, style, noscript, template, iframe, svg, canvas, form, button, "
            + "input, select, textarea, nav, header, footer, aside, dialog";
    // ARIA roles of page parts that are not the article
    private static final String NOT_CONTENT_ROLES = "[role=navigation], [role=banner], [role=contentinfo], "
            + "[role=complementary], [role=dialog], [role=alertdialog], [aria-hidden=true], [hidden]";
    // words in an id/class that mark boilerplate, e.g. id="cookie-consent" or class="site-footer"
    private static final Set<String> BOILERPLATE_WORDS = Set.of("cookie", "cookies", "consent", "gdpr", "banner",
            "newsletter", "subscribe", "popup", "modal", "breadcrumb", "breadcrumbs", "sidebar", "share", "social",
            "advert", "ads", "promo", "menu", "footer", "header", "masthead", "skip", "comments", "shout",
            "announcement", "toolbar", "pagination", "related");
    private static final Set<String> KEEP = Set.of("html", "body", "main", "article");

    private static final Set<String> PARAGRAPH = Set.of("p", "pre", "blockquote", "table", "ul", "ol", "dl", "figure");
    private static final Set<String> LINE = Set.of("li", "tr", "div", "section", "dt", "dd", "caption", "figcaption");

    private HtmlExtractor() {
    }

    public static ExtractedText extract(String html, String url) {
        Document doc = Jsoup.parse(html, url);
        String title = doc.title().isBlank() ? url : doc.title().strip();

        doc.select(NOT_CONTENT).remove();
        doc.select(NOT_CONTENT_ROLES).remove();
        for (Element a : doc.select("a")) {
            if (a.text().strip().matches("[#¶§]?")) { // "#" / "¶" permalinks next to headings
                a.remove();
            }
        }
        for (Element e : doc.select("[id], [class]")) {
            if (e.parent() != null && isBoilerplate(e)) {
                e.remove();
            }
        }

        // the article itself if the page marks it, otherwise the whole body
        Element root = doc.selectFirst("main, article, [role=main], #content, #main-content");
        if (root == null) {
            root = doc.body();
        }
        StringBuilder out = new StringBuilder();
        render(root, out);
        return new ExtractedText(title, tidy(out.toString()));
    }

    private static boolean isBoilerplate(Element e) {
        if (KEEP.contains(e.normalName()) || !e.select("main, article").isEmpty()) {
            return false;
        }
        String names = (e.id() + " " + e.className()).toLowerCase(Locale.ROOT);
        // "nav", "navbar", "navheader", "navfooter", "navigation" are all page navigation
        return Arrays.stream(names.split("[\\s_-]+")).anyMatch(w -> BOILERPLATE_WORDS.contains(w) || w.startsWith("nav"));
    }

    private static void render(Node node, StringBuilder out) {
        if (node instanceof TextNode text) {
            // the spaces between two blocks are not content
            if (!text.isBlank() || !(out.isEmpty() || out.charAt(out.length() - 1) == '\n')) {
                out.append(text.text());
            }
            return;
        }
        if (!(node instanceof Element e)) {
            return;
        }
        String tag = e.normalName();
        if (tag.equals("br")) {
            breakLine(out, 1);
            return;
        }
        if (tag.matches("h[1-6]")) {
            breakLine(out, 2);
            out.append("#".repeat(tag.charAt(1) - '0')).append(' ').append(e.text().strip());
            breakLine(out, 2);
            return;
        }
        int breaks = PARAGRAPH.contains(tag) ? 2 : LINE.contains(tag) ? 1 : 0;
        breakLine(out, breaks);
        if (tag.equals("li")) {
            out.append("- ");
        }
        for (Node child : e.childNodes()) {
            render(child, out);
        }
        if (tag.equals("td") || tag.equals("th")) {
            out.append(" | ");
        }
        breakLine(out, breaks);
    }

    /** Makes the text end with `lines` line breaks (1 = new line, 2 = empty line), never more. */
    private static void breakLine(StringBuilder out, int lines) {
        if (lines == 0 || out.isEmpty()) {
            return;
        }
        int have = 0;
        while (have < out.length() && out.charAt(out.length() - 1 - have) == '\n') {
            have++;
        }
        out.append("\n".repeat(Math.max(0, lines - have)));
    }

    /** Same spaces everywhere, no empty table cells at line ends, at most one empty line between paragraphs. */
    static String tidy(String text) {
        String t = Normalizer.normalize(text, Normalizer.Form.NFKC).replace(' ', ' ');
        StringBuilder out = new StringBuilder();
        int emptyLines = 0;
        for (String line : t.split("\n")) {
            String l = line.replaceAll("[ \\t]+", " ").strip();
            l = trimPipes(l);
            if (l.isEmpty() || l.equals("-")) {
                emptyLines++;
                continue;
            }
            if (!out.isEmpty()) {
                out.append(emptyLines > 0 ? "\n\n" : "\n");
            }
            out.append(l);
            emptyLines = 0;
        }
        return out.toString();
    }

    /** "a | b | " -> "a | b" (a loop, not a regex, so a long line cannot make it slow). */
    static String trimPipes(String line) {
        int start = 0;
        int end = line.length();
        while (start < end && (line.charAt(start) == '|' || line.charAt(start) == ' ')) {
            start++;
        }
        while (end > start && (line.charAt(end - 1) == '|' || line.charAt(end - 1) == ' ')) {
            end--;
        }
        return line.substring(start, end);
    }
}
