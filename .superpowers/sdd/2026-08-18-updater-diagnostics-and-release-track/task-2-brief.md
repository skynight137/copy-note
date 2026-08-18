## Task 2: Align prerelease/stable tracks and trusted artifact transport

**Files:**
- Modify: `app/build.gradle.kts`
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt` at `UpdateChecker` construction
- Modify: `app/src/main/java/com/copynote/app/update/UpdateChecker.kt`
- Modify: `app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt`

**Interfaces:**
- Consumes: `version`, `releaseRepository`, and `releaseManifestUrl` Gradle properties
- Produces: `BuildConfig.RELEASE_MANIFEST_URL`, `BuildConfig.RELEASE_DOWNLOAD_ORIGIN`, and `BuildConfig.RELEASE_CHANNEL`
- Produces: `UpdateChecker` validation that separates metadata origin from artifact origin

- [ ] **Step 1: Write failing transport and track tests**

Add/update tests so they prove:

1. A manifest hosted at `https://raw.githubusercontent.com/...` may reference an APK and signature hosted at `https://github.com/.../releases/download/...` when the GitHub artifact origin is explicitly configured.
2. A download or signature URL from a third host remains rejected before transport access.
3. The user-visible release track helper classifies `1.0.4-dev.2` as development and `1.0.4` as stable.

Use the existing `RecordingTransport` and test manifest helpers; keep all test URLs on non-production test domains.

- [ ] **Step 2: Run the focused updater tests and verify they fail**

Run:

```bash
source .bin/env.sh
./gradlew :app:testDebugUnitTest --tests 'com.copynote.app.update.UpdateCheckerTest' \
  --no-daemon
```

Expected: the explicit artifact-origin test fails because the current checker requires the artifact host to equal the metadata host.

- [ ] **Step 3: Select the manifest branch from the release version**

In `app/build.gradle.kts`, derive the release branch from the project version:

```kotlin
val releaseChannel =
    if (version.toString().substringBefore('+').contains('-')) "development" else "stable"
val releaseManifestBranch = if (releaseChannel == "development") "dev" else "main"
```

Use `releaseManifestBranch` for the default release manifest URL. Keep debug builds on `dev`, and expose:

```kotlin
buildConfigField("String", "RELEASE_CHANNEL", "\"$releaseChannel\"")
buildConfigField(
    "String",
    "RELEASE_DOWNLOAD_ORIGIN",
    "\"https://github.com/$releaseRepository\"",
)
```

Ensure debug overrides set `RELEASE_CHANNEL` to `development` while retaining the same artifact origin.

- [ ] **Step 4: Separate metadata and artifact origins in `UpdateChecker`**

Add an injected artifact-origin URL to `UpdateChecker`, defaulting to the manifest URL for existing same-origin unit fixtures:

```kotlin
private val artifactOriginUrl: String = manifestUrl
```

Parse both origins once. Require:

- `manifestUrl` matches the configured metadata origin.
- `manifest.downloadUrl` matches the configured artifact origin.
- `manifest.signatureDownloadUrl` matches the configured artifact origin.

Return the existing typed metadata/download/signature failures with messages that identify the configured release artifact host without echoing credentials or arbitrary URL content. Pass `BuildConfig.RELEASE_DOWNLOAD_ORIGIN` from `EntryListViewModel`.

- [ ] **Step 5: Run focused updater tests and verify they pass**

Run the focused command from Step 2. Expected: all update parsing, version comparison, digest, signature, redirect, and origin tests pass.

- [ ] **Step 6: Commit the updater transport and track fix**

```bash
git add app/build.gradle.kts app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt app/src/main/java/com/copynote/app/update/UpdateChecker.kt app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt
git commit -m "fix(update): align release tracks and artifact origins"
```

---

