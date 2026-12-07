package com.iapc.ingest.pdf;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Fixes the usual problems of text extracted from PDFs so chunks are not garbled. */
public final class TextCleaner {

    private TextCleaner() {
    }

    public static List<PdfPage> clean(List<String> rawPages) {
        Set<String> repeated = repeatedLines(rawPages);
        List<PdfPage> pages = new ArrayList<>();
        for (int i = 0; i < rawPages.size(); i++) {
            String text = cleanPage(rawPages.get(i), repeated);
            if (!text.isBlank()) {
                pages.add(new PdfPage(i + 1, text));
            }
        }
        return pages;
    }

    static String cleanPage(String raw, Set<String> repeated) {
        // NFKC turns ligatures like "ﬁ" into "fi"
        String text = Normalizer.normalize(raw, Normalizer.Form.NFKC).replace("\r", "");
        // words split at the end of a line: "Algo-\nrithm" -> "Algorithm"
        text = text.replaceAll("(\\p{L})-\\n(\\p{Ll})", "$1$2");
        StringBuilder out = new StringBuilder();
        for (String line : text.split("\n")) {
            String l = line.replace(' ', ' ').replaceAll("[ \\t]+", " ").strip();
            l = l.replace('�', '•'); // broken bullet characters
            if (l.matches("\\d{1,4}") || repeated.contains(l)) {
                continue; // page numbers, headers and footers
            }
            out.append(l).append('\n');
        }
        return out.toString().replaceAll("\n{3,}", "\n\n").strip();
    }

    /** Lines found on most pages (company name, "v1.0"…) are headers or footers. */
    static Set<String> repeatedLines(List<String> pages) {
        Set<String> repeated = new HashSet<>();
        if (pages.size() < 3) {
            return repeated;
        }
        Map<String, Integer> count = new HashMap<>();
        for (String page : pages) {
            Set<String> seen = new HashSet<>();
            for (String line : Normalizer.normalize(page, Normalizer.Form.NFKC).split("\n")) {
                String l = line.strip();
                if (!l.isEmpty() && l.length() < 80 && seen.add(l)) {
                    count.merge(l, 1, Integer::sum);
                }
            }
        }
        count.forEach((line, n) -> {
            if (n > pages.size() / 2) {
                repeated.add(line);
            }
        });
        return repeated;
    }
}
