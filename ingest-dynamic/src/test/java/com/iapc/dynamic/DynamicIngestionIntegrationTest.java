package com.iapc.dynamic;

import com.iapc.dynamic.extract.HtmlExtractorTest;
import com.iapc.dynamic.ingest.DynamicIngestionService;
import com.iapc.dynamic.ingest.SourceResult;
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
}
