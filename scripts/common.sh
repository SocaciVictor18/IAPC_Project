# Shared by the scripts: base URL of the gateway and a JSON pretty printer.
API="${API:-http://localhost:8080/ingest-static/api}"
pretty() { python -m json.tool 2>/dev/null || cat; }
