package com.iapc.common;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

/** Ids and checksums used by the ingestion. */
public final class DocumentIds {

    private DocumentIds() {
    }

    /**
     * Stable doc_id from the file name: "Access Control Matrix.pdf" -> "access-control-matrix".
     * It does not depend on the content, so a changed file keeps its doc_id and becomes a new version.
     */
    public static String docId(String fileName) {
        String name = fileName.replaceFirst("(?i)\\.pdf$", "").toLowerCase(Locale.ROOT);
        String id = name.replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        if (id.isEmpty()) {
            throw new IllegalArgumentException("Cannot build a doc_id from file name '" + fileName + "'");
        }
        return id;
    }

    /**
     * Stable doc_id for an internet source: "https://www.postgresql.org/docs/mvcc.html" -> "web-postgresql-org-docs-mvcc-html".
     * Long URLs are cut and get a short hash, so two different URLs never share an id.
     */
    public static String fromUrl(String prefix, String url) {
        String noScheme = url.replaceFirst("(?i)^https?://(www\\.)?", "").toLowerCase(Locale.ROOT);
        String id = prefix + "-" + noScheme.replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
        if (id.length() > 80) {
            id = id.substring(0, 70).replaceAll("-$", "") + "-" + sha256(url.getBytes(StandardCharsets.UTF_8)).substring(0, 8);
        }
        return id;
    }

    /** SHA-256 of the file bytes: same content = same checksum, so we know when a file changed. */
    public static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Same doc + same chunk index = same id, so running the ingestion twice cannot create duplicates. */
    public static String chunkId(String docId, int chunkIndex) {
        return UUID.nameUUIDFromBytes((docId + "#" + chunkIndex).getBytes(StandardCharsets.UTF_8)).toString();
    }
}
