---
id: 2026-08-15-signed-app-updater
name: Signed app updater implementation plan
kind: plan
category: implementation
status: complete
description: Add a user-triggered update check that validates release metadata and APK integrity before handing installation to Android.
---

# Signed App Updater Implementation Plan

> **For agentic workers:** Use `delegation-mode` for resumable or multi-worker execution. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Let users manually check for a newer Copy Note APK, inspect its release notes, and install only an artifact whose expected digest matches the release metadata and whose package signature is accepted by Android.

**Architecture:** Keep update discovery explicit and user initiated. Read a small HTTPS release manifest from the configured project release endpoint, compare its semantic version with the installed version, download the APK into app cache, verify its SHA-256 digest before exposing an install action, and use `FileProvider` plus Android's package installer for the final signature check. Do not implement silent installation, forced updates, or background polling.

**Tech Stack:** Kotlin, Android `HttpURLConnection`, Kotlin coroutines, Compose Material 3, `FileProvider`, Android `PackageInstaller`.

**Spec:** `docs/releasing.md`, `app-release.json`

## Global Constraints

- The update check is manual and must not run on app startup.
- Network access is HTTPS-only and must not log release URLs containing credentials or entry contents.
- APK installation remains subject to Android's user confirmation and package-signature verification.
- The app must remain fully usable offline; network, metadata, digest, and install failures are recoverable UI states.
- Release metadata must include a SHA-256 digest for the exact APK referenced by `download_url`.

---

### Task 1: Extend release metadata with artifact integrity

**Files:**
- Modify: `app-release.json`
- Modify: `.github/scripts/prepare-release.sh`
- Modify: `.github/scripts/publish-release-json.sh`
- Modify: `docs/releasing.md`
- Test: `.github/scripts/prepare-release.sh` validation commands in `docs/releasing.md`

**Interfaces:**
- Consumes: The existing `download_url`, `signature_download_url`, `version`, and release-description fields.
- Produces: A manifest field named `sha256` containing the lowercase SHA-256 hex digest of the exact APK at `download_url`.

- [x] **Step 1: Write the failing metadata validation**

Add a release-script assertion that the generated manifest contains `version`, `download_url`, and a 64-character lowercase `sha256` value, while retaining the optional detached signature URL.

- [x] **Step 2: Run the validation to verify it fails**

Run:

```bash
node -e 'const m=require("./app-release.json"); if (!/^[0-9a-f]{64}$/.test(m.sha256)) process.exit(1)'
```

Expected: FAIL against the current manifest because it has no `sha256` field.

- [x] **Step 3: Generate and document the digest**

Update the preparation script to calculate the digest after the signed APK is built, include it in `app-release.json`, and update the release documentation and checked-in example manifest.

- [x] **Step 4: Run the metadata checks**

Run:

```bash
node -e 'const m=require("./app-release.json"); if (!m.version || !m.download_url || !/^[0-9a-f]{64}$/.test(m.sha256)) process.exit(1); console.log("release metadata valid")'
bash -n .github/scripts/prepare-release.sh .github/scripts/publish-release-json.sh
```

Expected: exit 0 with valid metadata and shell syntax.

- [x] **Step 5: Compile the affected project or package**

Run:

```bash
./gradlew :app:assembleDebug
```

Expected: exit 0 with no Android build errors.

- [x] **Step 6: Review the complete diff**

```bash
git diff --check
git diff -- app-release.json .github/scripts/prepare-release.sh .github/scripts/publish-release-json.sh docs/releasing.md
git status --short
```

Confirm that no release credentials, generated APKs, or unrelated files are included.

- [x] **Step 7: Commit the verified increment**

```bash
git add app-release.json .github/scripts/prepare-release.sh .github/scripts/publish-release-json.sh docs/releasing.md
git diff --cached --check
git diff --cached
git commit -m "build: publish APK integrity metadata"
```

### Task 2: Implement safe update discovery and verification

