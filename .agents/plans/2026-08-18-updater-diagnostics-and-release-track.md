# Updater, Release Track, and Diagnostic Log Improvements Implementation Plan

> Reconciled on 2026-08-18: Tasks 1–4 are committed in `94259b6`, `5612cfe`,
> `44e9f6e`, and `8ddf8db`; Task 5 is verified and closed by the reconciliation
> commit recorded in `.superpowers/sdd/2026-08-18-updater-diagnostics-and-release-track/progress.md`.

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make development/stable updates select the correct release metadata, allow verified GitHub artifacts without weakening host security, remove version/description ambiguity, and add useful sanitized device/APK metadata to exported logs.

**Architecture:** Keep release-track selection in Gradle build configuration, derive release descriptions from the version in the release-preparation script, and keep update transport validation in `UpdateChecker`. The updater will use two explicit HTTPS origins—one for the manifest and one for GitHub release artifacts—while rejecting all other hosts. Diagnostic metadata will be captured through an injectable value object so exported-log tests remain deterministic.

**Tech Stack:** Kotlin, Android Gradle Plugin, Jetpack Compose, JUnit 4, Bash, Node.js release tooling, GitHub Releases.

**Spec:** Approved design in the 2026-08-18 conversation; this plan captures the approved design and acceptance criteria.

## Global Constraints

- Stable versions without a prerelease suffix use the `main` manifest; versions containing a semantic-version prerelease suffix use the `dev` manifest.
- Release descriptions are generated from the actual release version and must never be copied from the previous `app-release.json` contents.
- Manifest transport and artifact transport must both use HTTPS and must match their respective configured origins; arbitrary cross-origin URLs remain rejected.
- Exported logs must not include account usernames, passwords, tokens, credentials, or private keys.
- Every behavior change follows a failing-test-first cycle and preserves the existing update digest/signature verification.
- Keep the existing `raw.githubusercontent.com` metadata endpoint and GitHub release artifact endpoint topology unless the configured repository changes.

---

## Task 1: Generate release descriptions from the actual version

**Files:**
- Modify: `.github/scripts/prepare-release.sh` in the inline manifest-generation Node script
- Modify: `.github/scripts/test-release-artifacts.sh` fixture and assertions
- Modify: `app-release.json` description to match its current `version`

**Interfaces:**
- Consumes: The `VERSION` argument already passed to `prepare-release.sh`
- Produces: A manifest whose `description` is derived from `version`, while preserving existing digest, size, URL, and signature fields

- [x] **Step 1: Write the failing release-artifact assertions**

Extend the fixture test so it runs the preparation script for both:

```text
1.0.0
1.0.0-dev.2
```

Assert the resulting manifest descriptions are exactly:

```text
Copy Note 1.0.0 stable release.
Copy Note 1.0.0-dev.2 development release.
```

Update the fixture helper so the version argument is configurable instead of always using `1.0.0`.

- [x] **Step 2: Run the release-artifact test and verify it fails**

Run:

```bash
bash .github/scripts/test-release-artifacts.sh
```

Expected: the new description assertions fail because the current script preserves the stale fixture description.

- [x] **Step 3: Implement canonical description generation**

Inside `.github/scripts/prepare-release.sh`, set `manifest.description` in the existing Node script:

```javascript
const isDevelopment = version.includes("-");
manifest.description = `Copy Note ${version} ${
  isDevelopment ? "development" : "stable"
} release.`;
```

Do not use the previous manifest description as a fallback.

- [x] **Step 4: Update the checked-in manifest**

Change `app-release.json` so its current `version` and `description` agree:

```json
"version": "1.0.4-dev.3",
"description": "Copy Note 1.0.4-dev.3 development release."
```

- [x] **Step 5: Run the release-artifact test and verify it passes**

Run:

```bash
bash .github/scripts/test-release-artifacts.sh
```

Expected: all release artifact tests pass, including atomic failure behavior and both description cases.

- [x] **Step 6: Commit the release metadata fix**

```bash
git add .github/scripts/prepare-release.sh .github/scripts/test-release-artifacts.sh app-release.json
git commit -m "fix(release): derive manifest descriptions from version"
```

---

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

- [x] **Step 1: Write failing transport and track tests**

Add/update tests so they prove:

