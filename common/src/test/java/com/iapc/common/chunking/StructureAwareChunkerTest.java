package com.iapc.common.chunking;

import com.iapc.common.pdf.PdfPage;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StructureAwareChunkerTest {

    private static String paragraph(int sentences, String word) {
        return IntStream.range(0, sentences).mapToObj(i -> "This is sentence " + i + " about " + word + ".")
                .collect(Collectors.joining(" "));
    }

    @Test
    void markdownHeadingsAreHeadingsToo() {
        assertThat(StructureAwareChunker.isHeading("## Installation")).isTrue();
        assertThat(StructureAwareChunker.isHeading("# Getting started with pgvector")).isTrue();
        assertThat(StructureAwareChunker.isHeading("#hashtag in a sentence.")).isFalse();
    }

    @Test
    void chunksRespectSizeAndHaveOverlap() {
        StructureAwareChunker chunker = new StructureAwareChunker(60, 15);
        String text = "1. Passwords\n" + paragraph(10, "passwords") + "\n\n2. Backups\n" + paragraph(10, "backups");

        List<Chunk> chunks = chunker.chunk(List.of(new PdfPage(1, text)));

        assertThat(chunks).hasSizeGreaterThan(2);
        assertThat(chunks).allSatisfy(c -> assertThat(chunker.tokens(c.text())).isLessThanOrEqualTo(60 + 15));
        // the next chunk starts with the last sentence of the previous one
        String lastSentence = chunks.get(0).text().substring(chunks.get(0).text().lastIndexOf("This is"));
        assertThat(chunks.get(1).text()).startsWith(lastSentence);
        assertThat(chunks).extracting(Chunk::chunkIndex).containsExactlyElementsOf(
                IntStream.range(0, chunks.size()).boxed().toList());
    }

    @Test
    void headingBecomesTheSectionAndChunksNeverCrossPages() {
        StructureAwareChunker chunker = new StructureAwareChunker(300, 50);

        List<Chunk> chunks = chunker.chunk(List.of(
                new PdfPage(1, "1. Passwords\nUse a password manager."),
                new PdfPage(2, "2. Backups\nBackups run every night.")));

        assertThat(chunks).hasSize(2);
        assertThat(chunks.get(0).page()).isEqualTo(1);
        assertThat(chunks.get(0).section()).isEqualTo("1. Passwords");
        assertThat(chunks.get(1).page()).isEqualTo(2);
        assertThat(chunks.get(1).section()).isEqualTo("2. Backups");
    }

    @Test
    void sentencesAreNeverCutInTheMiddle() {
        StructureAwareChunker chunker = new StructureAwareChunker(50, 10);

        List<Chunk> chunks = chunker.chunk(List.of(new PdfPage(1, paragraph(30, "security"))));

        assertThat(chunks).allSatisfy(c -> assertThat(c.text()).startsWith("This is").endsWith("."));
    }

    @Test
    void invalidConfigIsRejected() {
        assertThatThrownBy(() -> new StructureAwareChunker(300, 300)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new StructureAwareChunker(10, 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
