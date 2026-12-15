package com.iapc.dynamic.fetch;

import com.iapc.dynamic.config.DynamicProperties;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;

/**
 * Downloads one URL with a timeout and a size limit.
 * (SSRF protection and the domain allowlist are Story 2 Task 4, done by a team mate.)
 */
@Component
public class WebFetcher {

    private final DynamicProperties props;
    private final HttpClient client;

    public WebFetcher(DynamicProperties props) {
        this.props = props;
        this.client = HttpClient.newBuilder()
                .connectTimeout(props.getFetchTimeout())
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public FetchedResource fetch(String url) {
        URI uri = toUri(url);
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(props.getFetchTimeout())
                .header("User-Agent", props.getUserAgent())
                .GET()
                .build();
        try {
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream body = response.body()) {
                if (response.statusCode() >= 400) {
                    throw new IllegalStateException(url + " returned HTTP " + response.statusCode());
                }
                byte[] bytes = body.readNBytes((int) props.getMaxBytes() + 1);
                if (bytes.length > props.getMaxBytes()) {
                    throw new IllegalStateException(url + " is bigger than " + props.getMaxBytes() + " bytes");
                }
                String contentType = response.headers().firstValue("Content-Type").orElse("");
                return new FetchedResource(response.uri().toString(), contentType, bytes, Instant.now());
            }
        } catch (IOException e) {
            // some network errors have no message (unknown host, refused connection), so also give the type
            String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            throw new UncheckedIOException("Cannot download " + url + ": " + reason, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while downloading " + url, e);
        }
    }

    static URI toUri(String url) {
        try {
            URI uri = URI.create(url.strip());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
            if (!scheme.equals("http") && !scheme.equals("https") || uri.getHost() == null) {
                throw new IllegalArgumentException("Only http(s) URLs can be ingested: " + url);
            }
            return uri;
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid URL '" + url + "': " + e.getMessage(), e);
        }
    }
}
