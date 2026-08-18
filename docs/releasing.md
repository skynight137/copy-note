# Releasing Copy Note

Copy Note uses the current repository template's semantic-release pipeline.
The `dev` branch publishes prereleases, while releases from `main` publish
stable versions:

```text
dev  ──> v1.1.6-dev.1
main ──> v1.1.6
```

## Release inputs

The release workflow uses:

- `KEYSTORE_B64` — base64-encoded `app/keystore.jks`
- `KEYSTORE_PASSWORD` — Android keystore password
- `KEYSTORE_ENTRY_ALIAS` — alias of the release key inside the keystore
- `KEYSTORE_ENTRY_PASSWORD` — password of the release key entry
- `GPG_PRIVATE_KEY_B64` — base64-encoded ASCII-armored private key used to
  sign the APK
- `GPG_PASSPHRASE` — passphrase for the GPG private key
- `GPG_FINGERPRINT` — repository secret used to select the GPG signing key

Crowdin uses two additional repository secrets for translation synchronization:

- `CROWDIN_PROJECT_ID`
- `CROWDIN_PERSONAL_TOKEN`

`SESSION_SECRET` is not consumed by the current Android or release workflows. Do
not create or rotate it as part of an Android release unless a future service
starts using it.

Never commit credentials, signing keys, release tokens, or production-only
URLs. Local release signing requires `app/keystore.jks`; debug builds do not
require release credentials.

The release workflow validates every keystore and GPG input before decoding or
importing any secret-derived material. It checks both base64 payloads and the
GPG fingerprint format without printing secret values, then verifies that the
decoded keystore is non-empty. A missing or malformed release input fails the
job before any release build or signing step begins.

The updater's extra verification layers are intentional: Copy Note validates
the manifest and configured origins, verifies the APK digest and detached GPG
signature before installation, and then relies on Android package-signature
verification during install. The comparison with the Morphe Manager reference
and the reasons this is not equivalent to a simple release-asset download are
documented in [Updater architecture](updater-comparison.md).

## Configure release secrets

Configure these values in the GitHub repository that owns the release
workflow. In GitHub, open **Settings > Secrets and variables > Actions**:

- Add `KEYSTORE_B64`, `KEYSTORE_PASSWORD`, `KEYSTORE_ENTRY_ALIAS`,
  `KEYSTORE_ENTRY_PASSWORD`, `GPG_PRIVATE_KEY_B64`, and `GPG_PASSPHRASE` under
  **Repository secrets**.
- Add `GPG_FINGERPRINT` under **Repository secrets**. The workflow uses it to
  verify and select the imported GPG signing key.
- Add `CROWDIN_PROJECT_ID` and `CROWDIN_PERSONAL_TOKEN` under **Repository
  secrets** if the Crowdin workflows are enabled.

The following subsections show how to prepare each value. The commands write
secret material to temporary files or send it directly to GitHub; they do not
put private keys or passwords in the repository.

### Android keystore values

Release builds always use `app/keystore.jks`. Do not replace an existing
keystore: changing it changes the signing identity and prevents Android from
treating future builds as updates to the installed app.

For a new release setup, run this complete command sequence from the repository
root. It generates the keystore without prompts, creates a single-line
`KEYSTORE_B64`, and uploads the keystore values to GitHub:

```bash
source .bin/env.sh
export KEYSTORE_PASSWORD="$(openssl rand -hex 32)"
export KEYSTORE_ENTRY_ALIAS="copynote-release"
export KEYSTORE_ENTRY_PASSWORD="${KEYSTORE_PASSWORD}"

./scripts/generate-keystore.sh
base64 -w 0 app/keystore.jks > /tmp/copynote-keystore.b64

gh secret set KEYSTORE_B64 < /tmp/copynote-keystore.b64
gh secret set KEYSTORE_PASSWORD --body "${KEYSTORE_PASSWORD}"
gh secret set KEYSTORE_ENTRY_ALIAS --body "${KEYSTORE_ENTRY_ALIAS}"
gh secret set KEYSTORE_ENTRY_PASSWORD --body "${KEYSTORE_ENTRY_PASSWORD}"

rm -f /tmp/copynote-keystore.b64
unset KEYSTORE_PASSWORD KEYSTORE_ENTRY_ALIAS KEYSTORE_ENTRY_PASSWORD
```

Keep `app/keystore.jks` in the local release environment. It is ignored by
Git and must never be committed.

### GPG signing values

Use one dedicated release signing key. If the key already exists, keep its
fingerprint and passphrase. For a new key, this complete sequence generates the
key, exports it as base64, and uploads all GPG secrets without interactive
prompts:

