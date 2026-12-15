#!/usr/bin/env bash
# Story 1, Task 1 and Task 2 against the running stack (docker compose up -d).
source "$(dirname "$0")/common.sh"
step() { echo; echo "### $*"; }

step "Task 1: ingest all PDFs from ./resources"
curl -s -X POST "$API/ingest" | pretty
step "Task 1: run again -> everything SKIPPED, no duplicates"
curl -s -X POST "$API/ingest" | pretty
step "Task 1: chunks of the two-column PDF (metadata: doc_id, version, source, page, chunk_index, checksum)"
curl -s "$API/documents/security-newsletter-two-columns/chunks" | pretty

step "Task 2: same file again -> SKIPPED (checksum unchanged)"
curl -s -X POST "$API/ingest/access_control_matrix.pdf" | pretty
step "Task 2: a changed file -> UPDATED v2, the old chunks are replaced"
cp resources/scope_roles.pdf resources/demo.pdf
curl -s -X POST "$API/ingest/demo.pdf" | pretty
cp resources/policy_incidentmanagement.pdf resources/demo.pdf
curl -s -X POST "$API/ingest/demo.pdf" | pretty
curl -s "$API/documents/demo" | pretty
rm resources/demo.pdf
