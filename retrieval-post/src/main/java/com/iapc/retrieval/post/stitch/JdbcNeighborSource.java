package com.iapc.retrieval.post.stitch;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.Map;
import java.util.TreeMap;

/** Reads neighbor chunks from the shared vector_store table (same doc_id AND same version, so never another doc). */
@Repository
public class JdbcNeighborSource implements NeighborSource {

    private final JdbcTemplate jdbc;

    public JdbcNeighborSource(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<Integer, String> chunks(String docId, int version, int fromIndex, int toIndex) {
        Map<Integer, String> out = new TreeMap<>();
        jdbc.query("""
                select (metadata->>'chunk_index')::int as idx, content from vector_store
                where metadata->>'doc_id' = ? and (metadata->>'version')::int = ?
                  and (metadata->>'chunk_index')::int between ? and ?
                """, rs -> {
            out.put(rs.getInt("idx"), rs.getString("content"));
        }, docId, version, fromIndex, toIndex);
        return out;
    }
}
