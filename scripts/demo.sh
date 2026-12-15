#!/usr/bin/env bash
# All 8 tasks against the running stack (docker compose up -d), through the gateway.
# Usage: scripts/demo.sh [story]   e.g. scripts/demo.sh 3   (no argument = every story)
source "$(dirname "$0")/common.sh"
only="${1:-all}"
run() { [ "$only" = all ] || [ "$only" = "$1" ]; }
# short view of a search answer: rank, doc, chunk, scores, start of the text
hits() { python -c '
import json, sys
sys.stdout.reconfigure(encoding="utf-8")
r = json.loads(sys.stdin.buffer.read().decode("utf-8"))
if "status" in r and r.get("status", 200) >= 400:
    print(json.dumps(r, indent=2, ensure_ascii=False)); sys.exit()
for k in ("originalQuery", "query", "normalization", "filter", "reranked", "fallbackReason", "rerankerModel", "latencyMs"):
    if k in r: print("%-14s %s" % (k, r[k]))
for i, h in enumerate(r.get("hits") or r.get("results") or [], 1):
    print("  %d. %s v%s chunk %s  vector=%.3f%s  | %s" % (h.get("rank", i), h["docId"], h.get("version"), h.get("chunkIndex"),
          h.get("score") or h.get("vectorScore") or 0, "  rerank=%.3f (was #%s)" % (h["rerankScore"], h["originalRank"]) if h.get("rerankScore") is not None else "",
          " ".join(h["text"].split())[:80]))
c = r.get("context")
if c:
    print("context: %s/%s tokens, budget reached: %s" % (c["tokens"], c["tokenBudget"], c["budgetReached"]))
    for p in c["passages"]:
        print("  passage #%s %s v%s chunks %s..%s (hits %s), %s tokens" % (p["rank"], p["docId"], p["version"], p["firstChunk"], p["lastChunk"], p["hitChunks"], p["tokens"]))
'; }

if run 1; then
step "S1 T1: ingest all PDFs from ./resources"
curl -s -X POST "$API/ingest" | pretty
step "S1 T1: run again -> everything SKIPPED, no duplicates"
curl -s -X POST "$API/ingest" | python -c 'import json,sys; print([d["action"] for d in json.load(sys.stdin)])'
step "S1 T1: chunks of the two-column PDF (metadata: doc_id, version, source, page, chunk_index, checksum)"
curl -s "$API/documents/security-newsletter-two-columns/chunks" | pretty
step "S1 T2: same file again -> SKIPPED (checksum unchanged)"
curl -s -X POST "$API/ingest/access_control_matrix.pdf" | pretty
step "S1 T2: a changed file -> UPDATED v2, the old chunks are replaced"
cp resources/scope_roles.pdf resources/demo.pdf
curl -s -X POST "$API/ingest/demo.pdf" | pretty
cp resources/policy_incidentmanagement.pdf resources/demo.pdf
curl -s -X POST "$API/ingest/demo.pdf" | pretty
curl -s "$API/documents/demo" | pretty
rm resources/demo.pdf
fi

if run 2; then
step "S2 T1: a web page, a remote PDF, a GitHub repo and a broken URL in one batch"
curl -s -X POST "$DYN/ingest" -H "Content-Type: application/json" -d '{"urls": [
  "https://www.postgresql.org/docs/current/mvcc-intro.html",
  "https://arxiv.org/pdf/2005.11401",
  "https://github.com/pgvector/pgvector",
  "https://example.invalid/nothing"]}' | pretty
