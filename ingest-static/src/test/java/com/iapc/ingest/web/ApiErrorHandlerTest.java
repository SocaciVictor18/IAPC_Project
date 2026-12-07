package com.iapc.ingest.web;

import com.iapc.ingest.ingest.NotFoundException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ApiErrorHandlerTest {

    private final ApiErrorHandler handler = new ApiErrorHandler();

    @Test
    void unknownDocumentGives404WithTheMessage() {
        var response = handler.notFound(new NotFoundException("Document 'x' does not exist. Nothing was deleted."));

        assertThat(response.getStatusCode().value()).isEqualTo(404);
        assertThat(response.getBody()).containsEntry("error", "Document 'x' does not exist. Nothing was deleted.");
    }

    @Test
    void badInputGives400() {
        var response = handler.badRequest(new IllegalArgumentException("Invalid file name"));

        assertThat(response.getStatusCode().value()).isEqualTo(400);
    }
}
