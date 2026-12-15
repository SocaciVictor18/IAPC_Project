package com.iapc.dynamic;

import com.iapc.dynamic.extract.HtmlExtractorTest;
import com.iapc.dynamic.ingest.DynamicIngestionService;
import com.iapc.dynamic.ingest.SourceResult;
import com.iapc.dynamic.ingest.VersionedSearch;
import com.iapc.dynamic.registry.WebDocumentRepository;
import com.iapc.dynamic.vector.WebVectorTable;
import org.junit.jupiter.api.AfterAll;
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

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Story 2 on a real Postgres + pgvector (Testcontainers), a fake embedding model and a local fake web server
 * that plays the internet: a web page, a remote PDF and the GitHub API of a repository.
 */
@Testcontainers
@SpringBootTest(properties = {
        "eureka.client.enabled=false",
        "spring.ai.model.embedding=none",
        "spring.ai.vectorstore.pgvector.initialize-schema=true",
        "spring.ai.vectorstore.pgvector.dimensions=8",
        "app.embedding-model=fake-8",
        "app.chunk-size=120",
        "app.chunk-overlap=20"})
class DynamicIngestionIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer(
            DockerImageName.parse("pgvector/pgvector:pg17").asCompatibleSubstituteFor("postgres"));

    static final FakeWeb web = new FakeWeb();

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("app.github-api-url", () -> web.url("/gh-api"));
    }

    @TestConfiguration
    static class FakeModelConfig {
        @Bean
        @Primary
        FakeEmbeddingModel fakeEmbeddingModel() {
            return new FakeEmbeddingModel();
        }
    }

    @Autowired DynamicIngestionService ingestion;
    @Autowired WebDocumentRepository registry;
    @Autowired WebVectorTable vectorTable;
    @Autowired VersionedSearch search;
    @Autowired JdbcTemplate jdbc;
    @Autowired FakeEmbeddingModel model;

    static final String REPO = "https://github.com/acme/handbook";

    @AfterAll
    static void stopWeb() {
        web.close();
    }

    @BeforeEach
    void reset() {
        model.fail = false;
        jdbc.update("delete from vector_store");
        jdbc.update("delete from web_documents");
        web.clear();
        web.put("/policy.html", "text/html; charset=utf-8", HtmlExtractorTest.PAGE);
        web.put("/files/backup-guide.pdf", "application/pdf", TestPdfs.pdf(
                "1. Backups\nBackups run every night at 02:00.", "2. Restore\nA restore test is done every month."));
        // GitHub API of the repo acme/handbook: README + one file in docs/
        web.put("/gh-api/repos/acme/handbook/readme", "application/json", """
                {"path": "README.md", "html_url": "https://github.com/acme/handbook/blob/main/README.md",
                 "download_url": "%s"}""".formatted(web.url("/raw/README.md")));
        web.put("/gh-api/repos/acme/handbook/contents/docs", "application/json", """
                [{"name": "onboarding.md", "path": "docs/onboarding.md", "type": "file",
                  "html_url": "https://github.com/acme/handbook/blob/main/docs/onboarding.md",
                  "download_url": "%s"},
                 {"name": "logo.png", "path": "docs/logo.png", "type": "file", "html_url": "x", "download_url": "x"}]
                """.formatted(web.url("/raw/onboarding.md")));
        web.put("/raw/README.md", "text/plain", "# Handbook\n\n![badge](https://x/y.svg)\nHow our team works.");
        web.put("/raw/onboarding.md", "text/plain", "# Onboarding\n\n- Get a laptop\n- Enable MFA on day one");
    }

    // ---------- Task 1: internet ingestion ----------

    @Test
    void pageRemotePdfAndRepoDocsAreIngested() {
        List<SourceResult> results = ingestion.ingest(List.of(web.url("/policy.html"),
                web.url("/files/backup-guide.pdf"), REPO));

        assertThat(results).extracting(SourceResult::action).containsOnly("INGESTED");
        assertThat(results).extracting(SourceResult::docId).containsExactly(
                "web-127-0-0-1-" + web.url("").replaceAll(".*:", "") + "-policy-html",
                "pdf-127-0-0-1-" + web.url("").replaceAll(".*:", "") + "-files-backup-guide-pdf",
                "repo-github-com-acme-handbook-blob-main-readme-md",
                "repo-github-com-acme-handbook-blob-main-docs-onboarding-md");
        assertThat(registry.findAll()).extracting(d -> d.sourceType()).containsExactlyInAnyOrder("web", "pdf", "repo", "repo");

        List<Map<String, Object>> pdfChunks = vectorTable.chunksOf(results.get(1).docId());
        assertThat(pdfChunks).hasSize(2).extracting(c -> c.get("page")).containsExactly(1, 2);
        assertThat(vectorTable.chunksOf(results.get(3).docId()).getFirst().get("content")).asString()
                .contains("Enable MFA on day one");
    }

    @Test
    void sourceUrlAndFetchDateAreInTheMetadata() {
        String url = web.url("/policy.html");

        SourceResult result = ingestion.ingest(List.of(url)).getFirst();

        assertThat(vectorTable.chunksOf(result.docId())).isNotEmpty().allSatisfy(c -> {
            assertThat(c).containsEntry("source_url", url).containsEntry("source_type", "web");
            assertThat(c.get("fetched_at")).asString().matches("\\d{4}-\\d{2}-\\d{2}T.*Z");
        });
    }

    @Test
    void boilerplateIsNotIndexed() {
        SourceResult result = ingestion.ingest(List.of(web.url("/policy.html"))).getFirst();

        String indexed = vectorTable.chunksOf(result.docId()).stream()
                .map(c -> (String) c.get("content")).reduce("", String::concat);
        assertThat(indexed).contains("Passwords have at least 14 characters.")
                .doesNotContain("cookies", "About us", "All rights reserved", "Related posts");
    }

    @Test
    void failedSourceIsLoggedAndTheRestOfTheBatchContinues() {
        List<SourceResult> results = ingestion.ingest(List.of(web.url("/policy.html"), web.url("/missing.html"),
                "ftp://example.com/file.pdf", web.url("/files/backup-guide.pdf")));

        assertThat(results).extracting(SourceResult::action).containsExactly("INGESTED", "FAILED", "FAILED", "INGESTED");
        assertThat(results.get(1).message()).contains("HTTP 404");
        assertThat(results.get(2).message()).contains("Only http(s) URLs");
        assertThat(registry.findAll()).hasSize(2);
    }

    @Test
    void sameContentAgainIsSkipped() {
        ingestion.ingest(List.of(web.url("/policy.html")));
        int chunks = jdbc.queryForObject("select count(*) from vector_store", Integer.class);

        SourceResult again = ingestion.ingest(List.of(web.url("/policy.html"))).getFirst();

        assertThat(again.action()).isEqualTo("SKIPPED");
        assertThat(jdbc.queryForObject("select count(*) from vector_store", Integer.class)).isEqualTo(chunks);
    }

    // ---------- Task 2: versioning ----------

    static final String V1 = "<html><body><main><h1>Remote work</h1><p>Employees can work remotely two days per week."
            + "</p></main></body></html>";
    static final String V2 = "<html><body><main><h1>Remote work</h1><p>Employees can work remotely four days per week,"
            + " with manager approval.</p></main></body></html>";

    @Test
    void twoVersionsOfOneDocument() {
        web.put("/remote.html", "text/html", V1);
        String docId = ingestion.ingest(List.of(web.url("/remote.html"))).getFirst().docId();
        web.put("/remote.html", "text/html", V2);

        SourceResult v2 = ingestion.ingest(List.of(web.url("/remote.html"))).getFirst();

        assertThat(v2.action()).isEqualTo("UPDATED");
        assertThat(v2.version()).isEqualTo(2);
        // the old chunks are still in the store, marked as not latest, with valid_from
        List<Map<String, Object>> chunks = vectorTable.chunksOf(docId);
        assertThat(chunks).filteredOn(c -> c.get("version").equals(1)).isNotEmpty()
                .allSatisfy(c -> assertThat(c).containsEntry("is_latest", false).containsKey("valid_from"));
        assertThat(chunks).filteredOn(c -> c.get("version").equals(2)).isNotEmpty()
                .allSatisfy(c -> assertThat(c).containsEntry("is_latest", true));
        assertThat(chunks).allSatisfy(c -> assertThat(c.get("valid_from")).isNotNull());

        // default query -> only the latest version
        List<Map<String, Object>> latest = search.search("how many days remote work", 10, null, docId);
        assertThat(latest).isNotEmpty().allSatisfy(h -> assertThat(h).containsEntry("version", 2));
        assertThat(latest.getFirst().get("text")).asString().contains("four days");

        // explicit version -> the older content
        List<Map<String, Object>> old = search.search("how many days remote work", 10, 1, docId);
        assertThat(old).isNotEmpty().allSatisfy(h -> assertThat(h).containsEntry("version", 1));
        assertThat(old.getFirst().get("text")).asString().contains("two days");

        assertThat(vectorTable.versionsOf(docId)).extracting(v -> v.get("version")).containsExactly(2, 1);
    }

    @Test
    void failedUpdateKeepsTheOldVersionAsLatest() {
        web.put("/remote.html", "text/html", V1);
        String docId = ingestion.ingest(List.of(web.url("/remote.html"))).getFirst().docId();
        web.put("/remote.html", "text/html", V2);
        model.fail = true; // embedding API down while the new version is stored

        SourceResult result = ingestion.ingest(List.of(web.url("/remote.html"))).getFirst();

        assertThat(result.action()).isEqualTo("FAILED");
        assertThat(vectorTable.chunksOf(docId)).isNotEmpty()
                .allSatisfy(c -> assertThat(c).containsEntry("version", 1).containsEntry("is_latest", true));
        model.fail = false;
        assertThat(search.search("remote work", 5, null, docId)).isNotEmpty();
    }

    @Test
    void invalidSearchParametersAreRejected() {
        assertThatThrownBy(() -> search.search("x", 5, 0, null)).hasMessageContaining("version starts at 1");
        assertThatThrownBy(() -> search.search("x", 5, null, "a' or 1=1")).hasMessageContaining("Invalid docId");
    }
}
