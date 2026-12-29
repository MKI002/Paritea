#!/usr/bin/env bash
# The text of a release: its section in CHANGELOG.md and how to install it.
# Usage: scripts/notes.sh 0.2.0 Paritea-0.2.0.apk
set -euo pipefail

changes=$(awk -v v="## $1" '$0 == v { on = 1; next } /^## / { on = 0 } on' CHANGELOG.md)
if [ -z "${changes//[[:space:]]/}" ]; then
  echo "::error::CHANGELOG.md has no section \"## $1\"." >&2
  exit 1
fi
cat <<EOF
$changes

**Install:** open \`$(basename "$2")\` below on your phone (Android 8 or newer) and allow your browser to
install apps. **Update:** install it over the old version, your servers stay.

SHA-256 of the APK: \`$(sha256sum "$2" | cut -d' ' -f1)\`

Unofficial. Unraid® is a trademark of Lime Technology, Inc. Not affiliated.
EOF
