package com.iapc.ingest;

import com.iapc.ingest.config.IngestProperties;
import com.iapc.ingest.ingest.IngestResult;
import com.iapc.ingest.ingest.IngestionService;
import com.iapc.ingest.ingest.NotFoundException;
import com.iapc.ingest.manifest.ManifestEntry;
import com.iapc.ingest.manifest.ManifestRepository;
import com.iapc.ingest.manifest.ReconciliationService;
import com.iapc.ingest.vector.VectorTable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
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
 * End-to-end test of the 4 tasks on a real Postgres + pgvector (Testcontainers) with a fake embedding model.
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
    @Autowired ReconciliationService reconciliation;
    @Autowired ManifestRepository manifest;
    @Autowired VectorTable vectorTable;
    @Autowired VectorStore vectorStore;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeEmbeddingModel model;
    @Autowired IngestProperties props;

    @BeforeEach
    void reset() throws IOException {
        model.fail = false;
        if (model.dims != 8) { // a re-index test changed the size, go back to 8
            model.dims = 8;
            props.setEmbeddingDimensions(8);
            props.setEmbeddingModel("fake-8");
            vectorTable.recreate(8);
        }
        jdbc.update("delete from vector_store");
        jdbc.update("delete from ingestion_manifest");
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
        assertThat(manifest.findAll()).hasSize(3);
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
        assertThat(manifest.findAll()).hasSize(3);
    }

    // ---------- Task 2: update ----------

    @Test
    void changedFileReplacesTheOldChunks() throws IOException {
        ingestion.ingestAll();
        Files.write(folder.resolve("password_policy.pdf"), TestPdfs.pdf(
                "1. Passwords\nPasswords have at least 16 characters now.",
                "2. Multi factor login\nMFA is required everywhere.",
                "3. Lockout\nAccounts lock after 5 failed logins."));

        IngestResult result = ingestion.ingestFile("password_policy.pdf");

        assertThat(result.action()).isEqualTo("UPDATED");
        assertThat(result.version()).isEqualTo(2);
        assertThat(vectorTable.countChunks("password-policy")).isEqualTo(3).isEqualTo(result.chunkCount());
        assertThat(vectorTable.chunksOf("password-policy")).allSatisfy(c -> assertThat(c).containsEntry("version", 2));
        assertThat(manifest.find("password-policy")).get().extracting(ManifestEntry::version).isEqualTo(2);
        assertThat(vectorTable.orphans()).isEmpty();
    }

    @Test
    void failureDuringUpdateKeepsThePreviousVersion() throws IOException {
        ingestion.ingestAll();
        ManifestEntry before = manifest.find("password-policy").orElseThrow();
        Files.write(folder.resolve("password_policy.pdf"), TestPdfs.pdf("Totally new content."));
        model.fail = true; // embedding API goes down in the middle of the update

        assertThatThrownBy(() -> ingestion.ingestFile("password_policy.pdf")).hasMessageContaining("simulated");

        assertThat(vectorTable.countChunks("password-policy")).isEqualTo(2);
        assertThat(vectorTable.chunksOf("password-policy")).allSatisfy(c -> assertThat(c).containsEntry("version", 1));
        assertThat(manifest.find("password-policy")).contains(before);
    }

    // ---------- Task 3: delete ----------

    @Test
    void deleteRemovesAllChunksAndSearchDoesNotFindThem() {
        ingestion.ingestAll();

        Map<String, Object> result = ingestion.delete("password-policy");

        assertThat(result).containsEntry("deletedChunks", 2);
        assertThat(vectorTable.countChunks("password-policy")).isZero();
        assertThat(manifest.find("password-policy")).isEmpty();
        List<Document> hits = vectorStore.similaritySearch(SearchRequest.builder()
                .query("Passwords have at least 14 characters").topK(10).build());
        assertThat(hits).noneMatch(d -> "password-policy".equals(d.getMetadata().get("doc_id")));
        assertThat(vectorTable.orphans()).isEmpty();
    }

    @Test
    void deletingAnUnknownDocumentIsSafe() {
        ingestion.ingestAll();
        int before = vectorTable.countAll();

        assertThatThrownBy(() -> ingestion.delete("does-not-exist"))
                .isInstanceOf(NotFoundException.class)
                .hasMessage("Document 'does-not-exist' does not exist. Nothing was deleted.");
        assertThat(vectorTable.countAll()).isEqualTo(before);
    }

    // ---------- Task 4: manifest, reconcile, re-index ----------

    @Test
    void reconcileShowsZeroDriftAfterIngestion() {
        ingestion.ingestAll();

        Map<String, Object> report = reconciliation.reconcile();

        assertThat(report).containsEntry("status", "OK").containsEntry("drift", 0);
        assertThat(report.get("chunksInManifest")).isEqualTo(report.get("chunksInVectorStore"));
        ManifestEntry e = manifest.find("password-policy").orElseThrow();
        assertThat(e.embeddingModel()).isEqualTo("fake-8");
        assertThat(e.checksum()).hasSize(64);
        assertThat(e.ingestedAt()).isNotNull();
    }

    @Test
    void reconcileFindsDriftWhenVectorsAreMissing() {
        ingestion.ingestAll();
        jdbc.update("delete from vector_store where metadata->>'doc_id' = 'password-policy' and metadata->>'chunk_index' = '1'");

        Map<String, Object> report = reconciliation.reconcile();

        assertThat(report).containsEntry("status", "DRIFT").containsEntry("drift", 1);
    }

    @Test
    void reindexWithAnotherEmbeddingModel() {
        ingestion.ingestAll();
        int chunks = vectorTable.countAll();
        model.dims = 16; // "new model" with another vector size
        props.setEmbeddingDimensions(16);
        props.setEmbeddingModel("fake-16");

        List<IngestResult> results = ingestion.reindex();

        assertThat(results).hasSize(3).extracting(IngestResult::action).containsOnly("REINDEXED");
        assertThat(vectorTable.currentDimensions()).isEqualTo(16);
        assertThat(vectorTable.countAll()).isEqualTo(chunks);
        assertThat(manifest.findAll()).extracting(ManifestEntry::embeddingModel).containsOnly("fake-16");
        assertThat(reconciliation.reconcile()).containsEntry("drift", 0);
        assertThat(vectorStore.similaritySearch(SearchRequest.builder().query("MFA payroll").topK(1).build())).hasSize(1);
    }

    @Test
    void failedReindexKeepsTheOldIndex() {
        ingestion.ingestAll();
        int chunks = vectorTable.countAll();
        model.dims = 16;
        props.setEmbeddingDimensions(16);
        props.setEmbeddingModel("fake-16");
        model.fail = true;

        assertThatThrownBy(() -> ingestion.reindex()).hasMessageContaining("simulated");

        assertThat(vectorTable.currentDimensions()).isEqualTo(8); // DROP TABLE was rolled back too
        assertThat(vectorTable.countAll()).isEqualTo(chunks);
        assertThat(manifest.findAll()).extracting(ManifestEntry::embeddingModel).containsOnly("fake-8");
    }
}
