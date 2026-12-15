package com.iapc.common.pdf;

/** Clean text of one PDF page (page numbers start at 1). */
public record PdfPage(int page, String text) {
}
