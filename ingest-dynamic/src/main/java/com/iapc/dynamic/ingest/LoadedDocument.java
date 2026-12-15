package com.iapc.dynamic.ingest;

import com.iapc.common.pdf.PdfPage;

import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

/** One downloaded document as clean text, before chunking. A web page has a single "page". */
record LoadedDocument(String docId, String sourceUrl, String sourceType, String title, List<PdfPage> pages,
                      Instant fetchedAt) {

    String fullText() {
        return pages.stream().map(PdfPage::text).collect(Collectors.joining("\n"));
    }
}
