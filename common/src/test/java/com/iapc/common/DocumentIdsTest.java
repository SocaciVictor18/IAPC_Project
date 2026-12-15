package com.iapc.common;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocumentIdsTest {

    @Test
    void docIdComesFromTheFileName() {
        assertThat(DocumentIds.docId("Access Control Matrix.PDF")).isEqualTo("access-control-matrix");
        assertThat(DocumentIds.docId("scope_roles.pdf")).isEqualTo("scope-roles");
    }

    @Test
    void docIdFromUrlIsStableAndShort() {
        assertThat(DocumentIds.fromUrl("web", "https://www.postgresql.org/docs/current/mvcc-intro.html"))
                .isEqualTo("web-postgresql-org-docs-current-mvcc-intro-html");
        String longUrl = "https://example.com/" + "a/".repeat(60) + "page.html";
        assertThat(DocumentIds.fromUrl("web", longUrl)).hasSizeLessThanOrEqualTo(80)
                .isNotEqualTo(DocumentIds.fromUrl("web", longUrl + "?x=1"));
    }

    @Test
    void checksumChangesOnlyWhenContentChanges() {
        byte[] a = "version 1".getBytes(StandardCharsets.UTF_8);

        assertThat(DocumentIds.sha256(a)).isEqualTo(DocumentIds.sha256(a.clone())).hasSize(64);
        assertThat(DocumentIds.sha256(a)).isNotEqualTo(DocumentIds.sha256("version 2".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void chunkIdIsStable() {
        assertThat(DocumentIds.chunkId("policy", 3)).isEqualTo(DocumentIds.chunkId("policy", 3))
                .isNotEqualTo(DocumentIds.chunkId("policy", 4));
    }

    @Test
    void fileNameWithoutLettersIsRejected() {
        assertThatThrownBy(() -> DocumentIds.docId("---.pdf")).isInstanceOf(IllegalArgumentException.class);
    }
}