**Files:**
- Create: `app/src/main/java/com/copynote/app/update/ReleaseManifest.kt`
- Create: `app/src/main/java/com/copynote/app/update/UpdateChecker.kt`
- Create: `app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt`
- Modify: `app/build.gradle.kts`
- Modify: `app/src/main/AndroidManifest.xml`

**Interfaces:**
- Consumes: A release-manifest URL, the installed version name, and a filesystem cache directory.
- Produces: Typed states for no update, available update, metadata failure, download failure, digest mismatch, and verified APK readiness.

- [x] **Step 1: Write failing unit tests**

Cover version comparison, HTTPS-only URL rejection, required-field validation, lowercase SHA-256 comparison, digest mismatch rejection, and no-update behavior. Use injected HTTP and filesystem seams so tests never access the network.

- [x] **Step 2: Run the focused tests**

Run:

```bash
./gradlew :app:testDebugUnitTest --tests 'com.copynote.app.update.UpdateCheckerTest'
```

Expected: FAIL because the typed update states and checker do not exist.

- [x] **Step 3: Implement the checker with bounded I/O**

Parse only the documented manifest fields, require `https`, cap response and APK sizes before allocating unbounded memory, stream the APK to cache, compute SHA-256 while writing, delete a mismatched artifact, and return a verified file only after the digest matches.

- [x] **Step 4: Run the focused tests**

Run the same Gradle test command and expect all update-check tests to pass.

- [x] **Step 5: Compile the affected project or package**

Run:

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Expected: exit 0 with no compile or test errors.

- [x] **Step 6: Review the complete diff**

```bash
git diff --check
git diff -- app/src/main/java/com/copynote/app/update app/src/test/java/com/copynote/app/update app/build.gradle.kts AndroidManifest.xml
git status --short
```

- [x] **Step 7: Commit the verified increment**

```bash
git add app/src/main/java/com/copynote/app/update app/src/test/java/com/copynote/app/update app/build.gradle.kts AndroidManifest.xml
git diff --cached --check
git diff --cached
git commit -m "feat: verify downloaded app updates"
```

### Task 3: Add the manual update UI and Android install handoff

**Files:**
- Create: `app/src/main/res/xml/file_paths.xml`
- Create: `app/src/main/java/com/copynote/app/update/UpdateUiState.kt`
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt`
- Modify: `app/src/main/java/com/copynote/app/MainActivity.kt`
- Modify: `app/src/main/AndroidManifest.xml`
- Test: `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt`

**Interfaces:**
- Consumes: `UpdateChecker` states and a verified cached APK.
- Produces: A More actions menu item, release-note dialog, progress/error states, and an explicit Android install intent.

- [x] **Step 1: Write the failing UI-state tests**

Cover that a no-update check produces a non-blocking message, an available update exposes release notes and download size, and digest failure never exposes an install action.

- [x] **Step 2: Run the focused tests**

Run:

```bash
./gradlew :app:testDebugUnitTest --tests 'com.copynote.app.ui.EntryListViewModelTest'
```

Expected: FAIL until the update state is connected to the screen.

- [x] **Step 3: Add the manual flow**

Add `Check for updates` to the existing actions menu. Keep the release-manifest endpoint configurable through a non-secret build constant, show the release version and notes before download, expose progress and recoverable failures, and offer installation only for a digest-verified APK.

- [x] **Step 4: Add the Android handoff**

Expose only the cache file through `FileProvider`, grant temporary read permission to the package installer, and start the user-confirmed install intent. Do not open arbitrary local files or accept non-APK content.

- [x] **Step 5: Run tests and compile**

Run:

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Expected: exit 0 with no lint, test, or compile errors.

- [x] **Step 6: Review and commit**

```bash
git diff --check
git diff -- app/src/main app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt
git status --short
git add app/src/main app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt
git diff --cached --check
git diff --cached
git commit -m "feat: add manual app update flow"
```

## Reconciliation record

- Manual update discovery, release-note review, bounded download verification,
  and the FileProvider install handoff are present on `dev`.
- Unit tests, Android lint, and debug APK packaging pass for the complete
  updater flow.