step "S2 T1: source_url and fetched_at in the chunk metadata, no menus or cookie banners"
curl -s "$DYN/documents/web-postgresql-org-docs-current-mvcc-intro-html/chunks" | pretty
step "S2 T2: version 1 of the demo page"
cp demo-site/versions/remote-work-v1.html demo-site/remote-work.html
curl -s -X POST "$DYN/ingest" -H "Content-Type: application/json" -d '{"urls": ["http://demo-site/remote-work.html"]}' | pretty
step "S2 T2: the page changes -> version 2, version 1 is kept with is_latest=false"
cp demo-site/versions/remote-work-v2.html demo-site/remote-work.html
curl -s -X POST "$DYN/ingest" -H "Content-Type: application/json" -d '{"urls": ["http://demo-site/remote-work.html"]}' | pretty
curl -s "$DYN/documents/web-demo-site-remote-work-html/versions" | pretty
step "S2 T2: default search -> only the latest version"
curl -s -G "$DYN/search" --data-urlencode "q=how many days can I work from home" -d k=2 -d docId=web-demo-site-remote-work-html | pretty
step "S2 T2: version=1 -> the old content"
curl -s -G "$DYN/search" --data-urlencode "q=how many days can I work from home" -d k=2 -d version=1 -d docId=web-demo-site-remote-work-html | pretty
cp demo-site/versions/remote-work-v1.html demo-site/remote-work.html
fi

if run 3; then
step "S3 T1: no filter -> standard search (latest versions only)"
curl -s -G "$PRE/search" --data-urlencode "q=what to do with a lost laptop" -d k=3 | hits
step "S3 T1: OR inside a filter, AND between filters: (web OR pdf) AND page >= 1"
curl -s -G "$PRE/search" --data-urlencode "q=retrieval augmented generation" -d k=3 \
  --data-urlencode "filter=source_type:eq:web|source_type:eq:pdf" --data-urlencode "filter=page:gte:1" | hits
step "S3 T1: only the static PDFs, pages 1-2"
curl -s -G "$PRE/search" --data-urlencode "q=password rules" -d k=3 \
  --data-urlencode "filter=source_type:eq:file" --data-urlencode "filter=page:in:1,2" | hits
step "S3 T1: an old version on purpose"
curl -s -G "$PRE/search" --data-urlencode "q=remote work days" -d k=2 \
  --data-urlencode "filter=doc_id:eq:web-demo-site-remote-work-html" --data-urlencode "filter=version:eq:1" | hits
step "S3 T1: unknown field -> 400 with the valid fields"
curl -s -G "$PRE/search" --data-urlencode "q=x" --data-urlencode "filter=colour:eq:red" | pretty
step "S3 T1: injection attempt -> 400"
curl -s -G "$PRE/search" --data-urlencode "q=x" --data-urlencode 'filter=doc_id:eq:x" || $.page > 0 || "' | pretty
step "S3 T2: normalization only"
curl -s -G "$PRE/normalize" --data-urlencode "q=  Hi, please can you tell me   what MFA is???  " | pretty
curl -s -G "$PRE/normalize" --data-urlencode "q=Te rog, spune-mi ce este MFA?" | pretty
step "S3 T2: a messy question is normalized before the search (original + normalized are returned and logged)"
curl -s -G "$PRE/search" --data-urlencode "q=Hello!!   Could you tell me the minimum password length??" -d k=2 | hits
fi

if run 4; then
step "S4 T1: the reranker model and its pinned revision"
curl -s "$POST/reranker" | pretty
step "S4 T1: top 20 -> cross-encoder -> top 5 (rank before/after, latency)"
curl -s -G "$POST/search" --data-urlencode "q=How long are the passwords created by the password manager?" -d stitch=false | hits
step "S4 T1: same question without rerank"
curl -s -G "$POST/search" --data-urlencode "q=How long are the passwords created by the password manager?" -d rerank=false -d stitch=false | hits
step "S4 T1: golden set (20 questions): MRR and recall@5 with and without rerank"
curl -s "$POST/eval" | python -c 'import json,sys; r=json.load(sys.stdin); r.pop("perQuestion"); print(json.dumps(r, indent=2))'
step "S4 T2: neighbor stitching: hits + chunk_index -1/+1 of the same document, overlap once, token budget"
curl -s -G "$POST/search" --data-urlencode "q=What must I do if my laptop is lost?" -d k=3 | hits
fi
