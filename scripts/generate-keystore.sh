#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
KEYSTORE_PATH="${KEYSTORE_PATH:-$ROOT_DIR/app/keystore.jks}"
KEYSTORE_DNAME="${KEYSTORE_DNAME:-CN=Copy Note, OU=Development, O=Copy Note, L=Unknown, ST=Unknown, C=US}"

fail() {
    echo "ERROR: $*" >&2
    exit 1
}

require_env() {
    local name="$1"
    [[ -n "${!name:-}" ]] || fail "$name is not set"
}

command -v keytool >/dev/null 2>&1 ||
    fail "keytool not found; install a JDK and put it on PATH first"

require_env KEYSTORE_PASSWORD
require_env KEYSTORE_ENTRY_ALIAS
require_env KEYSTORE_ENTRY_PASSWORD

mkdir -p "$(dirname "$KEYSTORE_PATH")"
umask 077
rm -f "$KEYSTORE_PATH"

keytool -genkeypair \
    -keystore "$KEYSTORE_PATH" \
    -storetype JKS \
    -alias "$KEYSTORE_ENTRY_ALIAS" \
    -keyalg RSA \
    -keysize 2048 \
    -validity 10000 \
    -storepass "$KEYSTORE_PASSWORD" \
    -keypass "$KEYSTORE_ENTRY_PASSWORD" \
    -dname "$KEYSTORE_DNAME" \
    -noprompt >/dev/null

[[ -s "$KEYSTORE_PATH" ]] || fail "keytool did not create $KEYSTORE_PATH"
echo "Generated release keystore: $KEYSTORE_PATH"