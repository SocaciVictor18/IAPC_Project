# IAPC Project – Story 1: Static ingestion resources

A RAG platform built from Spring Boot microservices. **Story 1** covers the ingestion side: PDFs from
`./resources` are parsed, split into chunks, embedded and stored in **Postgres + pgvector**. The service can
update, delete and re-index them, and a manifest records what is indexed.

```
                 :8080 (only public port)
 client ──► api-gateway ──(Eureka: /ingest-static/**)──► ingest-static ──► pgvector (Postgres 17)
                 │                                          │   ▲
                 └──────────► eureka-server (127.0.0.1:8761)  │   └── ./resources/*.pdf (mounted read-only)
                                                            └──► embedding model (Ollama local or OpenAI)
```

| Module          | Port                     | What it does                                                        |
|-----------------|--------------------------|---------------------------------------------------------------------|
| `eureka-server` | 8761 (localhost only)    | Service registry                                                    |
| `api-gateway`   | **8080** (public)        | Spring Cloud Gateway (WebFlux); routes `/ingest-static/**` via Eureka |
| `ingest-static` | 8081 (internal only)     | Ingestion, update, delete, manifest, reconcile, re-index            |
| `pgvector`      | 5432 (localhost only)    | Postgres with the pgvector extension                                |
| `ollama`        | internal                 | Local embedding model (profile `ollama`, used when there is no OpenAI key) |

Stack: Java 21, Spring Boot 4.0.7, Spring Cloud 2025.1.2, Spring AI 2.0.0 (PgVectorStore, OpenAI/Ollama
embeddings), PDFBox 3, jtokkit, Testcontainers. Every module includes `spring-boot-starter-actuator`.

## Run it

Create a `.env` file in the project root (it is in `.gitignore`, never commit it).

With local embeddings (Ollama, no API key):

```
POSTGRES_PASSWORD=change-me
COMPOSE_PROFILES=ollama
EMBEDDING_PROVIDER=ollama
EMBEDDING_MODEL=nomic-embed-text
EMBEDDING_DIMENSIONS=768
```

With OpenAI (the defaults: `text-embedding-3-small`, 1536 dimensions):

```
POSTGRES_PASSWORD=change-me
LLM_API_KEY=sk-...
```

Then:

```bash
docker compose up -d --build  # first start downloads the Ollama embedding model
bash scripts/demo.sh          # runs through the 4 tasks
```

The base URL through the gateway is `http://localhost:8080/ingest-static/api`.

## Configuration

Everything is set through environment variables in `.env` (see "Run it"). There are no secrets in the repository.

| Variable | Default | Meaning |
|---|---|---|
| `POSTGRES_PASSWORD` | – (required) | DB password |
| `POSTGRES_DB` / `POSTGRES_USER` | `ragdb` / `rag` | DB name / user |
| `EMBEDDING_PROVIDER` | `openai` | `openai` or `ollama` |
| `LLM_API_KEY` | `not-set` | OpenAI key (only for `openai`) |
| `EMBEDDING_MODEL` | `text-embedding-3-small` | Embedding model name; also saved in the manifest |
| `EMBEDDING_DIMENSIONS` | `1536` | Vector size, **must match the model** (3-small = 1536, nomic-embed-text = 768, all-minilm = 384) |
| `APP_CHUNK_SIZE` | `300` | Max tokens per chunk (cl100k tokenizer) |
| `APP_CHUNK_OVERLAP` | `50` | Tokens repeated from the previous chunk (whole sentences) |
| `APP_RESOURCES_DIR` | `./resources` (`/resources` in Docker) | Folder with the PDFs |
| `APP_INGEST_ON_STARTUP` | `false` | Ingest the folder when the service starts |
| `COMPOSE_PROFILES` | – (`ollama` for local embeddings) | Also starts the Ollama container |

Only `ingest-static` has `spring.ai.vectorstore.pgvector.initialize-schema: true`, so it is the only
service that creates the `vector_store` table. `schema.sql` creates `ingestion_manifest` and `ingestion_log`.

## API (`/ingest-static/api/...` through the gateway)

| Method | Path | Task |
|---|---|---|
| POST | `/ingest` | 1, 2: ingest every PDF in the folder (new → INGESTED, changed → UPDATED, same → SKIPPED, broken → FAILED) |
| POST | `/ingest/{fileName}` | 1, 2: ingest a single file |
| GET | `/documents`, `/documents/{docId}` | 4: manifest entries |
| GET | `/documents/{docId}/chunks` | 1: the chunks and their metadata |
| GET | `/chunks/random?n=20` | 1: random chunks for the manual quality check |
| GET | `/search?q=...&k=5` | 3: similarity search (shows that deleted content is gone) |
| DELETE | `/documents/{docId}` | 3: delete all chunks of a document (unknown id → 404 with a clear message) |
| GET | `/maintenance/orphans` | 3: vectors without a manifest entry |
| GET | `/manifest/log` | 4: history of every ingest/update/skip/delete/re-index/failure |
| GET | `/maintenance/reconcile` | 4: drift between the manifest and the vector store |
| POST | `/maintenance/reindex` | 4: re-embed everything with the configured model |

