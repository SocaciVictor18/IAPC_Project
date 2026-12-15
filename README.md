# IAPC Project – Epic 1: RAG

A RAG platform built from Spring Boot microservices. This repository holds **Task 1 and Task 2 of every story**
of the RAG epic. Tasks 3 and 4 of each story are done by the other team members.

| Story | Task 1 | Task 2 |
|---|---|---|
| 1. Static ingestion | PDF ingestion | Update process |
| 2. Dynamic ingestion | Internet ingestion | Versioning |
| 3. Pre-retrieval pipeline | Safe metadata filtering | Query normalization |
| 4. Post-retrieval pipeline | Cross-encoder reranker | Neighbor stitching |

```
                           :8080 (the only public port)
 client ──► api-gateway ──(Eureka: /<service>/**)──┬──► ingest-static  (S1) ◄── ./resources/*.pdf
                 │                                 ├──► ingest-dynamic (S2) ◄── internet / demo-site
                 │                                 ├──► retrieval-pre  (S3) ── normalize + filter + vector search
                 │                                 └──► retrieval-post (S4) ── calls retrieval-pre (top 20)
                 └──► eureka-server (127.0.0.1:8761)                        ├──► reranker (cross-encoder, TEI)
                                                                            └──► neighbor chunks
 ingest-* and retrieval-pre ──► embedding model (Ollama local or OpenAI)
 everything ──► pgvector (Postgres 17, one vector_store table)
```

