-- Last fetched checksum and version of every internet source (Story 2).
create table if not exists web_documents (
    doc_id      text primary key,
    source_url  text not null,
    source_type text not null,       -- web | pdf | repo
    title       text,
    checksum    char(64) not null,   -- of the extracted text, so a new ad or timestamp in the HTML is not a new version
    version     int not null,
    chunk_count int not null,
    fetched_at  timestamptz not null
);
