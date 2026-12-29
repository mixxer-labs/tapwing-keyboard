#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
set -euo pipefail

cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.."

HOST="tapwing.pages.dev"
ENDPOINT="https://api.indexnow.org/indexnow"
PUBLIC_DIR="site/public"
SITEMAP_PATH="${PUBLIC_DIR}/sitemap.xml"
DRY_RUN=false

for arg in "$@"; do
  case "$arg" in
    --dry-run)
      DRY_RUN=true
      ;;
    *)
      echo "Unknown option: $arg" >&2
      echo "Usage: $0 [--dry-run]" >&2
      exit 2
      ;;
  esac
done

KEY_FILE="$(find "$PUBLIC_DIR" -maxdepth 1 -type f -name 'tapwing-indexnow-*.txt' | head -n 1)"
if [[ -z "$KEY_FILE" ]]; then
  echo "ERROR: No IndexNow key file found under ${PUBLIC_DIR}/tapwing-indexnow-*.txt" >&2
  exit 1
fi

KEY="$(tr -d '[:space:]' < "$KEY_FILE")"
KEY_FILENAME="$(basename "$KEY_FILE")"
KEY_LOCATION="https://${HOST}/${KEY_FILENAME}"

if [[ ! -f "$SITEMAP_PATH" ]]; then
  echo "ERROR: Missing sitemap at ${SITEMAP_PATH}" >&2
  exit 1
fi

PAYLOAD="$(python3 - "$HOST" "$KEY" "$KEY_LOCATION" "$SITEMAP_PATH" <<'PY'
import json
import sys
import xml.etree.ElementTree as ET

host, key, key_location, sitemap_path = sys.argv[1:5]
tree = ET.parse(sitemap_path)
root = tree.getroot()
ns = {"sm": "http://www.sitemaps.org/schemas/sitemap/0.9"}
urls = [loc.text.strip() for loc in root.findall(".//sm:loc", ns) if loc.text and loc.text.strip()]
if not urls:
    raise SystemExit("ERROR: No <loc> entries found in sitemap.xml")

print(json.dumps({
    "host": host,
    "key": key,
    "keyLocation": key_location,
    "urlList": urls,
}, ensure_ascii=False))
PY
)"

if [[ "$DRY_RUN" == true ]]; then
  echo "DRY RUN — would POST to ${ENDPOINT}:"
  echo "$PAYLOAD"
  exit 0
fi

RESPONSE_BODY="$(mktemp)"
trap 'rm -f "$RESPONSE_BODY"' EXIT

HTTP_CODE="$(curl -sS -o "$RESPONSE_BODY" -w '%{http_code}' \
  -X POST "$ENDPOINT" \
  -H 'Content-Type: application/json; charset=utf-8' \
  --data "$PAYLOAD")"

echo "IndexNow HTTP status: ${HTTP_CODE}"
if [[ -s "$RESPONSE_BODY" ]]; then
  cat "$RESPONSE_BODY"
  echo
fi

if [[ "$HTTP_CODE" != "200" && "$HTTP_CODE" != "202" ]]; then
  echo "ERROR: IndexNow submission failed with HTTP ${HTTP_CODE}" >&2
  exit 1
fi
