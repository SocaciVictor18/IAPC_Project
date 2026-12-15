package com.iapc.dynamic.fetch;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

/** What came back from one URL. */
public record FetchedResource(String url, String contentType, byte[] bytes, Instant fetchedAt) {

    public boolean isPdf() {
        // some servers send PDFs as application/octet-stream, so also look at the first bytes
        return contentType.toLowerCase().contains("pdf")
                || (bytes.length > 4 && new String(bytes, 0, 5, StandardCharsets.US_ASCII).equals("%PDF-"));
    }

    public boolean isHtml() {
        return contentType.toLowerCase().contains("html");
    }

    public String text() {
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