Scripts: `scripts/demo.sh`, `scripts/reconcile.sh` (exit code 0 = zero drift), `scripts/sample-chunks.sh 20`.

## How each task is solved

### Task 1 – PDF ingestion
* **Parsing:** PDFBox `PDFTextStripper`, page by page, in **reading order**. A two-column PDF comes out column
  by column; Spring AI's layout reader would put both columns on the same line. Table rows stay on one line.
  `TextCleaner` fixes ligatures, words hyphenated at line ends, extra spaces, page numbers and headers/footers
  that repeat on most pages.
* **Chunking (`StructureAwareChunker`):** the page is split into blocks (headings, bullet points, paragraphs).
  Blocks are added to a chunk until `APP_CHUNK_SIZE` tokens; a paragraph that is too long is cut at a sentence
  end. The next chunk starts with the last whole sentences of the previous one (`APP_CHUNK_OVERLAP`). A chunk
  never crosses a page, so it has exactly one page number for citations.
* **Metadata on every chunk:** `doc_id`, `version`, `source`, `page`, `chunk_index`, `checksum` (+ `section`,
  `embedding_model`). Only text, source and section are embedded; the ids are left out because they would add noise.
* **No duplicates:** the `doc_id` comes from the file name and the chunk id is `UUID(doc_id#chunk_index)`. A file
  with the same SHA-256 checksum is skipped.
* **Sample set:** the course PDFs, `access_control_matrix.pdf` (2 tables) and
  `security_newsletter_two_columns.pdf` (2 columns). Evidence: `docs/evidence/random-20-chunks.txt`.

### Task 2 – Update
* A SHA-256 of the file is compared with the manifest: the same checksum gives SKIPPED; a different one gives a new version.
* Deleting the old chunks, inserting the new ones (embeddings are made here) and updating the manifest run in
  **one database transaction** (`TransactionTemplate`). Postgres MVCC means other readers see the old version until the
  commit, then the new one. They never see a mix or an empty result.
* If anything fails (embedding API down, DB error), the transaction rolls back and the previous version stays.
  The failure is logged and saved in `ingestion_log`.
* Evidence: `docs/evidence/update-run.txt`; tests `changedFileReplacesTheOldChunks` (chunk count after update)
  and `failureDuringUpdateKeepsThePreviousVersion`.

### Task 3 – Delete
* `DELETE /documents/{docId}` removes all vectors with that `doc_id` and the manifest row in one transaction.
* Search no longer returns the content, and `/maintenance/orphans` reports `0`.
* An unknown `doc_id` returns 404 `Document 'x' does not exist. Nothing was deleted.` and nothing changes.
* Evidence: Task 3 section of `docs/evidence/demo-run.txt`.

### Task 4 – Manifest and re-index
* `ingestion_manifest`: one row per document with doc_id, source, checksum, version, embedding_model,
  chunk_count and ingested_at. `ingestion_log` keeps the full history and is append only.
* **Reconcile** compares the manifest with `vector_store` and checks chunk count per doc, orphan/old-version
  vectors, embedding model and vector size. `scripts/reconcile.sh` gives exit code 0 on zero drift.
* **Re-index with another model:** change `EMBEDDING_MODEL`/`EMBEDDING_DIMENSIONS`, restart `ingest-static`
  (the log warns about the size mismatch), then `POST /maintenance/reindex`. If the size changed, the table
  is dropped and created again as `vector(N)`, and all files are embedded again. All of this runs in one
  transaction: Postgres can roll back DDL, so if it fails the old table comes back. Evidence:
  `docs/evidence/reindex-run.txt` (nomic-embed-text 768 → all-minilm 384, zero drift after).

## Tests

`mvn verify` needs Docker for Testcontainers. It runs 29 tests:
* unit tests for the PDF parser (two columns, tables, invalid file), text cleaner, chunker, ids/checksums and error handler;
* `IngestionIntegrationTest` with real Postgres + pgvector (`pgvector/pgvector:pg17`) and a fake embedding model
  that can fail on purpose or change its size. It has a success path and a failure path for each task.

## Logging

Key events are logged at INFO: config at startup, INGESTED, UPDATED, SKIPPED, DELETED, re-index and reconcile
results. Failures are logged at ERROR or WARN with the reason. The same events are stored in `ingestion_log`
(`GET /manifest/log`).

## Known limitations

* Scanned PDFs (images only) have no text. They are reported as FAILED; OCR is not part of this story.
* Reading order is the order of the text inside the PDF. For the sample files it is correct (columns,
  tables), but a badly produced PDF could still come out in a strange order.
* Writes run one at a time in a single instance (`ReentrantLock`). To run several instances, use a Postgres advisory lock instead.