1. A manifest hosted at `https://raw.githubusercontent.com/...` may reference an APK and signature hosted at `https://github.com/.../releases/download/...` when the GitHub artifact origin is explicitly configured.
2. A download or signature URL from a third host remains rejected before transport access.
3. The user-visible release track helper classifies `1.0.4-dev.2` as development and `1.0.4` as stable.

Use the existing `RecordingTransport` and test manifest helpers; keep all test URLs on non-production test domains.

- [x] **Step 2: Run the focused updater tests and verify they fail**

Run:

```bash
source .bin/env.sh
./gradlew :app:testDebugUnitTest --tests 'com.copynote.app.update.UpdateCheckerTest' \
  --no-daemon
```

Expected: the explicit artifact-origin test fails because the current checker requires the artifact host to equal the metadata host.

- [x] **Step 3: Select the manifest branch from the release version**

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

- [x] **Step 4: Separate metadata and artifact origins in `UpdateChecker`**

Add an injected artifact-origin URL to `UpdateChecker`, defaulting to the manifest URL for existing same-origin unit fixtures:

```kotlin
private val artifactOriginUrl: String = manifestUrl
```

Parse both origins once. Require:

- `manifestUrl` matches the configured metadata origin.
- `manifest.downloadUrl` matches the configured artifact origin.
- `manifest.signatureDownloadUrl` matches the configured artifact origin.

Return the existing typed metadata/download/signature failures with messages that identify the configured release artifact host without echoing credentials or arbitrary URL content. Pass `BuildConfig.RELEASE_DOWNLOAD_ORIGIN` from `EntryListViewModel`.

- [x] **Step 5: Run focused updater tests and verify they pass**

Run the focused command from Step 2. Expected: all update parsing, version comparison, digest, signature, redirect, and origin tests pass.

- [x] **Step 6: Commit the updater transport and track fix**

```bash
git add app/build.gradle.kts app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt app/src/main/java/com/copynote/app/update/UpdateChecker.kt app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt
git commit -m "fix(update): align release tracks and artifact origins"
```

---

## Task 3: Make the update dialog show an unambiguous version comparison

**Files:**
- Modify: `app/src/main/java/com/copynote/app/update/UpdateUiState.kt`
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt`
- Modify: `app/src/androidTest/java/com/copynote/app/ui/EntryListScreenTest.kt`

**Interfaces:**
- Consumes: `BuildConfig.VERSION_NAME`, `ReleaseManifest.version`, and `ReleaseManifest.description`
- Produces: `UpdateUiState.Available(manifest, installedVersion)` with complete version strings

- [x] **Step 1: Write the failing Compose regression**

Add a screen test for an available development update that asserts the dialog contains:

```text
Installed version: 1.0.4-dev.1
Available version: 1.0.4-dev.2
Copy Note 1.0.4-dev.2 development release.
```

Assert the old ambiguous sentence `Version 1.0.4 is available.` is not rendered for that state.

- [x] **Step 2: Run the targeted Compose test and verify it fails**

Run the specific `EntryListScreenTest` test using the project’s existing Android-test command. Expected: the current dialog does not expose installed version and renders the old sentence.

- [x] **Step 3: Carry the installed version into available UI state**

Change `UpdateUiState.Available` to include `installedVersion: String`, and populate it from `BuildConfig.VERSION_NAME` when the ViewModel receives `UpdateResult.UpdateAvailable`.

- [x] **Step 4: Replace ambiguous dialog copy**

Render labeled rows in the available state:

```text
Installed version: <full installed version>
Available version: <full manifest version>
<manifest description or "No release notes were provided.">
Download size: <formatted size>
```

Keep the existing verification statement and Download/Cancel actions. Ensure the full prerelease suffix is always visible.

- [x] **Step 5: Run the targeted Compose test and verify it passes**

Run the new test and the existing update dialog tests. Expected: the labeled installed/available versions and canonical description are visible, with no stale stable-looking copy.

- [x] **Step 6: Commit the update-dialog fix**

```bash
git add app/src/main/java/com/copynote/app/update/UpdateUiState.kt app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt app/src/main/java/com/copynote/app/ui/EntryListScreen.kt app/src/androidTest/java/com/copynote/app/ui/EntryListScreenTest.kt
git commit -m "fix(ui): clarify installed and available versions"
```

---

## Task 4: Add sanitized device and APK metadata to exported logs

**Files:**
- Create: `app/src/main/java/com/copynote/app/debug/DebugLogMetadata.kt`
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`
- Modify: `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt`

