#!/usr/bin/env bash
# Walks through the 4 tasks of Story 1 against the running stack (docker compose up -d).
source "$(dirname "$0")/common.sh"
step() { echo; echo "### $*"; }

step "Task 1: ingest all PDFs from ./resources"
curl -s -X POST "$API/ingest" | pretty
step "Task 1: run again -> everything SKIPPED, no duplicates"
curl -s -X POST "$API/ingest" | pretty
step "Task 1: chunks of the two-column PDF (metadata: doc_id, version, source, page, chunk_index, checksum)"
curl -s "$API/documents/security-newsletter-two-columns/chunks" | pretty

step "Task 2: re-ingest one file (unchanged -> SKIPPED). Change the PDF and run again to get UPDATED v2"
curl -s -X POST "$API/ingest/access_control_matrix.pdf" | pretty

step "Task 3: search (newsletter is on top), delete it, search again (gone), orphan check, delete again (clear 404)"
curl -s "$API/search?q=laptop%20lost%20at%20the%20airport&k=3" | pretty
curl -s -X DELETE "$API/documents/security-newsletter-two-columns" | pretty
curl -s "$API/search?q=laptop%20lost%20at%20the%20airport&k=3" | pretty
curl -s "$API/maintenance/orphans" | pretty
curl -s -X DELETE "$API/documents/security-newsletter-two-columns" | pretty

step "Task 4: manifest, log, reconcile"
curl -s "$API/documents" | pretty
curl -s "$API/manifest/log?limit=5" | pretty
"$(dirname "$0")/reconcile.sh"

step "Put the deleted document back"
curl -s -X POST "$API/ingest/security_newsletter_two_columns.pdf" | pretty