| Module          | Port                     | What it does                                                        |
|-----------------|--------------------------|---------------------------------------------------------------------|
| `eureka-server` | 8761 (localhost only)    | Service registry                                                    |
| `api-gateway`   | **8080** (public)        | Spring Cloud Gateway (WebFlux); routes `/<service>/**` via Eureka   |
| `ingest-static` | 8081 (internal only)     | Story 1: PDF ingestion and update                                   |
| `ingest-dynamic`| 8082 (internal only)     | Story 2: web pages, remote PDFs and GitHub repo docs                |
| `retrieval-pre` | 8083 (internal only)     | Story 3: query normalization + validated metadata filters + search  |
| `retrieval-post` | 8084 (internal only)    | Story 4: top-20 -> cross-encoder rerank -> top-5 -> neighbor stitching |
| `reranker`      | – (internal only)        | Hugging Face Text Embeddings Inference with the pinned cross-encoder |
| `common`        | – (library)              | PDF parsing, chunking, ids and checksums shared by both ingestions  |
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
docker compose up -d --build  # first start downloads the Ollama embedding model and the reranker model
bash scripts/demo.sh          # all 8 tasks, through the gateway
bash scripts/demo.sh 3        # only one story (1, 2, 3 or 4)
```

The demo needs internet for Story 2 Task 1 (a PostgreSQL docs page, an arXiv PDF, the pgvector GitHub repo).
The output of a run on an empty database is in `docs/evidence/demo-run.txt`. Postman: `postman/`.

## Configuration

Everything is set through environment variables in `.env` (see "Run it"). There are no secrets in the repository.

| Variable | Default | Meaning |
|---|---|---|
| `POSTGRES_PASSWORD` | – (required) | DB password |
| `POSTGRES_DB` / `POSTGRES_USER` | `ragdb` / `rag` | DB name / user |
| `EMBEDDING_PROVIDER` | `openai` | `openai` or `ollama` |
| `LLM_API_KEY` | `not-set` | OpenAI key (only for `openai`) |
| `EMBEDDING_MODEL` | `text-embedding-3-small` | Embedding model name; saved in the chunk metadata |
| `EMBEDDING_DIMENSIONS` | `1536` | Vector size, **must match the model** (3-small = 1536, nomic-embed-text = 768) |
| `APP_CHUNK_SIZE` | `300` | Max tokens per chunk (cl100k tokenizer) |
| `APP_CHUNK_OVERLAP` | `50` | Tokens repeated from the previous chunk (whole sentences) |
| `APP_RESOURCES_DIR` | `./resources` (`/resources` in Docker) | Folder with the PDFs |
| `APP_INGEST_ON_STARTUP` | `false` | Ingest the folder when the service starts |
| `APP_FETCH_TIMEOUT` | `20s` | Timeout of one download (Story 2) |
| `APP_FETCH_MAX_BYTES` | `10485760` | Bigger downloads are refused (Story 2) |
| `APP_MAX_REPO_FILES` | `10` | Markdown files taken from a repo's `docs/` folder (Story 2) |
| `APP_MAX_TOP_K` | `50` | Largest `k` a search may ask for (Story 3) |
| `APP_QUERY_MAX_LENGTH` | `500` | Longer questions are cut before normalization (Story 3) |
| `RERANKER_TIMEOUT` | `3s` | Slower reranker -> the original order is kept (Story 4) |
| `APP_STITCH_TOKEN_BUDGET` | `1500` | Max tokens of all stitched passages together (Story 4) |
| `COMPOSE_PROFILES` | – (`ollama` for local embeddings) | Also starts the Ollama container |

Only `ingest-static` has `spring.ai.vectorstore.pgvector.initialize-schema: true`, so it is the only
service that creates the `vector_store` table.

## Story 1 – Static ingestion (`/ingest-static/api/...`)

| Method | Path | Task |
|---|---|---|
| POST | `/ingest` | 1, 2: ingest every PDF in the folder (new → INGESTED, changed → UPDATED, same → SKIPPED, broken → FAILED) |
| POST | `/ingest/{fileName}` | 1, 2: ingest a single file |
| GET | `/documents`, `/documents/{docId}` | 2: last checksum and version of every file |
| GET | `/documents/{docId}/chunks` | 1: the chunks and their metadata |
| GET | `/chunks/random?n=20` | 1: random chunks for the manual quality check |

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
* A SHA-256 of the file is compared with the one saved in `ingested_documents`: the same checksum gives SKIPPED;
  a different one gives a new version.
* Deleting the old chunks, inserting the new ones (embeddings are made here) and saving the new checksum run in
  **one database transaction** (`TransactionTemplate`). Postgres MVCC means other readers see the old version until the
  commit, then the new one. They never see a mix or an empty result.
* If anything fails (embedding API down, DB error), the transaction rolls back and the previous version stays.
  The failure is logged at ERROR.
* Evidence: `docs/evidence/update-run.txt`; tests `changedFileReplacesTheOldChunks` (chunk count after update)
  and `failureDuringUpdateKeepsThePreviousVersion`.

## Story 2 – Dynamic ingestion (`/ingest-dynamic/api/...`)

| Method | Path | Task |
|---|---|---|
| POST | `/ingest` with `{"urls": [...]}` | 1: ingest web pages, remote PDFs and GitHub repos |
| GET | `/documents` | 1: every internet source with its type, title, version and fetch date |
| GET | `/documents/{docId}/chunks` | 1, 2: the chunks and their metadata (every version) |
| GET | `/documents/{docId}/versions` | 2: every version with `is_latest`, `valid_from`, `valid_to` |
| GET | `/search?q=...&k=5[&version=N][&docId=...]` | 2: default = latest version only; `version=N` = that (older) version |

### Task 1 – Internet ingestion
* **Three kinds of sources**, detected from the URL and the `Content-Type`:
  * a **web page** (HTML) → `HtmlExtractor` (jsoup);
  * a **remote PDF** (`application/pdf` or a file starting with `%PDF-`) → the same `PdfParser` as Story 1;
  * a **GitHub repository** (`https://github.com/owner/repo`) → the README and the markdown files of `docs/`
    through the public GitHub API, each file is a document (`MarkdownExtractor`).
* **Boilerplate removal:** `<nav>`, `<header>`, `<footer>`, `<aside>`, scripts, styles, forms and every element whose
  id/class contains words like `cookie`, `consent`, `banner`, `menu`, `sidebar`, `share`. If the page has a `<main>` or
  `<article>`, only that part is kept. Headings become `# Title`, list items `- item`, table rows `a | b`, so the
  structure-aware chunker of Story 1 works the same way (it now also knows markdown headings).
* **Metadata:** the Story 1 schema plus `source_url`, `fetched_at` (ISO date), `source_type` (`web`, `pdf`, `repo`)
  and `title`. The doc_id comes from the URL (`web-postgresql-org-docs-current-mvcc-intro-html`).
