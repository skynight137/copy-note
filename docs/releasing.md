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
- `KEYSTORE_PASSWORD`
- `KEYSTORE_ENTRY_ALIAS`
- `KEYSTORE_ENTRY_PASSWORD`
- `GPG_PRIVATE_KEY`
- `GPG_PASSPHRASE`
- `GPG_FINGERPRINT` as the repository variable used to select the signing key

Never commit credentials, signing keys, release tokens, or production-only
URLs. Local release signing requires `app/keystore.jks`; debug builds do not
require release credentials.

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