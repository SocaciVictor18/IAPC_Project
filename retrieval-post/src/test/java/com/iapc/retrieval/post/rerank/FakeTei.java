package com.iapc.retrieval.post.rerank;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A tiny stand-in for the Text Embeddings Inference container. Its "cross-encoder" score is the number of
 * question words found in the text, which is enough to check that the order really comes from the reranker.
 */
public class FakeTei implements AutoCloseable {

    public enum Mode { OK, ERROR, SLOW, WRONG_COUNT }

    private final HttpServer server;
    private final JsonMapper json = JsonMapper.builder().build();
    public volatile Mode mode = Mode.OK;
    public volatile int calls;

    public FakeTei() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/info", ex -> send(ex, 200,
                Map.of("model_id", "cross-encoder/ms-marco-MiniLM-L6-v2", "model_sha", "abc123")));
        server.createContext("/rerank", this::rerank);
        server.start();
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private void rerank(HttpExchange ex) throws IOException {
        calls++;
        JsonNode body = json.readTree(ex.getRequestBody().readAllBytes());
        switch (mode) {
            case ERROR -> {
                send(ex, 500, Map.of("error", "model crashed"));
                return;
            }
            case SLOW -> sleep(1500);
            default -> {
            }
        }
        List<String> words = List.of(body.get("query").asString().toLowerCase(Locale.ROOT).split("\\W+"));
        List<Map<String, Object>> scores = new ArrayList<>();
        int i = 0;
        for (JsonNode t : body.get("texts")) {
            String text = t.asString().toLowerCase(Locale.ROOT);
            double score = words.stream().filter(w -> w.length() > 2 && text.contains(w)).count();
            scores.add(Map.of("index", i++, "score", score));
        }
        scores.sort(Comparator.comparingDouble(m -> -((Double) m.get("score"))));
        if (mode == Mode.WRONG_COUNT) {
            scores = scores.subList(0, 1);
        }
        send(ex, 200, scores);
    }

    private void send(HttpExchange ex, int status, Object body) throws IOException {
        byte[] bytes = json.writeValueAsString(body).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        try {
            ex.sendResponseHeaders(status, bytes.length);
            ex.getResponseBody().write(bytes);
        } catch (IOException ignored) {
            // the client gave up (timeout test)
        }
        ex.close();
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