* **One failed source does not stop the batch:** each URL is handled in its own try/catch; a failure (404, timeout,
  bad URL, unsupported content type, file too big) is logged at WARN and returned as `FAILED` with the reason.
* The checksum is computed on the **clean text**, so a page whose HTML changes only in ads or timestamps is SKIPPED.
* Downloads have a timeout and a size limit. SSRF protection and the domain allowlist are Story 2 Task 4.
* Tests: `DynamicIngestionIntegrationTest` (a local fake web server plays the page, the PDF and the GitHub API),
  `HtmlExtractorTest`, `MarkdownExtractorTest`.

### Task 2 – Versioning
* A source whose clean text changed becomes **version N+1**. The old chunks are **not deleted**: their metadata
  becomes `is_latest=false` (+ `valid_to`), and the new chunks get `is_latest=true` and `valid_from`.
* Marking the old version and inserting the new one run in **one transaction**, so there is always exactly one
  latest version. If the embedding fails, the old version stays the latest (`failedUpdateKeepsTheOldVersionAsLatest`).
* The version is part of the chunk id (`UUID(doc_id#vN#chunk_index)`), so old and new chunks never clash.
* **Retrieval defaults to latest:** `/search` adds the filter `is_latest == true`; with `version=N` it uses
  `version == N` instead and returns the older content. The filters are built with Spring AI's
  `FilterExpressionBuilder`, never from raw strings.
* Story 1 documents keep only their current version, so their chunks are always `is_latest=true` too and the
  "latest by default" rule works for every document in the store.
* Demo: `demo-site/` is served by a small nginx container (`http://demo-site/remote-work.html` inside Docker).
  Copy `demo-site/versions/remote-work-v2.html` over `demo-site/remote-work.html` and ingest again.
* Test: `twoVersionsOfOneDocument` proves both behaviours (default = latest, `version=1` = old content).

## Story 3 – Pre-retrieval pipeline (`/retrieval-pre/api/...`)

| Method | Path | Task |
|---|---|---|
| GET | `/search?q=...&k=5&filter=...` | 1: similarity search with a validated metadata filter |
| GET | `/filters` | 1: the whitelist of fields and operators |
| GET | `/normalize?q=...` | 2: only the normalization (original, normalized, rules applied) |

### Task 1 – Safe metadata filtering
* **Syntax:** `filter=field:op:value` (`field:value` means `eq`). Inside one parameter `|` means **OR**; several
  `filter` parameters are joined with **AND**. `in`/`nin` take values separated by `,`.
  Example: `filter=source_type:eq:web|source_type:eq:pdf&filter=page:gte:2` → `(web OR pdf) AND page >= 2`.
* **Whitelist** (`FilterFields`): `doc_id`, `source`, `source_type`, `section` (text: `eq ne in nin`),
  `version`, `page`, `chunk_index` (number: `eq ne gt gte lt lte in nin`), `is_latest` (boolean: `eq ne`).
  Any other field or operator, a wrong type (`page:eq:two`), a text with quotes/backslashes or longer than 200,
  more than 10 conditions → **400** with the error, the list of valid fields/operators and the syntax.
* **Raw strings never reach the database:** `FilterParser` turns the parameters into a `MetadataFilter` of typed
  values (Integer, Boolean, safe String), then into a Spring AI `Filter.Expression` with `FilterExpressionBuilder`.
* **Null filter** (no `filter` parameter) falls through to the standard search. When the filter does not mention
  `version` or `is_latest`, `is_latest == true` is added, so only the latest versions are searched (Story 2 Task 2).
* Story 1 chunks have `source_type=file`, Story 2 chunks `web`, `pdf` or `repo`.
* **Postman collection:** `postman/retrieval-pre.postman_collection.json` (single field, OR, AND, mixed,
  old version, four 400 cases, the whitelist).
* Tests: `FilterParserTest` (types, AND/OR, every refusal, injection attempts) and `RetrievalPreIntegrationTest`
  (filters on a real pgvector, 400 answer through MockMvc).

### Task 2 – Query normalization
Every question goes through `QueryNormalizer` before it is embedded. The rules run **in this order**, and all
regexes are compiled once (`static final Pattern`):

