#!/usr/bin/env bash
# Signs an APK with Paritea's key and refuses every other key. Used by .github/workflows/build.yml.
#   KEYSTORE           the key file, base64-encoded
#   KEYSTORE_PASSWORD  its password
# Usage: scripts/sign.sh unsigned.apk signed.apk
set -euo pipefail

# The certificate behind version 0.1.0. Phones only accept updates signed with the same one.
EXPECTED=1da5dde1eef70289eeefa51645ee3dce0d36f789d2af771ef4075f95dd708f95

in=$1 out=$2
tools=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -1)
key=$(mktemp)
trap 'rm -f "$key"' EXIT
printf '%s' "$KEYSTORE" | base64 --decode --ignore-garbage > "$key"
# A line break is easily copied along with the password.
KEYSTORE_PASSWORD=$(printf '%s' "$KEYSTORE_PASSWORD" | tr -d '\r\n')
export KEYSTORE_PASSWORD

"$tools/apksigner" sign --ks "$key" --ks-key-alias app --ks-pass env:KEYSTORE_PASSWORD --out "$out" "$in"
actual=$("$tools/apksigner" verify --print-certs "$out" | sed -n 's/^.*certificate SHA-256 digest: //p')
if [ "$actual" != "$EXPECTED" ]; then
  rm -f "$out"
  echo "::error::This is not the key that signed version 0.1.0, so nothing is published. Found: ${actual:-none}"
  exit 1
fi
echo "Signed with the right key."
