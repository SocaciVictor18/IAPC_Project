package com.iapc.ingest.registry;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

/** Plain SQL on the ingested_documents table (schema.sql): last checksum and version of every file. */
@Repository
public class DocumentRepository {

    private static final RowMapper<StoredDocument> ROW = (rs, i) -> new StoredDocument(
            rs.getString("doc_id"), rs.getString("source"), rs.getString("checksum"), rs.getInt("version"),
            rs.getInt("chunk_count"), rs.getTimestamp("updated_at").toInstant());

    private final JdbcTemplate jdbc;

    public DocumentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<StoredDocument> find(String docId) {
        return jdbc.query("select * from ingested_documents where doc_id = ?", ROW, docId).stream().findFirst();
    }

    public List<StoredDocument> findAll() {
        return jdbc.query("select * from ingested_documents order by doc_id", ROW);
    }

    public void upsert(StoredDocument d) {
        jdbc.update("""
                insert into ingested_documents (doc_id, source, checksum, version, chunk_count, updated_at)
                values (?, ?, ?, ?, ?, ?)
                on conflict (doc_id) do update set source = excluded.source, checksum = excluded.checksum,
                    version = excluded.version, chunk_count = excluded.chunk_count, updated_at = excluded.updated_at
                """, d.docId(), d.source(), d.checksum(), d.version(), d.chunkCount(), Timestamp.from(d.updatedAt()));
    }
}
