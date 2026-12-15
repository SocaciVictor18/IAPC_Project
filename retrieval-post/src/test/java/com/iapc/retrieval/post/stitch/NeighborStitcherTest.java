package com.iapc.retrieval.post.stitch;

import com.iapc.retrieval.post.candidates.Candidate;
import com.iapc.retrieval.post.config.PostProperties;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

class NeighborStitcherTest {

    /** A fake vector_store: "doc#version" -> chunk_index -> text. Remembers what was asked. */
    static class MapSource implements NeighborSource {
        final Map<String, TreeMap<Integer, String>> docs = new HashMap<>();
        final List<String> asked = new ArrayList<>();

        MapSource add(String docId, int version, String... chunks) {
            TreeMap<Integer, String> m = new TreeMap<>();
            for (int i = 0; i < chunks.length; i++) {
                m.put(i, chunks[i]);
            }
            docs.put(docId + "#" + version, m);
            return this;
        }

        @Override
        public Map<Integer, String> chunks(String docId, int version, int from, int to) {
            asked.add(docId + "#" + version + "[" + from + ".." + to + "]");
            return docs.getOrDefault(docId + "#" + version, new TreeMap<>()).subMap(from, true, to, true);
        }
    }

    // chunks as the chunker makes them: chunk n+1 starts with the last sentence of chunk n
    static final String C0 = "Lost devices. A lost laptop is a security incident.";
    static final String C1 = "A lost laptop is a security incident.\nReport it to the service desk within one hour.";
    static final String C2 = "Report it to the service desk within one hour.\nIT wipes the laptop remotely.";
    static final String C3 = "IT wipes the laptop remotely.\nThen a new laptop is ordered.";
    static final String C4 = "Then a new laptop is ordered.\nThe user signs the hand-over form.";

    static Candidate hit(String docId, int version, int index, String text, double rerankScore) {
        return new Candidate(docId + index, docId, version, index, 1, "", docId + ".pdf", text, 0.5, rerankScore);
    }

    static NeighborStitcher stitcher(NeighborSource source) {
        return new NeighborStitcher(source, new PostProperties());
    }

    @Test
    void middleHitGetsTheChunkBeforeAndAfter() {
        MapSource src = new MapSource().add("laptop", 1, C0, C1, C2, C3, C4);

        Passage p = stitcher(src).stitch(List.of(hit("laptop", 1, 2, C2, 0.9)), 1000).passages().getFirst();

        assertThat(p.firstChunk()).isEqualTo(1);
        assertThat(p.lastChunk()).isEqualTo(3);
        assertThat(p.hitChunks()).containsExactly(2);
        assertThat(p.text()).isEqualTo("A lost laptop is a security incident.\nReport it to the service desk within one hour."
                + "\nIT wipes the laptop remotely.\nThen a new laptop is ordered.");
    }

    @Test
    void firstChunkHasNoChunkBefore() {
        MapSource src = new MapSource().add("laptop", 1, C0, C1, C2, C3, C4);

        Passage p = stitcher(src).stitch(List.of(hit("laptop", 1, 0, C0, 0.9)), 1000).passages().getFirst();

        assertThat(p.firstChunk()).isZero();
        assertThat(p.lastChunk()).isEqualTo(1);
        assertThat(src.asked).containsExactly("laptop#1[0..1]"); // never asks for chunk -1
    }

    @Test
    void lastChunkHasNoChunkAfter() {
        MapSource src = new MapSource().add("laptop", 1, C0, C1, C2, C3, C4);

        Passage p = stitcher(src).stitch(List.of(hit("laptop", 1, 4, C4, 0.9)), 1000).passages().getFirst();

        assertThat(p.firstChunk()).isEqualTo(3);
        assertThat(p.lastChunk()).isEqualTo(4);
        assertThat(p.text()).endsWith("The user signs the hand-over form.");
    }

    @Test
    void singleChunkDocumentStaysAsItIs() {
        MapSource src = new MapSource().add("short", 1, "The only chunk of this document.");

        List<Passage> passages = stitcher(src).stitch(List.of(hit("short", 1, 0, "The only chunk of this document.", 0.9)),
                1000).passages();

        assertThat(passages).hasSize(1);
        assertThat(passages.getFirst().text()).isEqualTo("The only chunk of this document.");
        assertThat(passages.getFirst().firstChunk()).isZero();
        assertThat(passages.getFirst().lastChunk()).isZero();
    }

