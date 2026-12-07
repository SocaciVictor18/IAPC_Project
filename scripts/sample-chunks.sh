#!/usr/bin/env bash
# Task 1: prints N random chunks (default 20) to check by eye that the text is not garbled.
source "$(dirname "$0")/common.sh"
curl -s "$API/chunks/random?n=${1:-20}" | python -c '
import json, sys
sys.stdout.reconfigure(encoding="utf-8")
for i, c in enumerate(json.loads(sys.stdin.buffer.read().decode("utf-8")), 1):
    print("=== %d. %s v%s page %s chunk %s [%s]" % (i, c["doc_id"], c["version"], c["page"], c["chunk_index"], c["section"]))
    print(c["content"])
    print()
'
