package com.iapc.ingest.ingest;

/** Unknown document or file. Turned into a 404 with a clear message by ApiErrorHandler. */
public class NotFoundException extends RuntimeException {

    public NotFoundException(String message) {
        super(message);
    }
}