    @Test
    void adjacentHitsBecomeOnePassageAndTheOverlapIsWrittenOnce() {
        MapSource src = new MapSource().add("laptop", 1, C0, C1, C2, C3, C4);

        List<Passage> passages = stitcher(src).stitch(List.of(hit("laptop", 1, 1, C1, 0.9), hit("laptop", 1, 2, C2, 0.8)),
                1000).passages();

        assertThat(passages).hasSize(1);
        Passage p = passages.getFirst();
        assertThat(p.firstChunk()).isZero();
        assertThat(p.lastChunk()).isEqualTo(3);
        assertThat(p.hitChunks()).containsExactly(1, 2);
        assertThat(p.rank()).isEqualTo(1);
        assertThat(count(p.text(), "Report it to the service desk")).isEqualTo(1);
        assertThat(count(p.text(), "A lost laptop is a security incident.")).isEqualTo(1);
    }

    @Test
    void neighborsNeverComeFromAnotherDocument() {
        MapSource src = new MapSource().add("laptop", 1, C0, C1, C2).add("vpn", 1, "VPN chunk 0.", "VPN chunk 1.");

        List<Passage> passages = stitcher(src).stitch(List.of(hit("laptop", 1, 2, C2, 0.9), hit("vpn", 1, 0, "VPN chunk 0.", 0.8)),
                1000).passages();

        assertThat(passages).hasSize(2);
        assertThat(passages.get(0).docId()).isEqualTo("laptop");
        assertThat(passages.get(0).text()).doesNotContain("VPN");
        assertThat(passages.get(1).docId()).isEqualTo("vpn");
        assertThat(passages.get(1).text()).isEqualTo("VPN chunk 0.\nVPN chunk 1.").doesNotContain("laptop");
    }

    @Test
    void neighborsNeverComeFromAnotherVersion() {
        MapSource src = new MapSource().add("policy", 1, "old 0", "old 1", "old 2").add("policy", 2, "new 0");

        List<Passage> passages = stitcher(src).stitch(List.of(hit("policy", 2, 0, "new 0", 0.9)), 1000).passages();

        assertThat(passages).singleElement().extracting(Passage::text).isEqualTo("new 0");
    }

    @Test
    void tokenBudgetIsNeverPassedAndHitsComeBeforeNeighbors() {
        MapSource src = new MapSource().add("laptop", 1, C0, C1, C2, C3, C4);
        List<Candidate> hits = List.of(hit("laptop", 1, 0, C0, 0.9), hit("laptop", 1, 4, C4, 0.8));

        NeighborStitcher.StitchResult r = stitcher(src).stitch(hits, 40);

        assertThat(r.tokens()).isLessThanOrEqualTo(40);
        assertThat(r.budgetReached()).isTrue();
        assertThat(r.passages()).flatExtracting(Passage::hitChunks).containsExactly(0, 4); // both hits are there
    }

    @Test
    void hitThatDoesNotFitIsLeftOutButTheBetterOneStays() {
        MapSource src = new MapSource().add("laptop", 1, C0, C1, C2, C3, C4);

        NeighborStitcher.StitchResult r = stitcher(src).stitch(List.of(hit("laptop", 1, 2, C2, 0.9), hit("laptop", 1, 4, C4, 0.5)), 25);

        assertThat(r.passages()).singleElement().extracting(Passage::hitChunks).asList().containsExactly(2);
        assertThat(r.budgetReached()).isTrue();
    }

    @Test
    void passagesKeepTheRerankedOrder() {
        MapSource src = new MapSource().add("a", 1, "a0", "a1").add("b", 1, "b0", "b1");

        List<Passage> passages = stitcher(src).stitch(List.of(hit("b", 1, 1, "b1", 0.9), hit("a", 1, 0, "a0", 0.5)), 1000)
                .passages();

        assertThat(passages).extracting(Passage::docId).containsExactly("b", "a");
        assertThat(passages).extracting(Passage::rank).containsExactly(1, 2);
    }

    @Test
    void mergeOnlyRemovesARealOverlap() {
        assertThat(NeighborStitcher.merge(C1, C2)).isEqualTo(C1 + "\nIT wipes the laptop remotely.");
        assertThat(NeighborStitcher.merge("ends with a.", "a. starts the next")).isEqualTo("ends with a.\na. starts the next");
    }

    private static int count(String text, String part) {
        int n = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + 1)) {
            n++;
        }
        return n;
    }
}