| # | Rule | Example |
|---|---|---|
| 1 | `unicode-nfkc` | `ﬁle`, `ＭＦＡ`, non-breaking spaces → `file`, `MFA`, normal spaces |
| 2 | `truncate` | longer than `APP_QUERY_MAX_LENGTH` (500) → cut |
| 3 | `invisible-chars` | zero-width chars, tabs, new lines → space |
| 4 | `quotes-and-dashes` | `“ ” ’ –` → `" " ' -` |
| 5 | `collapse-whitespace` | `  How   do I ` → `How do I` |
| 6 | `repeated-punctuation` | `MFA???` → `MFA?` |
| 7 | `space-before-punctuation` | `2FA , really ?` → `2FA, really?` |
| 8 | `polite-prefix` | `Hi, please can you tell me what MFA is` → `what MFA is` (English + Romanian, repeated) |
| 9 | `trailing-punctuation` | `what MFA is?!` → `what MFA is` |

* **Idempotent:** `normalize(normalize(q)) == normalize(q)` (tested on many samples). A question made only of a
  polite word (`please`) stays as it is instead of becoming empty. **Case is kept**, so acronyms stay acronyms.
* **ReDoS safe:** the input is cut first, the regexes have no nested quantifiers, repeats are possessive (`++`),
  and the two risky steps (prefix loop, trailing punctuation) are plain loops with a fixed limit. The test
  `evilInputsFinishFast` runs 8 inputs of 100-200k characters with no length limit, each under 500 ms.
* **Logged:** `Query normalized: original='...' normalized='...' rules=[...]`. The search answer also returns
  `originalQuery`, `query` (the normalized one) and `normalization` (the rules that changed something).
  A question with no letters or digits left → 400.
* Tests: `QueryNormalizerTest` (22 table cases, 9 idempotency cases, 8 ReDoS cases, truncation, the rules list).

## Story 4 – Post-retrieval pipeline (`/retrieval-post/api/...`)

| Method | Path | Task |
|---|---|---|
| GET | `/search?q=...&k=5[&rerank=false][&stitch=false][&filter=...]` | 1: top-20 reranked to top-k; 2: `context` with the stitched passages |
| GET | `/eval` | 1: the golden set with and without reranking (MRR, recall@k, latency) |
| GET | `/reranker` | 1: the model and the revision the reranker container serves |

### Task 1 – Cross-encoder reranker
* **Flow:** `retrieval-post` asks `retrieval-pre` (by service name, through Eureka) for the **top 20** chunks, sends
  the question + the 20 texts to the cross-encoder, sorts by its score and keeps the **top 5**. Each result shows
  `rank`, `originalRank` (its place in the vector order), `vectorScore` and `rerankScore`.
* **Model, pinned:** `cross-encoder/ms-marco-MiniLM-L6-v2` at revision
  `233902d25c440f23af6f7d6e94d2946bac0bee0a`, served by the `reranker` container
  (Hugging Face Text Embeddings Inference, CPU, `POST /rerank`). The service reads `/info` and logs/returns
  `model@revision`, and warns if the container serves a different revision than the pinned one.
* **Fallback:** if the reranker is off, answers an error, answers something wrong, or is slower than
  `RERANKER_TIMEOUT`, the original vector order is kept (`reranked:false` + `fallbackReason`). The search never fails
  because of the reranker.
* **Latency** of the rerank step is measured and returned (`latencyMs.retrieval / rerank / total`) and logged.
* **Evaluation:** `retrieval-post/src/main/resources/eval/golden-set.json` has 20 questions about the handbook PDFs,
  each with the document and a phrase of the chunk that answers it. `GET /eval` takes the same 20 candidates per
  question and scores the first 5 in the vector order and in the reranked order.
  The evaluation searches only the Story 1 PDFs (`filter: source_type:eq:file, doc_id:ne:demo`; `demo` is the copy
  made by the Story 1 update demo and would be a duplicate). Result (Ollama `nomic-embed-text`, empty database +
  `scripts/demo.sh`, see `docs/evidence/rerank-eval.json`):

  | | MRR@5 | recall@5 |
  |---|---|---|
  | without rerank | 0.775 | 0.95 |
  | **with rerank** | **0.925** | 0.95 |

  The reranker brings the right chunk to position 1 more often (MRR +0.15); recall@5 is the same because the
  right chunk was already in the top 5 for 19 of 20 questions. Extra latency: ~280 ms per question
  (20 candidates, CPU).
