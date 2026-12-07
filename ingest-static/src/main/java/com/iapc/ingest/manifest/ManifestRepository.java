package com.iapc.ingest.manifest;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

/** Plain SQL on the ingestion_manifest table (schema.sql). */
@Repository
public class ManifestRepository {

    private static final RowMapper<ManifestEntry> ROW = (rs, i) -> new ManifestEntry(
            rs.getString("doc_id"), rs.getString("source"), rs.getString("checksum"), rs.getInt("version"),
            rs.getString("embedding_model"), rs.getInt("chunk_count"), rs.getTimestamp("ingested_at").toInstant());

    private final JdbcTemplate jdbc;

    public ManifestRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<ManifestEntry> find(String docId) {
        return jdbc.query("select * from ingestion_manifest where doc_id = ?", ROW, docId).stream().findFirst();
    }

    public List<ManifestEntry> findAll() {
        return jdbc.query("select * from ingestion_manifest order by doc_id", ROW);
    }

    public void upsert(ManifestEntry e) {
        jdbc.update("""
                insert into ingestion_manifest (doc_id, source, checksum, version, embedding_model, chunk_count, ingested_at)
                values (?, ?, ?, ?, ?, ?, ?)
                on conflict (doc_id) do update set source = excluded.source, checksum = excluded.checksum,
                    version = excluded.version, embedding_model = excluded.embedding_model,
                    chunk_count = excluded.chunk_count, ingested_at = excluded.ingested_at
                """, e.docId(), e.source(), e.checksum(), e.version(), e.embeddingModel(), e.chunkCount(),
                Timestamp.from(e.ingestedAt()));
    }

    public int delete(String docId) {
        return jdbc.update("delete from ingestion_manifest where doc_id = ?", docId);
    }

    public void deleteAll() {
        jdbc.update("delete from ingestion_manifest");
    }
}