```bash
export GPG_PASSPHRASE="$(openssl rand -hex 32)"
GPG_PASS_FILE="$(mktemp)"
umask 077
printf '%s' "${GPG_PASSPHRASE}" > "${GPG_PASS_FILE}"

gpg --batch --pinentry-mode loopback \
  --passphrase-file "${GPG_PASS_FILE}" \
  --quick-generate-key \
  "Copy Note Release <release@copynote.invalid>" rsa4096 sign 2y

export GPG_FINGERPRINT="$(
  gpg --batch --with-colons \
    --list-secret-keys 'release@copynote.invalid' |
    awk -F: '$1 == "fpr" { print $10; exit }'
)"

gpg --batch --pinentry-mode loopback \
  --passphrase-file "${GPG_PASS_FILE}" \
  --armor --export-secret-keys "${GPG_FINGERPRINT}" |
  base64 -w 0 > /tmp/copynote-release-private.asc.b64

gh secret set GPG_PRIVATE_KEY_B64 < /tmp/copynote-release-private.asc.b64
gh secret set GPG_PASSPHRASE --body "${GPG_PASSPHRASE}"
gh secret set GPG_FINGERPRINT --body "${GPG_FINGERPRINT}"

rm -f "${GPG_PASS_FILE}" /tmp/copynote-release-private.asc.b64
unset GPG_PASS_FILE GPG_PASSPHRASE GPG_FINGERPRINT
```

The generated private key remains in the local GPG keyring. Never commit or
print the passphrase, fingerprint, or exported key material.

### Crowdin values

Create or obtain the project ID and personal API token in Crowdin, then store
them as the `CROWDIN_PROJECT_ID` and `CROWDIN_PERSONAL_TOKEN` repository
secrets. These values are used only by `.github/workflows/crowdin_push.yml`
and `.github/workflows/crowdin_pull.yml`; they are not required to build or
sign an APK.

After uploading, verify only that the secret names exist in GitHub Actions
settings. Never echo or paste their values into issues, logs, chat, or
committed files.

## APK size and reduction options

A local `assembleRelease` build measured **14.8 MB** for the universal
`CopyNote-release.apk`. The release build already enables both R8 minification
and resource shrinking in `app/build.gradle.kts`.

The dominant contributors are the native SQLCipher libraries, which are stored
once for each supported ABI:

| ABI | SQLCipher native library |
| --- | ---: |
| `arm64-v8a` | 3.63 MB |
| `armeabi-v7a` | 2.24 MB |
| `x86` | 3.51 MB |
| `x86_64` | 4.03 MB |
| **Total** | **13.40 MB** |

The compressed `classes.dex` is about 1.15 MB. The native libraries cannot be
meaningfully reduced by R8 because they are compiled binaries required for the
encrypted SQLite database.

Choose the distribution strategy based on where the APK is delivered:

1. **Google Play: publish an Android App Bundle (`.aab`)**. Play automatically
   generates ABI-specific APKs, so each device downloads only its native
   library. This is the recommended option for reducing end-user download
   size.
2. **Direct GitHub/APK distribution: publish ABI-specific APKs**. Build
   separate `arm64-v8a`, `armeabi-v7a`, and emulator APKs, then provide a
   matching manifest and SHA-256 for each ABI. The current updater publishes
   one universal APK URL, so ABI-specific delivery requires an updater/manifest
   design change.
3. **Universal APK compatibility: keep the current build**. This supports
   physical ARM devices and x86 emulators from one download, but necessarily
   includes all four SQLCipher binaries.

The app uses `net.zetetic:sqlcipher-android`, whose native libraries are built
with 16 KB ELF alignment for Android 15 and newer 16 KB page-size devices.
Keep the SQLCipher dependency on a release that preserves that alignment.

Do not remove SQLCipher or switch to plain SQLite merely to reduce the APK.
That would change the encrypted-storage security model. Likewise, do not
remove 32-bit ARM or x86 support without explicitly accepting the affected
device and emulator compatibility loss.

To inspect a release artifact locally:

```bash
source .bin/env.sh
./gradlew :app:assembleRelease
stat -c '%s bytes' app/build/outputs/apk/release/CopyNote-release.apk
unzip -lv app/build/outputs/apk/release/CopyNote-release.apk \
  | grep -E 'lib/.+\\.so|classes\\.dex|resources\\.arsc'
```

## Release process

Use Conventional Commits. `feat:` creates a minor release, `fix:` creates a
patch release, and breaking-change markers create a major release. Docs,
style, test, and chore commits do not create a release unless the release
configuration explicitly says otherwise. Keep the Conventional Commits preset
on the 9.x line while `@semantic-release/release-notes-generator` remains at
14.1.0, because that generator version is only compatible with the 9.x preset
line used by this repository.

Semantic-release:

