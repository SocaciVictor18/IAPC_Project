package com.iapc.common.chunking;

import com.iapc.common.pdf.PdfPage;
import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingType;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Structure-aware chunking with overlap.
 * 1. Every page is split into blocks: headings, bullet points and paragraphs.
 * 2. Blocks are added to a chunk until it would pass chunkSize tokens, so a chunk never ends
 *    in the middle of a paragraph (a very long paragraph is split at sentence ends).
 * 3. The next chunk starts with the last sentences of the previous one (about chunkOverlap tokens).
 * A chunk never crosses a page, so every chunk has exactly one page number for citations.
 */
public class StructureAwareChunker {

    // "2. Roles", "ACCESS REVIEW" or a markdown heading "## Install" (web pages and repo docs)
    private static final Pattern HEADING = Pattern.compile(
            "^(#{1,6}\\s+\\S.*|\\d+(\\.\\d+)*\\.?\\s+\\p{Lu}.*|(?=.*\\p{Lu})[\\p{Lu}0-9 &/-]{4,})$");
    private static final Pattern BULLET = Pattern.compile("^([•*-]|\\d+[.)]|[a-z][.)])\\s+.*");
    private static final Pattern SENTENCE_END = Pattern.compile("(?<=[.!?])\\s+");

    private final Encoding tokenizer = Encodings.newDefaultEncodingRegistry().getEncoding(EncodingType.CL100K_BASE);
    private final int chunkSize;
    private final int overlap;

    public StructureAwareChunker(int chunkSize, int overlap) {
        if (chunkSize < 50 || overlap < 0 || overlap >= chunkSize) {
            throw new IllegalArgumentException("Need chunkSize >= 50 and 0 <= overlap < chunkSize (got "
                    + chunkSize + ", " + overlap + ")");
        }
        this.chunkSize = chunkSize;
        this.overlap = overlap;
    }

    public List<Chunk> chunk(List<PdfPage> pages) {
        List<Chunk> chunks = new ArrayList<>();
        String section = "";
        for (PdfPage page : pages) {
            List<String> current = new ArrayList<>(); // blocks of the chunk being built
            int currentTokens = 0;
            String chunkSection = null; // null = the chunk has no own text yet (only overlap)
            for (String block : blocks(page.text())) {
                if (isHeading(block)) {
                    section = block;
                }
                for (String piece : splitIfTooLong(block)) {
                    int tokens = tokens(piece);
                    if (currentTokens + tokens > chunkSize && chunkSection != null) {
                        chunks.add(new Chunk(chunks.size(), page.page(), chunkSection, String.join("\n", current)));
                        current = new ArrayList<>(overlapFrom(current));
                        currentTokens = tokens(String.join("\n", current));
                        chunkSection = null;
                    }
                    if (chunkSection == null) {
                        chunkSection = section;
                    }
                    current.add(piece);
                    currentTokens += tokens;
                }
            }
            if (chunkSection != null) {
                chunks.add(new Chunk(chunks.size(), page.page(), chunkSection, String.join("\n", current)));
            }
        }
        return chunks;
    }

    /** Groups the lines of a page into headings, bullet points and paragraphs. */
    List<String> blocks(String text) {
        List<String> blocks = new ArrayList<>();
        StringBuilder block = new StringBuilder();
        String previous = "";
        for (String line : text.split("\n")) {
            String l = line.strip();
            boolean newBlock = l.isEmpty() || isHeading(l) || BULLET.matcher(l).matches() || isHeading(previous)
                    || (previous.matches(".*[.:;!?]$") && !l.isEmpty() && Character.isUpperCase(l.charAt(0)));
            if (newBlock && !block.isEmpty()) {
                blocks.add(block.toString().strip());
                block.setLength(0);
            }
            if (!l.isEmpty()) {
                // keep the line break so table rows stay on separate lines
                block.append(block.isEmpty() ? "" : "\n").append(l);
            }
            previous = l;
        }
        if (!block.isEmpty()) {
            blocks.add(block.toString().strip());
        }
        return blocks;
    }

    /** A paragraph longer than a chunk is cut at sentence ends. */
    private List<String> splitIfTooLong(String block) {
        if (tokens(block) <= chunkSize) {
            return List.of(block);
        }
        List<String> pieces = new ArrayList<>();
        StringBuilder piece = new StringBuilder();
        for (String sentence : SENTENCE_END.split(block)) {
            if (!piece.isEmpty() && tokens(piece + " " + sentence) > chunkSize) {
                pieces.add(piece.toString());
                piece.setLength(0);
            }
            piece.append(piece.isEmpty() ? "" : " ").append(sentence);
        }
        if (!piece.isEmpty()) {
            pieces.add(piece.toString());
        }
        return pieces;
    }

    /** The last whole sentences of a chunk, at most `overlap` tokens (starts at a sentence, never mid-word). */
    private List<String> overlapFrom(List<String> blocks) {
        String text = String.join("\n", blocks);
        Matcher m = SENTENCE_END.matcher(text);
        List<Integer> sentenceStarts = new ArrayList<>();
        while (m.find()) {
            sentenceStarts.add(m.end());
        }
        String tail = "";
        for (int i = sentenceStarts.size() - 1; i >= 0; i--) {
            String candidate = text.substring(sentenceStarts.get(i));
            if (tokens(candidate) > overlap) {
                break;
            }
            tail = candidate;
        }
        return tail.isBlank() ? List.of() : List.of(tail.strip());
    }

    static boolean isHeading(String line) {
        // short line, no sentence end: "2. Roles and Responsibilities" or "ACCESS REVIEW"
        return line.length() <= 60 && !line.matches(".*[.,;:]$") && HEADING.matcher(line).matches();
    }

    int tokens(String text) {
        return tokenizer.countTokens(text);
    }
}
