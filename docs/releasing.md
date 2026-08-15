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

Keep the existing release keystore when one already exists. Replacing it
changes the signing identity and prevents Android from treating future builds
as updates to the installed app.

If this is a new project, generate the keystore locally and answer the
password prompts without putting passwords in shell history:

```bash
mkdir -p app
keytool -genkeypair \
  -v \
  -keystore app/keystore.jks \
  -storetype JKS \
  -alias copynote-release \
  -keyalg RSA \
  -keysize 4096 \
  -validity 10000
```

Record the values entered during that command:

- `KEYSTORE_PASSWORD` is the keystore password.
- `KEYSTORE_ENTRY_ALIAS` is `copynote-release` (or the alias chosen during
  generation).
- `KEYSTORE_ENTRY_PASSWORD` is the key-entry password.

Create `KEYSTORE_B64` as a single-line base64 encoding of the binary keystore:

```bash
# Linux/GNU coreutils
base64 -w 0 app/keystore.jks > /tmp/copynote-keystore.b64

# macOS/BSD alternative
base64 app/keystore.jks | tr -d '\n' > /tmp/copynote-keystore.b64
```

The file `/tmp/copynote-keystore.b64` contains sensitive material. Do not
commit it. After uploading it as `KEYSTORE_B64`, remove the temporary file.

### GPG signing values

Use a dedicated release signing key. If one does not exist, create it with
GPG's interactive key generator:

```bash
gpg --full-generate-key
```

Find the fingerprint of the secret key, not just its short key ID:

```bash
gpg --list-secret-keys --keyid-format LONG
```

Set `GPG_FINGERPRINT` to the full 40-character hexadecimal fingerprint shown
for the release key. Export the private key in ASCII-armored form:

```bash
gpg --armor --export-secret-keys GPG_FINGERPRINT \
  > /tmp/copynote-release-private.asc
```

Replace `GPG_FINGERPRINT` in the command with the fingerprint value locally;
do not write the literal placeholder into the secret. Store the complete
contents of `/tmp/copynote-release-private.asc` as a base64-encoded
`GPG_PRIVATE_KEY_B64` repository secret and store the key's passphrase as
`GPG_PASSPHRASE`. Create the encoded value without line wrapping:

```bash
base64 -w 0 /tmp/copynote-release-private.asc \
  > /tmp/copynote-release-private.asc.b64
```

The file `/tmp/copynote-release-private.asc.b64` contains sensitive material.
Remove both temporary files after uploading them.

### Crowdin values

Create or obtain the project ID and personal API token in Crowdin, then store
them as the `CROWDIN_PROJECT_ID` and `CROWDIN_PERSONAL_TOKEN` repository
secrets. These values are used only by `.github/workflows/crowdin_push.yml`
and `.github/workflows/crowdin_pull.yml`; they are not required to build or
sign an APK.

### GitHub CLI upload without displaying secret values

After authenticating the GitHub CLI and selecting the repository, these
commands upload prepared files without printing their contents:

```bash
gh secret set KEYSTORE_B64 < /tmp/copynote-keystore.b64
gh secret set GPG_PRIVATE_KEY_B64 < /tmp/copynote-release-private.asc.b64
gh secret set KEYSTORE_PASSWORD
gh secret set KEYSTORE_ENTRY_ALIAS
gh secret set KEYSTORE_ENTRY_PASSWORD
gh secret set GPG_PASSPHRASE
gh secret set GPG_FINGERPRINT
```

The password commands prompt for their values. Replace the fingerprint
placeholder locally before running the final command. Verify only that secret
names exist in the GitHub Actions settings; never echo or paste their values
into issues, logs, chat, or committed files.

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
configuration explicitly says otherwise.

Semantic-release:

1. Determines the next version from commits since the last release.
2. Updates `app/gradle.properties` and `CHANGELOG.md`.
3. Runs `.github/scripts/prepare-release.sh`.
4. Builds and signs `CopyNote-<version>.apk`.
5. Creates the matching Git tag and GitHub release.
6. Publishes `app-release.json` with the release URLs.

Do not hand-edit the release version, push a `v*` tag manually, or rerun an
old tag to validate a workflow change. A tag checks out the exact commit that
created it.

## Release manifest

The app update metadata is stored in `/app-release.json`:

```json
{
  "created_at": "2026-08-12T00:00:00Z",
  "description": "Release notes in Markdown.",
  "download_url": "https://github.com/skynight137/app-note/releases/download/v1.0.3/CopyNote-1.0.3.apk",
  "signature_download_url": "https://github.com/skynight137/app-note/releases/download/v1.0.3/CopyNote-1.0.3.apk.asc",
  "sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
  "size_bytes": 1351621,
  "version": "1.0.3"
}
```

`version`, `download_url`, and `sha256` are required. `sha256` must be the
lowercase SHA-256 digest of the exact APK at `download_url`. `size_bytes` is the
APK size advertised to the app before download. The signature URL, description,
size, and creation timestamp are optional.

Stable builds read the manifest from the `main` branch. Debug builds read the
`dev` branch manifest so local testing follows prereleases and does not depend
on the stable release metadata being available yet. A custom manifest endpoint
can be supplied with the Gradle property `releaseManifestUrl`.

## Local verification

Run the repository-managed toolchain before opening a release pull request:

```bash
source .bin/env.sh 2>/dev/null || true
./gradlew :app:testDebugUnitTest :app:assembleDebug
npm ci
node -e "JSON.parse(require('fs').readFileSync('app-release.json', 'utf8')); console.log('release JSON valid')"
node -e 'const m=require("./app-release.json"); if (!m.version || !m.download_url || !/^[0-9a-f]{64}$/.test(m.sha256)) process.exit(1); console.log("release metadata valid")'
node -e "JSON.parse(require('fs').readFileSync('.releaserc', 'utf8')); console.log('semantic-release config valid')"
bash -n init.sh .github/scripts/*.sh
```

To validate release planning without publishing or changing the repository:

```bash
npx semantic-release --dry-run --no-ci
```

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