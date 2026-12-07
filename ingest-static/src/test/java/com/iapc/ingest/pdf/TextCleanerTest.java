package com.iapc.ingest.pdf;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class TextCleanerTest {

    @Test
    void joinsHyphenatedWordsAndFixesSpaces() {
        String clean = TextCleaner.cleanPage("The algo-\nrithm   is fast\n", Set.of());

        assertThat(clean).isEqualTo("The algorithm is fast");
    }

    @Test
    void removesLigaturesAndPageNumbers() {
        String clean = TextCleaner.cleanPage("ﬁrst line\n12\n", Set.of());

        assertThat(clean).isEqualTo("first line");
    }

    @Test
    void removesHeaderRepeatedOnEveryPage() {
        List<PdfPage> pages = TextCleaner.clean(List.of(
                "ACME Handbook\nIntro text", "ACME Handbook\nRoles text", "ACME Handbook\nRules text"));

        assertThat(pages).extracting(PdfPage::text).containsExactly("Intro text", "Roles text", "Rules text");
    }

    @Test
    void emptyPagesAreDropped() {
        List<PdfPage> pages = TextCleaner.clean(List.of("text", "   \n 7 \n"));

        assertThat(pages).hasSize(1);
    }
}
