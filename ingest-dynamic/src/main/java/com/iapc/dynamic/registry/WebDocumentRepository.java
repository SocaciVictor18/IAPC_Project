package com.iapc.dynamic.registry;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

/** Plain SQL on the web_documents table (schema.sql). */
@Repository
public class WebDocumentRepository {

    private static final RowMapper<WebDocument> ROW = (rs, i) -> new WebDocument(
            rs.getString("doc_id"), rs.getString("source_url"), rs.getString("source_type"), rs.getString("title"),
            rs.getString("checksum"), rs.getInt("version"), rs.getInt("chunk_count"),
            rs.getTimestamp("fetched_at").toInstant());

    private final JdbcTemplate jdbc;

    public WebDocumentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<WebDocument> find(String docId) {
        return jdbc.query("select * from web_documents where doc_id = ?", ROW, docId).stream().findFirst();
    }

    public List<WebDocument> findAll() {
        return jdbc.query("select * from web_documents order by doc_id", ROW);
    }

    public void upsert(WebDocument d) {
        jdbc.update("""
                insert into web_documents (doc_id, source_url, source_type, title, checksum, version, chunk_count, fetched_at)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (doc_id) do update set source_url = excluded.source_url, source_type = excluded.source_type,
                    title = excluded.title, checksum = excluded.checksum, version = excluded.version,
                    chunk_count = excluded.chunk_count, fetched_at = excluded.fetched_at
                """, d.docId(), d.sourceUrl(), d.sourceType(), d.title(), d.checksum(), d.version(), d.chunkCount(),
                Timestamp.from(d.fetchedAt()));
    }
}
