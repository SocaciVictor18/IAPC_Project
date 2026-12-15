package com.iapc.retrieval.pre.filter;

/** A filter from the URL that is not allowed. The API answers 400 with the list of valid fields. */
public class InvalidFilterException extends RuntimeException {

    public InvalidFilterException(String message) {
        super(message);
    }
}
