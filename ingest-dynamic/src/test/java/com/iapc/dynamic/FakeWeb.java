package com.iapc.dynamic;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** A tiny local web server for the tests: path -> content. Unknown paths give 404. */
public class FakeWeb implements AutoCloseable {

    private final HttpServer server;
    private final Map<String, Page> pages = new ConcurrentHashMap<>();

    public FakeWeb() {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/", exchange -> {
            Page page = pages.get(exchange.getRequestURI().getPath());
            byte[] body = page == null ? "not found".getBytes(StandardCharsets.UTF_8) : page.body();
            exchange.getResponseHeaders().add("Content-Type", page == null ? "text/plain" : page.contentType());
            exchange.sendResponseHeaders(page == null ? 404 : 200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
    }

    public String url(String path) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + path;
    }

    public void put(String path, String contentType, byte[] body) {
        pages.put(path, new Page(contentType, body));
    }

    public void put(String path, String contentType, String body) {
        put(path, contentType, body.getBytes(StandardCharsets.UTF_8));
    }

    public void clear() {
        pages.clear();
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private record Page(String contentType, byte[] body) {
    }
}
