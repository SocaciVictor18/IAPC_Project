package com.iapc.retrieval.pre.web;

import com.iapc.retrieval.pre.filter.FilterFields;
import com.iapc.retrieval.pre.filter.InvalidFilterException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Turns exceptions into a short JSON error instead of a stack trace. */
@RestControllerAdvice
public class ApiErrorHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiErrorHandler.class);

    /** Story 3 Task 1: an invalid filter -> 400 with the fields and operators that ARE allowed. */
    @ExceptionHandler(InvalidFilterException.class)
    public ResponseEntity<Map<String, Object>> invalidFilter(InvalidFilterException e) {
        log.warn("Invalid filter refused: {}", e.getMessage());
        Map<String, Object> body = body(HttpStatus.BAD_REQUEST, e.getMessage());
        body.put("validFields", FilterFields.describe());
        body.put("syntax", "filter=field:op:value (OR with |, AND with several filter params), e.g. "
                + "filter=source_type:eq:web|source_type:eq:pdf&filter=page:gte:2");
        return ResponseEntity.badRequest().body(body);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(body(HttpStatus.BAD_REQUEST, e.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> other(Exception e) {
        if (e instanceof ErrorResponse spring) { // Spring's own errors (missing parameter, unknown URL…) keep their status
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
