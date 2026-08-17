#!/usr/bin/env bash

set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
WORKFLOW="${ROOT_DIR}/.github/workflows/release.yml"

fail() {
  echo "FAIL: $*" >&2
  exit 1
}

validation_line="$(grep -n -- "- name: Validate release inputs" "${WORKFLOW}" | cut -d: -f1)"
keystore_line="$(grep -n -- "- name: Setup keystore" "${WORKFLOW}" | cut -d: -f1)"
[[ "${validation_line}" -lt "${keystore_line}" ]] ||
  fail "release inputs must be validated before the keystore is decoded"

validation_block="$(
  awk '
    /- name: Validate release inputs/ { capture = 1; next }
    capture && /^      - name:/ { exit }
    capture { print }
  ' "${WORKFLOW}"
)"

for name in \
  KEYSTORE_B64 \
  KEYSTORE_PASSWORD \
  KEYSTORE_ENTRY_ALIAS \
  KEYSTORE_ENTRY_PASSWORD \
  GPG_PRIVATE_KEY_B64 \
  GPG_PASSPHRASE \
  GPG_FINGERPRINT; do
  grep -Fq "${name}: \${{ secrets.${name} }}" <<<"${validation_block}" ||
    fail "release workflow does not expose ${name} to the preflight"
done
grep -Fq 'if [[ -z "${!name}" ]]' <<<"${validation_block}" ||
  fail "release workflow does not fail fast on empty inputs"

grep -Fq 'KEYSTORE_B64}" | base64 --decode >/dev/null' <<<"${validation_block}" ||
  fail "keystore base64 is not validated before setup"
grep -Fq 'GPG_PRIVATE_KEY_B64}" | base64 --decode >/dev/null' <<<"${validation_block}" ||
  fail "GPG base64 is not validated before setup"
grep -Fq 'GPG_FINGERPRINT}" =~ ^[A-Fa-f0-9]{40}$' <<<"${validation_block}" ||
  fail "GPG fingerprint format is not validated before setup"

setup_block="$(
  awk '
    /- name: Setup keystore/ { capture = 1; next }
    capture && /^      - name:/ { exit }
    capture { print }
  ' "${WORKFLOW}"
)"
grep -Fq 'KEYSTORE_B64: ${{ secrets.KEYSTORE_B64 }}' <<<"${setup_block}" ||
  fail "keystore payload is not passed through the step environment"
grep -Fq 'test -s app/keystore.jks' <<<"${setup_block}" ||
  fail "decoded keystore is not checked for non-empty output"

echo "Release workflow preflight tests passed"