#!/usr/bin/env bash
# Task 4: compares the manifest with the vector store. Exit code 0 = zero drift, 1 = drift found.
source "$(dirname "$0")/common.sh"
report=$(curl -s "$API/maintenance/reconcile")
echo "$report" | pretty
echo "$report" | grep -q '"drift":0' && { echo "Zero drift."; exit 0; }
echo "Drift found!"; exit 1