1. Determines the next version from commits since the last release.
2. Updates `app/gradle.properties` and `CHANGELOG.md`.
3. Runs `.github/scripts/prepare-release.sh`.
4. Builds and signs `CopyNote-<version>.apk`.
5. Creates the matching Git tag and GitHub release.
6. Publishes `app-release.json` with the release URLs.

The workflow validates `app-release.json` as JSON and checks its required
version, download URL, SHA-256, and detached-signature fingerprint fields before
semantic-release starts. This keeps unresolved merge-conflict markers or
incomplete metadata from reaching the release build.

Release preparation fails closed unless the build output contains exactly one
universal `CopyNote-release.apk`. The APK, detached signature, and release
manifest are staged in temporary files; the final paths are replaced only after
the digest, size, signature, and metadata checks succeed. A failed preparation
restores the previous `app/gradle.properties` version and leaves the previous
manifest untouched.

Do not hand-edit the release version, push a `v*` tag manually, or rerun an
old tag to validate a workflow change. A tag checks out the exact commit that
created it.

## Release manifest

The app update metadata is stored in `/app-release.json`:

```json
{
  "created_at": "2026-08-12T00:00:00Z",
  "description": "Release notes in Markdown.",
  "download_url": "https://github.com/<owner>/<repository>/releases/download/v1.0.3/CopyNote-1.0.3.apk",
  "signature_download_url": "https://github.com/<owner>/<repository>/releases/download/v1.0.3/CopyNote-1.0.3.apk.asc",
  "signature_key_fingerprint": "0123456789ABCDEF0123456789ABCDEF01234567",
  "sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
  "size_bytes": 1351621,
  "version": "1.0.3"
}
```

`version`, `download_url`, and `sha256` are required. `sha256` must be the
lowercase SHA-256 digest of the exact APK at `download_url`. `size_bytes` is the
APK size advertised to the app before download. A detached signature must be
paired with the 40-character `signature_key_fingerprint`; the signature URL and
fingerprint are optional only when no detached signature is published.

Stable builds read the manifest from the `main` branch, while semantic-version
prereleases read it from `dev`. Debug builds also read the `dev` branch
manifest so local testing follows prereleases and does not depend on the stable
release metadata being available yet. A custom manifest endpoint can be
supplied with the Gradle property `releaseManifestUrl`.

The canonical GitHub repository for the default manifest URLs is
`release.repository` in the root `gradle.properties` file. Release preparation
fails before building if that setting does not match the repository selected by
`GITHUB_REPOSITORY` or `origin`, preventing a renamed or forked checkout from
publishing metadata to an unintended origin.

For update safety, the manifest URL must use the configured normalized HTTPS
metadata origin, while `download_url` and `signature_download_url` must use the
configured normalized HTTPS artifact origin (the GitHub release origin by
default), including the effective port. The updater also rejects cross-host or
HTTP-downgrade redirects before opening the next connection. Changing
`releaseManifestUrl` changes only the trusted metadata endpoint; changing the
artifact repository requires updating `release.repository` as well.

## Local verification

Run the repository-managed toolchain before opening a release pull request:

```bash
source .bin/env.sh 2>/dev/null || true
./gradlew :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin :app:assembleDebug
npm ci --include=dev
node -e "JSON.parse(require('fs').readFileSync('app-release.json', 'utf8')); console.log('release JSON valid')"
node -e 'const m=require("./app-release.json"); if (!m.version || !m.download_url || !/^[0-9a-f]{64}$/.test(m.sha256)) process.exit(1); console.log("release metadata valid")'
node -e 'const m=require("./app-release.json"); if (m.signature_download_url && !/^[A-Fa-f0-9]{40}$/.test(m.signature_key_fingerprint || "")) process.exit(1); console.log("release signature metadata valid")'
node -e "JSON.parse(require('fs').readFileSync('.releaserc', 'utf8')); console.log('semantic-release config valid')"
bash -n scripts/setup.sh .github/scripts/*.sh
bash .github/scripts/test-release-workflow.sh
bash .github/scripts/test-release-artifacts.sh
```

To validate release planning without publishing or changing the repository:

```bash
npx semantic-release --dry-run --no-ci
```

The full dry-run path still requires the CI-provided GitHub authentication
available in the release workflow. Locally, the generator probe can verify
changelog rendering and release-note output without publishing anything or
depending on authenticated release access.

For a real signed preparation test, configure the release secrets in the
environment, source `.bin/env.sh`, and run:

```bash
bash .github/scripts/prepare-release.sh 0.1.1
test -s app/build/outputs/apk/release/CopyNote-0.1.1.apk
test -s app/build/outputs/apk/release/CopyNote-0.1.1.apk.asc
```

If this is only a throwaway test, restore generated metadata afterward:

```bash
git restore app/gradle.properties app-release.json
```