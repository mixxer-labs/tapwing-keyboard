#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-or-later
# Verify that canonical screenshots under docs/screenshots/ stay byte-identical
# to website and Fastlane Play Store copies without using symlinks (A22).
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

PAIRS=(
  "docs/screenshots/tippen.jpg:site/public/assets/screenshots/tippen.jpg"
  "docs/screenshots/diktat.jpg:site/public/assets/screenshots/diktat.jpg"
  "docs/screenshots/schreibhilfe.jpg:site/public/assets/screenshots/schreibhilfe.jpg"
  "docs/screenshots/werkzeuge.jpg:site/public/assets/screenshots/werkzeuge.jpg"
  "docs/screenshots/zwischenablage.jpg:site/public/assets/screenshots/zwischenablage.jpg"
  "docs/screenshots/themen.jpg:site/public/assets/screenshots/themen.jpg"
  "docs/screenshots/tippen.jpg:fastlane/metadata/android/de-DE/images/phoneScreenshots/1_tippen.jpg"
  "docs/screenshots/diktat.jpg:fastlane/metadata/android/de-DE/images/phoneScreenshots/2_diktat.jpg"
  "docs/screenshots/schreibhilfe.jpg:fastlane/metadata/android/de-DE/images/phoneScreenshots/3_schreibhilfe.jpg"
  "docs/screenshots/werkzeuge.jpg:fastlane/metadata/android/de-DE/images/phoneScreenshots/4_werkzeuge.jpg"
  "docs/screenshots/zwischenablage.jpg:fastlane/metadata/android/de-DE/images/phoneScreenshots/5_zwischenablage.jpg"
  "docs/screenshots/themen.jpg:fastlane/metadata/android/de-DE/images/phoneScreenshots/6_themen.jpg"
  "docs/screenshots/tippen.jpg:fastlane/metadata/android/en-US/images/phoneScreenshots/1_tippen.jpg"
  "docs/screenshots/diktat.jpg:fastlane/metadata/android/en-US/images/phoneScreenshots/2_diktat.jpg"
  "docs/screenshots/schreibhilfe.jpg:fastlane/metadata/android/en-US/images/phoneScreenshots/3_schreibhilfe.jpg"
  "docs/screenshots/werkzeuge.jpg:fastlane/metadata/android/en-US/images/phoneScreenshots/4_werkzeuge.jpg"
  "docs/screenshots/zwischenablage.jpg:fastlane/metadata/android/en-US/images/phoneScreenshots/5_zwischenablage.jpg"
  "docs/screenshots/themen.jpg:fastlane/metadata/android/en-US/images/phoneScreenshots/6_themen.jpg"
)

FAILED=0
for entry in "${PAIRS[@]}"; do
  src="${entry%%:*}"
  dst="${entry#*:}"
  if [ ! -f "$src" ]; then
    echo "ERROR: Missing canonical screenshot: $src" >&2
    FAILED=1
    continue
  fi
  if [ ! -f "$dst" ]; then
    echo "ERROR: Missing mirrored screenshot: $dst" >&2
    FAILED=1
    continue
  fi
  if [ -L "$dst" ]; then
    echo "ERROR: Mirrored screenshot must be a regular file, not a symlink: $dst" >&2
    FAILED=1
    continue
  fi
  src_hash="$(sha256sum "$src" | awk '{print $1}')"
  dst_hash="$(sha256sum "$dst" | awk '{print $1}')"
  if [ "$src_hash" != "$dst_hash" ]; then
    echo "ERROR: Screenshot drift: $src ($src_hash) != $dst ($dst_hash)" >&2
    FAILED=1
  fi
done

if [ "$FAILED" -ne 0 ]; then
  exit 1
fi

echo "OK: All ${#PAIRS[@]} screenshot mirrors match docs/screenshots/ (SHA-256 identical, no symlinks)."