* Tests: `CrossEncoderRerankerTest` (order from the scores, server error, timeout, reranker down, wrong answer,
  disabled), `RerankEvaluatorTest` (MRR/recall math, golden set is valid), `PostRetrievalApiTest`
  (top 20 -> top 5 through HTTP, fallback keeps the order).

### Task 2 – Neighbor stitching
A chunk alone often misses the sentence just before or after it. After reranking, `NeighborStitcher` builds the
`context` of the answer from the top-k hits:

* For every hit it reads chunk `chunk_index - 1` and `+ 1` from `vector_store`, **only with the same `doc_id` and
  the same `version`** (SQL `where doc_id = ? and version = ? and chunk_index between ? and ?`), so text from another
  document or another version is never mixed in.
* Selected chunks that are consecutive become **one passage** (two adjacent hits → one passage, not two).
* **Overlap dedupe:** the chunker starts each chunk with the last sentences of the previous one. When two chunks are
  glued, the longest end of the first that is also the start of the second (≥ 20 characters) is written only once.
  Live check on the newsletter PDF: a sentence that the raw chunks contain 3 times appears 2 times in the passage,
  exactly as in the document (article + summary), see `docs/evidence/stitch-run.json`.
* **Token budget** (`APP_STITCH_TOKEN_BUDGET`, jtokkit `cl100k_base`): first every hit in rank order, then the
  neighbors, each only if it still fits (+1 token per chunk for the line break). The answer shows `tokens`,
  `tokenBudget` and `budgetReached`; the passages keep the reranked order (`rank`, `hitChunks`, `firstChunk`, `lastChunk`).
* **Edge cases:** first chunk (nothing before, chunk -1 is never asked), last chunk (nothing after), a document
  with one chunk (stays as it is), a hit without `chunk_index` (stays alone).
* Tests: `NeighborStitcherTest` (middle/first/last/single chunk, adjacent hits merged with the overlap once,
  no other document, no other version, budget never passed and hits before neighbors, rank order, merge only on a
  real overlap), `JdbcNeighborSourceTest` (the SQL on a real Postgres), `PostRetrievalApiTest` (context in the answer).

## Tests

`mvn verify` needs Docker for Testcontainers. The integration tests use a real Postgres + pgvector
(`pgvector/pgvector:pg17`), a fake embedding model that can fail on purpose, a local fake web server (Story 2) and
a fake reranker container (Story 4). Nothing in the tests needs internet or an API key. Every task has a success
path and a failure path.

| Module | Tests |
|---|---|
| `common` | `StructureAwareChunkerTest`, `TextCleanerTest`, `DocumentIdsTest` |
| `ingest-static` | `IngestionIntegrationTest`, `PdfParserTest`, `ApiErrorHandlerTest` |
| `ingest-dynamic` | `DynamicIngestionIntegrationTest`, `HtmlExtractorTest`, `MarkdownExtractorTest` |
| `retrieval-pre` | `FilterParserTest`, `QueryNormalizerTest`, `RetrievalPreIntegrationTest` |
| `retrieval-post` | `CrossEncoderRerankerTest`, `RerankEvaluatorTest`, `NeighborStitcherTest`, `JdbcNeighborSourceTest`, `PostRetrievalApiTest` |

## Logging

Key events are logged at INFO (config at startup, INGESTED / UPDATED / SKIPPED, the original and the normalized
question, the filter, the reranker model and latency, the stitching budget); failures at ERROR or WARN with the
reason (a failed URL, an invalid filter, a reranker fallback).

## Known limitations

* Scanned PDFs (images only) have no text. They are reported as FAILED; OCR is not part of this story.
* Writes run one at a time in a single instance (`ReentrantLock`). To run several instances, use a Postgres advisory lock instead.
* Web pages are read as served; pages that build their text with JavaScript are not rendered.
* The reranker runs on CPU (~280 ms for 20 candidates). With a GPU image of the same container it is much faster.
* The golden set is small (20 questions); it shows the trend, not a precise number.
