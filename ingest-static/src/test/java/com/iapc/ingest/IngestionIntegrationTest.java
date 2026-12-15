package com.iapc.ingest;

import com.iapc.ingest.ingest.IngestResult;
import com.iapc.ingest.ingest.IngestionService;
import com.iapc.ingest.registry.DocumentRepository;
import com.iapc.ingest.registry.StoredDocument;
import com.iapc.ingest.vector.VectorTable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * End-to-end test of Task 1 and Task 2 on a real Postgres + pgvector (Testcontainers) with a fake embedding model.
 * Each test starts from an empty index and its own copy of the sample PDFs.
 */
@Testcontainers
@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "spring.ai.model.embedding=none",
        "spring.ai.vectorstore.pgvector.dimensions=8",
        "app.embedding-model=fake-8",
        "app.embedding-dimensions=8",
        "app.chunk-size=120",
        "app.chunk-overlap=20"})
class IngestionIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    static Path folder;

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) throws IOException {
        folder = Files.createTempDirectory("resources");
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("app.resources-dir", folder::toString);
    }

    @TestConfiguration
    static class FakeModelConfig {
        @Bean
        @Primary
        FakeEmbeddingModel fakeEmbeddingModel() {
            return new FakeEmbeddingModel();
        }
    }

    @Autowired IngestionService ingestion;
    @Autowired DocumentRepository documents;
    @Autowired VectorTable vectorTable;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeEmbeddingModel model;

    @BeforeEach
    void reset() throws IOException {
        model.fail = false;
        jdbc.update("delete from vector_store");
        jdbc.update("delete from ingested_documents");
        try (var files = Files.list(folder)) {
            for (Path f : files.toList()) {
                Files.delete(f);
            }
        }
        Files.write(folder.resolve("access_control_matrix.pdf"), TestPdfs.sample("access_control_matrix.pdf"));
        Files.write(folder.resolve("security_newsletter_two_columns.pdf"), TestPdfs.sample("security_newsletter_two_columns.pdf"));
        Files.write(folder.resolve("password_policy.pdf"), TestPdfs.pdf(
                "1. Passwords\nPasswords have at least 14 characters.\nThey are changed after an incident.",
                "2. Multi factor login\nMFA is required for email, VPN and the payroll system."));
    }

    // ---------- Task 1: ingestion ----------

    @Test
    void sampleSetIsIngestedWithAllMetadata() {
        List<IngestResult> results = ingestion.ingestAll();

        assertThat(results).extracting(IngestResult::action).containsOnly("INGESTED");
        assertThat(documents.findAll()).hasSize(3);
        List<Map<String, Object>> chunks = vectorTable.chunksOf("password-policy");
        assertThat(chunks).hasSize(2);
        assertThat(chunks).allSatisfy(c -> assertThat(c).containsKeys("doc_id", "version", "source", "page", "chunk_index", "checksum"));
        assertThat(chunks.get(1)).containsEntry("page", 2).containsEntry("chunk_index", 1).containsEntry("version", 1);
    }

    @Test
    void runningTwiceCreatesNoDuplicates() {
        ingestion.ingestAll();
        int before = vectorTable.countAll();

        List<IngestResult> second = ingestion.ingestAll();

        assertThat(second).extracting(IngestResult::action).containsOnly("SKIPPED");
        assertThat(vectorTable.countAll()).isEqualTo(before);
    }

    @Test
    void brokenPdfFailsButTheOthersAreIngested() throws IOException {
        Files.writeString(folder.resolve("broken.pdf"), "this is not a pdf");

        List<IngestResult> results = ingestion.ingestAll();

        assertThat(results).filteredOn(r -> r.source().equals("broken.pdf")).extracting(IngestResult::action).containsExactly("FAILED");
        assertThat(documents.findAll()).hasSize(3);
    }

    // ---------- Task 2: update ----------

    @Test
    void changedFileReplacesTheOldChunks() throws IOException {
        ingestion.ingestAll();
        int before = vectorTable.countAll();
        Files.write(folder.resolve("password_policy.pdf"), TestPdfs.pdf(
                "1. Passwords\nPasswords have at least 16 characters now.",
                "2. Multi factor login\nMFA is required everywhere.",
                "3. Lockout\nAccounts lock after 5 failed logins."));

        IngestResult result = ingestion.ingestFile("password_policy.pdf");

        assertThat(result.action()).isEqualTo("UPDATED");
        assertThat(result.version()).isEqualTo(2);
        assertThat(vectorTable.countChunks("password-policy")).isEqualTo(3).isEqualTo(result.chunkCount());
        assertThat(vectorTable.chunksOf("password-policy")).allSatisfy(c -> assertThat(c).containsEntry("version", 2));
        assertThat(documents.find("password-policy")).get().extracting(StoredDocument::version).isEqualTo(2);
        assertThat(vectorTable.countAll()).isEqualTo(before - 2 + 3); // only the v1 chunks were removed
    }

    @Test
    void failureDuringUpdateKeepsThePreviousVersion() throws IOException {
        ingestion.ingestAll();
        StoredDocument before = documents.find("password-policy").orElseThrow();
        Files.write(folder.resolve("password_policy.pdf"), TestPdfs.pdf("Totally new content."));
        model.fail = true; // embedding API goes down in the middle of the update

        assertThatThrownBy(() -> ingestion.ingestFile("password_policy.pdf")).hasMessageContaining("simulated");

        assertThat(vectorTable.countChunks("password-policy")).isEqualTo(2);
        assertThat(vectorTable.chunksOf("password-policy")).allSatisfy(c -> assertThat(c).containsEntry("version", 1));
        assertThat(documents.find("password-policy")).contains(before);
    }
}
