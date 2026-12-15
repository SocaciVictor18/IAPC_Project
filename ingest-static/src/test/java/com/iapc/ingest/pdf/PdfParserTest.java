package com.iapc.ingest.pdf;

import com.iapc.common.pdf.PdfPage;
import com.iapc.common.pdf.PdfParser;

import com.iapc.ingest.TestPdfs;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfParserTest {

    private final PdfParser parser = new PdfParser();

    @Test
    void twoColumnPdfIsReadColumnByColumn() {
        String text = parser.parse(TestPdfs.sample("security_newsletter_two_columns.pdf")).getFirst().text();

        // a sentence from the left column must stay together, not mixed with the right column
        assertThat(text.replace("\n", " "))
                .contains("Never enter your company password on a page you opened from an email link.");
        assertThat(text.indexOf("New password manager")).isLessThan(text.indexOf("Travelling with a laptop"));
    }

    @Test
    void tableRowsStayOnOneLine() {
        String text = parser.parse(TestPdfs.sample("access_control_matrix.pdf")).getFirst().text();

        assertThat(text).contains("Production database No access Read only with approval Full access with MFA");
        assertThat(text).contains("Restricted Monthly Security Team and data owner");
    }

    @Test
    void pageNumbersStartAtOne() {
        List<PdfPage> pages = parser.parse(TestPdfs.pdf("first page", "second page"));

        assertThat(pages).extracting(PdfPage::page).containsExactly(1, 2);
    }

    @Test
    void notAPdfGivesAClearError() {
        assertThatThrownBy(() -> parser.parse("hello".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not a readable PDF");
    }
}
