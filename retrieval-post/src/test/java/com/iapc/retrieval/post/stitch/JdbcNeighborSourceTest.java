package com.iapc.retrieval.post.stitch;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The neighbor SQL on a real Postgres, with rows shaped like the ones Spring AI writes. */
@Testcontainers
class JdbcNeighborSourceTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    static JdbcTemplate jdbc;

    @BeforeAll
    static void data() {
        jdbc = new JdbcTemplate(new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(),
                postgres.getPassword()));
        jdbc.execute("create table vector_store (id uuid primary key, content text, metadata json)");
        row("laptop", 1, 0, "v1 chunk 0");
        row("laptop", 1, 1, "v1 chunk 1");
        row("laptop", 2, 0, "v2 chunk 0");
        row("laptop", 2, 1, "v2 chunk 1");
        row("laptop", 2, 2, "v2 chunk 2");
        row("laptop-other", 2, 1, "other doc");
    }

    static void row(String docId, int version, int index, String text) {
        jdbc.update("insert into vector_store values (?, ?, ?::json)", UUID.randomUUID(), text,
                "{\"doc_id\":\"" + docId + "\",\"version\":" + version + ",\"chunk_index\":" + index + "}");
    }

    @Test
    void onlyTheSameDocumentAndVersionAreReturned() {
        assertThat(new JdbcNeighborSource(jdbc).chunks("laptop", 2, 0, 1))
                .containsExactly(java.util.Map.entry(0, "v2 chunk 0"), java.util.Map.entry(1, "v2 chunk 1"));
    }

    @Test
    void indexesOutsideTheDocumentAreSimplyMissing() {
        assertThat(new JdbcNeighborSource(jdbc).chunks("laptop", 2, 2, 3)).containsOnlyKeys(2);
        assertThat(new JdbcNeighborSource(jdbc).chunks("nothing", 1, 0, 5)).isEmpty();
    }
}
