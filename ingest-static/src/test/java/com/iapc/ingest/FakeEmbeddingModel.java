package com.iapc.ingest;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Embedding model for tests: no API key and no network.
 * Each word goes into a bucket (hash % dims), so texts with the same words get similar vectors.
 * The size can be changed (to test the re-index) and it can be told to fail (to test rollbacks).
 */
public class FakeEmbeddingModel implements EmbeddingModel {

    public volatile int dims = 8;
    public volatile boolean fail = false;

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        if (fail) {
            throw new IllegalStateException("Embedding API is down (simulated)");
        }
        List<Embedding> embeddings = new ArrayList<>();
        for (String text : request.getInstructions()) {
            embeddings.add(new Embedding(embed(text), embeddings.size()));
        }
        return new EmbeddingResponse(embeddings);
    }

    @Override
    public float[] embed(Document document) {
        return embed(document.getText());
    }

    @Override
    public float[] embed(String text) {
        float[] v = new float[dims];
        for (String word : text.toLowerCase(Locale.ROOT).split("\\W+")) {
            if (!word.isBlank()) {
                v[Math.floorMod(word.hashCode(), dims)] += 1;
            }
        }
        v[0] += 0.01f; // never a zero vector
        return v;
    }

    @Override
    public int dimensions() {
        return dims;
    }
}
