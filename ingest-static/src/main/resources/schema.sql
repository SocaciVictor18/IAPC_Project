-- Task 2: last checksum and version of every ingested file, to detect changes.
-- (the manifest with the full history is Story 1 Task 4)
create table if not exists ingested_documents (
    doc_id      text primary key,
    source      text not null,
    checksum    char(64) not null,
    version     int not null,
    chunk_count int not null,
    updated_at  timestamptz not null
);