**Interfaces:**
- Consumes: `BuildConfig` and Android `Build` values through `DebugLogMetadata.current()`
- Produces: injectable `DebugLogMetadata` used by `debugSnapshot()`

Define:

```kotlin
internal data class DebugLogMetadata(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val buildType: String,
    val updateChannel: String,
    val manifestUrl: String,
    val manufacturer: String,
    val model: String,
    val product: String,
    val androidRelease: String,
    val apiLevel: Int,
    val supportedAbis: List<String>,
)
```

`DebugLogMetadata.current()` must use only non-secret platform/build values. Normalize whitespace and cap free-form device fields before writing them to the log.

- [x] **Step 1: Write the failing log-header test**

Update the ViewModel test factory to inject deterministic metadata and assert an exported log begins with labeled fields for:

```text
package
version_name
version_code
build_type
update_channel
manifest_url
device_manufacturer
device_model
device_product
android_release
api_level
supported_abis
```

Also assert the existing event entries remain present and usernames/passwords remain absent.

- [x] **Step 2: Run the focused log test and verify it fails**

Run:

```bash
source .bin/env.sh
./gradlew :app:testDebugUnitTest --tests 'com.copynote.app.ui.EntryListViewModelTest' \
  --no-daemon
```

Expected: the metadata assertions fail because the current snapshot contains only the title, safety note, and events.

- [x] **Step 3: Implement the injectable metadata provider**

Add `DebugLogMetadata.current()` and a `debugLogMetadata` constructor parameter to `EntryListViewModel` with the production default `DebugLogMetadata.current()`. Keep tests deterministic by passing an explicit fixture value.

- [x] **Step 4: Add the metadata header to `debugSnapshot()`**

Write a labeled metadata block before the event list. Preserve the existing statement that logs contain no entry contents or passwords. Do not include database paths, account counts tied to user data, credentials, or raw exception payloads beyond the existing sanitized cause chain.

- [x] **Step 5: Run focused log tests and verify they pass**

Run the focused ViewModel test command from Step 2. Expected: metadata and existing privacy assertions pass.

- [x] **Step 6: Commit the diagnostic log enhancement**

```bash
git add app/src/main/java/com/copynote/app/debug/DebugLogMetadata.kt app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt
git commit -m "feat(diagnostics): include device and apk metadata in logs"
```

---

## Task 5: Run the complete verification gate and reconcile documentation

**Files:**
- Modify: `README.md` only if the existing diagnostics/update documentation needs to describe the new metadata and channel behavior
- Modify: `.agents/plans/2026-08-18-updater-diagnostics-and-release-track.md` checkboxes as tasks complete

- [x] **Step 1: Run formatting, unit, lint, debug, and Android-test checks**

Run:

```bash
source .bin/env.sh
./gradlew check :app:assembleDebug :app:compileDebugAndroidTestKotlin \
  --no-daemon
```

Expected: `BUILD SUCCESSFUL`.

- [x] **Step 2: Run release workflow script checks**

Run:

```bash
bash .github/scripts/test-release-workflow.sh
bash .github/scripts/test-release-artifacts.sh
```

Expected: both scripts report success.

- [x] **Step 3: Run a signed/minified release build**

Use the repository’s disposable local-keystore procedure or CI signing environment, then run:

```bash
./gradlew :app:assembleRelease --no-daemon
```

Expected: `:app:minifyReleaseWithR8`, signing validation, packaging, and `assembleRelease` all pass. Remove any disposable keystore after verification.

- [x] **Step 4: Review privacy and transport boundaries**

Confirm exported logs contain no account credentials, the updater accepts only the configured metadata/artifact origins, and no broad `-dontwarn` or keep rule was added to hide missing classes or cross-origin behavior.

- [x] **Step 5: Run final repository checks**

```bash
git diff --check
git status --short --branch
```

Expected: no whitespace errors and no uncommitted implementation changes.

- [x] **Step 6: Commit documentation and plan reconciliation**

```bash
git add README.md .agents/plans/2026-08-18-updater-diagnostics-and-release-track.md
git commit -m "docs: reconcile updater diagnostics plan"
```