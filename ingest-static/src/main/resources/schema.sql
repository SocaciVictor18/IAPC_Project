-- Manifest: one row per document = what is in the vector store right now (Task 4).
create table if not exists ingestion_manifest (
    doc_id          text primary key,
    source          text not null,
    checksum        char(64) not null,
    version         int not null,
    embedding_model text not null,
    chunk_count     int not null,
    ingested_at     timestamptz not null
);

-- Log: every ingest / update / skip / delete / re-index / failure, kept forever (Task 4).
create table if not exists ingestion_log (
    id              bigserial primary key,
    doc_id          text,
    source          text,
    action          text not null,
    version         int,
    checksum        char(64),
    embedding_model text,
    chunk_count     int,
    message         text,
    created_at      timestamptz not null default now()
);
