package com.iapc.retrieval.post.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.HttpStatusCodeException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Turns exceptions into a short JSON error instead of a stack trace. */
@RestControllerAdvice
public class ApiErrorHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiErrorHandler.class);

    /** retrieval-pre answered with an error (e.g. 400 for an invalid filter): pass it on as it is. */
    @ExceptionHandler(HttpStatusCodeException.class)
    public ResponseEntity<String> downstream(HttpStatusCodeException e) {
        log.warn("retrieval-pre answered {}", e.getStatusCode());
        return ResponseEntity.status(e.getStatusCode()).contentType(MediaType.APPLICATION_JSON)
                .body(e.getResponseBodyAsString());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(body(HttpStatus.BAD_REQUEST, e.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> other(Exception e) {
        if (e instanceof ErrorResponse spring) { // Spring's own errors (missing parameter, unknown URL...) keep their status
            HttpStatus status = HttpStatus.valueOf(spring.getStatusCode().value());
            return ResponseEntity.status(status).body(body(status, e.getMessage()));
        }
        log.error("Request failed", e);
        return ResponseEntity.internalServerError().body(body(HttpStatus.INTERNAL_SERVER_ERROR, e.getMessage()));
    }

    private static Map<String, Object> body(HttpStatus status, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status.value());
        body.put("error", message == null ? status.getReasonPhrase() : message);
        body.put("timestamp", Instant.now().toString());
        return body;
    }
}
