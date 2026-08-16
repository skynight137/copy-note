#!/usr/bin/env bash

set -euo pipefail

VERSION="${1:?Usage: $0 <version>}"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=github-repository.sh
source "${SCRIPT_DIR}/github-repository.sh"

ROOT_PROJECT_NAME="$(sed -n 's/^rootProject\.name = "\(.*\)"/\1/p' settings.gradle.kts | head -1)"

if [ -z "${ROOT_PROJECT_NAME}" ]; then
  echo "ERROR: Could not determine root project name from settings.gradle.kts" >&2
  exit 1
fi

APK_NAME="${ROOT_PROJECT_NAME}-${VERSION}.apk"
RELEASE_DIR="app/build/outputs/apk/release"
APK_DESTINATION="${RELEASE_DIR}/${APK_NAME}"
REMOTE_URL="$(git config --get remote.origin.url 2>/dev/null || true)"
REPOSITORY="$(github_repository_for_release "${GITHUB_REPOSITORY:-}" "${REMOTE_URL}")"
CONFIGURED_REPOSITORY="$(github_repository_from_gradle_properties 2>/dev/null || true)"

if [[ -z "${CONFIGURED_REPOSITORY}" ]]; then
  echo "ERROR: gradle.properties must define a valid release.repository (OWNER/REPOSITORY)" >&2
  exit 1
fi

if [[ "${REPOSITORY}" != "${CONFIGURED_REPOSITORY}" ]]; then
  echo "ERROR: release.repository (${CONFIGURED_REPOSITORY}) does not match the release repository (${REPOSITORY})" >&2
  echo "Update the canonical release.repository setting before preparing a release." >&2
  exit 1
fi

echo "Preparing ${APK_NAME}..."

sed -i "s/^version\s*=.*/version = ${VERSION}/" app/gradle.properties
echo "Updated app/gradle.properties to version ${VERSION}"

./gradlew --stop || true
./gradlew assembleRelease --stacktrace

APK_SOURCE="$(find "${RELEASE_DIR}" -maxdepth 1 -type f -name '*-release.apk' ! -name "${APK_NAME}" | head -1)"
if [ -z "${APK_SOURCE}" ]; then
  echo "ERROR: No release APK found in ${RELEASE_DIR}" >&2
  ls -la "${RELEASE_DIR}" || true
  exit 1
fi

mv "${APK_SOURCE}" "${APK_DESTINATION}"
echo "Renamed APK to ${APK_DESTINATION}"

APK_SHA256="$(sha256sum "${APK_DESTINATION}" | awk '{print $1}')"
if [[ ! "${APK_SHA256}" =~ ^[0-9a-f]{64}$ ]]; then
  echo "ERROR: Could not calculate a valid SHA-256 digest for ${APK_NAME}" >&2
  exit 1
fi
echo "Calculated SHA-256 for ${APK_NAME}: ${APK_SHA256}"
APK_SIZE_BYTES="$(wc -c < "${APK_DESTINATION}" | tr -d '[:space:]')"
if [[ ! "${APK_SIZE_BYTES}" =~ ^[0-9]+$ ]]; then
  echo "ERROR: Could not calculate the size for ${APK_NAME}" >&2
  exit 1
fi
echo "Calculated size for ${APK_NAME}: ${APK_SIZE_BYTES} bytes"

node - "${VERSION}" "${REPOSITORY}" "${APK_NAME}" "${APK_SHA256}" "${APK_SIZE_BYTES}" <<'NODE'
const fs = require("fs");

const [version, repository, apkName, sha256, sizeBytes] = process.argv.slice(2);
const manifestPath = "app-release.json";
const manifest = JSON.parse(fs.readFileSync(manifestPath, "utf8"));
const releaseBase = `https://github.com/${repository}/releases/download/v${version}`;

manifest.created_at = new Date().toISOString();
manifest.version = version;
manifest.download_url = `${releaseBase}/${apkName}`;
manifest.signature_download_url = `${releaseBase}/${apkName}.asc`;
manifest.sha256 = sha256;
manifest.size_bytes = Number(sizeBytes);

fs.writeFileSync(manifestPath, `${JSON.stringify(manifest, null, 2)}\n`);
NODE
echo "Updated ${RELEASE_JSON:-app-release.json} for ${REPOSITORY} v${VERSION}"

if ! command -v gpg >/dev/null 2>&1; then
  echo "ERROR: GPG is required to sign ${APK_NAME}; install GPG and configure a signing key." >&2
  exit 1
fi

if [[ -n "${GPG_PRIVATE_KEY_B64:-}" ]]; then
  GPG_HOME="$(mktemp -d)"
  chmod 700 "${GPG_HOME}"
  trap 'rm -rf "${GPG_HOME}"' EXIT
  export GNUPGHOME="${GPG_HOME}"
  printf '%s' "${GPG_PRIVATE_KEY_B64}" \
    | base64 --decode \
    | gpg --batch --import >/dev/null
fi

GPG_SIGN_ARGS=(
  --armor
  --detach-sign
  --yes
  --output "${APK_DESTINATION}.asc"
)

if [[ -n "${GPG_FINGERPRINT:-}" ]]; then
  GPG_SIGN_ARGS+=(--local-user "${GPG_FINGERPRINT}")
fi

if [[ -n "${GPG_PASSPHRASE:-}" ]]; then
  if ! printf '%s' "${GPG_PASSPHRASE}" \
      | gpg --batch --pinentry-mode loopback --passphrase-fd 0 \
        "${GPG_SIGN_ARGS[@]}" "${APK_DESTINATION}"; then
    echo "ERROR: GPG could not sign ${APK_NAME}; check the configured key and passphrase." >&2
    exit 1
  fi
elif ! gpg --batch --no-tty --pinentry-mode loopback \
    "${GPG_SIGN_ARGS[@]}" "${APK_DESTINATION}"; then
  echo "ERROR: GPG could not sign ${APK_NAME}; check the configured signing key." >&2
  exit 1
fi

echo "Release v${VERSION} prepared successfully."