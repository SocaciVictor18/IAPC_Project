# Shared by the scripts: the gateway, one base URL per service and a JSON pretty printer.
GW="${GW:-http://localhost:8080}"
API="${API:-$GW/ingest-static/api}"     # Story 1
DYN="$GW/ingest-dynamic/api"            # Story 2
PRE="$GW/retrieval-pre/api"             # Story 3
POST="$GW/retrieval-post/api"           # Story 4
pretty() { python -m json.tool --no-ensure-ascii 2>/dev/null || cat; }
step() { echo; echo "### $*"; }
