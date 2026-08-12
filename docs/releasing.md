# Releasing

This template uses semantic-release to version the Android app, update the root
changelog, build the release APK, publish release assets, and back-merge `main`
to `dev`.

## Configure a copied project

Update these values before the first release:

- `rootProject.name` in `settings.gradle.kts`
- `applicationId` and `namespace` in `app/build.gradle.kts`
- `AppConfig.RELEASE_MANIFEST_URL` in
  `app/src/main/java/com/example/baseapp/update/UpdateChecker.kt`
- GitHub repository ownership in the release manifest template and repository
  settings
- `CROWDIN_PROJECT_ID` and `CROWDIN_PERSONAL_TOKEN` in GitHub Actions
- Android signing secrets: `KEYSTORE_B64`, `KEYSTORE_PASSWORD`,
  `KEYSTORE_ENTRY_ALIAS`, and `KEYSTORE_ENTRY_PASSWORD`
- `GPG_PRIVATE_KEY`, `GPG_PASSPHRASE`, and the `GPG_FINGERPRINT` repository
  variable

Do not commit credentials, signing keys, or a production repository URL.

## Release manifest

The updater reads `/app-release.json`:

```json
{
  "created_at": "2026-08-11T00:00:00Z",
  "description": "Release notes in Markdown.",
  "download_url": "https://github.com/OWNER/REPOSITORY/releases/download/v1.0.0/base-app-1.0.0.apk",
  "signature_download_url": "https://github.com/OWNER/REPOSITORY/releases/download/v1.0.0/base-app-1.0.0.apk.asc",
  "version": "1.0.0"
}
```

`version` and `download_url` are required. The signature URL, description,
and creation timestamp are optional.

## Local checks

Run the following before opening a release pull request:

```bash
source .bin/env.sh 2>/dev/null || true
./gradlew :app:testDebugUnitTest :app:assembleDebug
npm ci
node -e "JSON.parse(require('fs').readFileSync('app-release.json', 'utf8')); console.log('release JSON valid')"
node -e "JSON.parse(require('fs').readFileSync('.releaserc', 'utf8')); console.log('semantic-release config valid')"
bash -n init.sh .github/scripts/prepare-release.sh .github/scripts/publish-release-json.sh
```

## Local release signing test

The release scripts accept the same GPG inputs used by CI:

- `GPG_PRIVATE_KEY`: the ASCII-armored private signing key. Keep this as a
  secret.
- `GPG_PASSPHRASE`: the private key passphrase. Keep this as a secret.
- `GPG_FINGERPRINT`: the full fingerprint of the signing key. This selects the
  key and does not need to be secret.

For a local test, set `GPG_PRIVATE_KEY`, `GPG_PASSPHRASE`, and
`GPG_FINGERPRINT` in your shell or environment manager. Do not paste any of
these values into chat, commit them, or put them in `.env` files.

For GitHub Actions, configure `GPG_PRIVATE_KEY` and `GPG_PASSPHRASE` as
repository secrets, and `GPG_FINGERPRINT` as a repository variable. The release
workflow imports the private key and passes the fingerprint to the local
release-preparation script.

After sourcing the repository-managed Java 24 toolchain, run a local preparation
test with a throwaway version:

```bash
source .bin/env.sh
command -v gpg
test -n "${GPG_PRIVATE_KEY:-}" -a -n "${GPG_PASSPHRASE:-}" \
  -a -n "${GPG_FINGERPRINT:-}"
bash ./.github/scripts/prepare-release.sh 0.1.1
test -s app/build/outputs/apk/release/base-app-0.1.1.apk
test -s app/build/outputs/apk/release/base-app-0.1.1.apk.asc
```

The script imports the key into an ephemeral GPG home that is deleted when the
command exits, builds the release APK with Java 24, signs it, and updates the
local release manifest. Since this is a real preparation step, restore
`app/gradle.properties` and
`app-release.json` afterward if the result is only a signing test:

```bash
git restore app/gradle.properties app-release.json
```

To validate semantic-release without publishing or pushing anything, use:

```bash
npx semantic-release --dry-run --no-ci
```

The dry run does not create a tag, GitHub release, or release commit. A real
local publish requires a GitHub token with repository contents and workflow
permissions; do not add that token to source files or chat.