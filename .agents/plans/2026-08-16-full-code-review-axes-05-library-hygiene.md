---
id: 2026-08-16-full-code-review-axes-05-library-hygiene
name: full-code-review-axes — Review dependency and supported API hygiene
kind: plan
status: done
---

## Scope
Reviewed dependency and supported API hygiene across:
- `gradle/libs.versions.toml`
- `app/build.gradle.kts`, `build.gradle.kts`, `settings.gradle.kts`
- `package.json`, `package-lock.json`, `.releaserc`
- Android/Kotlin/Compose/SQLCipher/serialization/update APIs and related tests
- Canonical project docs and local review memory for dependency/release boundaries

Review constraints honored:
- No source, build, release, documentation, memory, or test files were modified.
- No installs, upgrades, secret access, remote access, or release actions were attempted.
- Online changelog/vulnerability validation was not available, so findings are limited to local evidence.

## Evidence reviewed
Key local evidence:
- `gradle/libs.versions.toml`: Compose BOM `2026.06.01`, `material3 1.5.0-alpha25`, Kotlin `2.4.10`, AGP `9.3.1`, `ui-tooling 1.11.4`, lifecycle `2.11.0`, SQLCipher `4.17.0`, SQLite `2.6.2`.
- `app/build.gradle.kts`: direct test dependencies (`junit`, `org.json`, AndroidX test artifacts), Compose/UI deps, SQLCipher, SQLite; `androidTestImplementation` is present only for instrumentation support; no Compose test dependency is declared.
- `app/src/main/java/com/copynote/app/update/ReleaseManifest.kt`: manifest parsing uses `org.json.JSONObject`, HTTPS-only checks, semantic-version and SHA-256 validation.
- `app/src/main/java/com/copynote/app/update/UpdateChecker.kt`: manifest URL origin enforcement; same-origin check for downloads; local file cache and digest verification.
- `app/src/main/java/com/copynote/app/data/AccountDatabase.kt`: SQLCipher is used directly; Android `SQLiteDatabase` is imported only as the plaintext alias for migration/compat logic.
- `package.json` and `.releaserc`: semantic-release plus plugins; lockfile includes exact resolved tarballs and plugin transitive dependencies.
- Project docs: README/security and update behavior align with current source; `.bin/env.sh` sets Java/Android/Gradle environment for verification.

## Findings

### 1) Required — Compose test coverage is missing from declared dependencies
**Evidence:** `app/build.gradle.kts` declares Compose runtime/UI tooling/material3, but there is no `androidTestImplementation` or `testImplementation` for `androidx.compose.ui:ui-test-junit4` or `androidx.compose.ui:ui-test-manifest`. The test tree currently covers data, storage, and update behavior, but not Compose behavior.

**Why this matters:** The app’s highest-churn UI surface is Compose, and dependency-sensitive regressions in Material3 or Compose runtime/layout behavior will not be covered by a dedicated Compose test harness. That is a library-hygiene gap because the build already depends on Compose but lacks the matching test dependency set to validate compatibility-sensitive UI code.

**Suggested remedy:** Add Compose UI test dependencies in the module test configuration and add at least one smoke test around the main screen or dialog state transitions.

### 2) Required — Version alignment for Compose artifacts is internally inconsistent
**Evidence:** `gradle/libs.versions.toml` pins `compose-bom = 2026.06.01`, `compose-material3 = 1.5.0-alpha25`, and `ui-tooling = 1.11.4`. The BOM governs unversioned Compose runtime/UI coordinates, but `material3` and `ui-tooling` are explicitly versioned outside the BOM.

**Why this matters:** Mixed explicit versions can intentionally override the BOM, but they also create a higher risk of runtime/compiler/test mismatch when the BOM advances independently. This is especially relevant here because the app uses `implementation(platform(libs.compose.bom))` and then overrides at least two Compose artifacts manually.

**Suggested remedy:** Either align more Compose artifacts to the BOM-managed set or document the intentional exception where an alpha/material/tooling override is required and why. Re-evaluate whether `ui-tooling` should be BOM-aligned or pinned for a specific reason.

### 3) Required — Release-update endpoint default is hard-coded to an upstream branch that does not match current release topology
**Evidence:** `app/build.gradle.kts` sets `RELEASE_MANIFEST_URL` defaults to `https://raw.githubusercontent.com/skynight137/copy-note/main/app-release.json` for release and `.../dev/app-release.json` for debug. `README.md` now documents the repository as “Published builds are available from the GitHub Releases page” and `dev`/`main` release flows, while local memory `update-release-origin.md` emphasizes same-origin boundaries.

**Why this matters:** This is dependency-adjacent supported-API hygiene because the updater is effectively a networked dependency on release metadata. A hard-coded owner/repo/branch path is brittle and can silently drift from the project’s current origin if the repository is renamed or mirrored, and it is already discordant with other local references that identify the app as Copy Note without that owner path. The code’s same-origin check protects transport, but not the correctness of the default endpoint.

**Suggested remedy:** Centralize the default release manifest origin/path in one build constant or documented property so the app, release tooling, and docs cannot diverge silently.

### 4) Required — `org.json` is used directly in production code without a corresponding explicit version policy in the version catalog
**Evidence:** `app/src/main/java/com/copynote/app/update/ReleaseManifest.kt` imports `org.json.JSONObject`; `app/build.gradle.kts` adds `testImplementation("org.json:json:20240303")`, but `gradle/libs.versions.toml` does not own that dependency and there is no production `implementation` entry for it. Tests and production code therefore rely on a direct declaration outside the version catalog.

**Why this matters:** The project otherwise treats `gradle/libs.versions.toml` as the source of truth. Leaving `org.json` outside that catalog weakens dependency ownership and makes version drift harder to audit across the app and tests.

**Suggested remedy:** Move `org.json` to the version catalog or document why it is intentionally test-only in Gradle despite being used by production code.

### 5) Optional/Consider — `mavenLocal()` is enabled for both plugin and dependency resolution
**Evidence:** `settings.gradle.kts` includes `mavenLocal()` in both `pluginManagement.repositories` and `dependencyResolutionManagement.repositories`.

**Why this matters:** This can be useful for local plugin iteration, but it also allows unpublished or stale local artifacts to override central ones, which weakens provenance and reproducibility for dependency-hygiene review. Since the project uses a lockfile for Node and a version catalog for Gradle, local Maven overrides are the main remaining trust gap.

**Suggested remedy:** Consider removing `mavenLocal()` outside of explicit local-development workflows, or isolate it behind a documented opt-in.

### 6) Optional/Consider — Node release tooling is not lockfile-pinned in `package.json`
**Evidence:** `package.json` uses caret ranges for all semantic-release dependencies, while `package-lock.json` captures a full resolved tree. That is normal for npm, but it means the source manifest itself is not a strict lock source.

**Why this matters:** The repo is honest about using the lockfile, but the manifest still permits broad semver drift on reinstall unless the lockfile is respected. That is acceptable for dev tooling, yet it is a dependency-hygiene consideration because release automation is a production-adjacent path.

**Suggested remedy:** Treat the lockfile as mandatory in release workflows and keep the package manifest intentionally minimal; no code change is required if that is already the operational policy.

### 7) FYI — Local tests do cover several dependency-sensitive behaviors, but not all of them
**Evidence:** Tests exist for YAML/CSV codecs, database key storage, account repository behavior, and update transport/manifest validation. Update tests explicitly exercise same-origin rejection, metadata kind separation, digest mismatch cleanup, and manifest parsing behavior.

**Why this matters:** The suite is strong around storage and updater dependencies, but it does not yet prove Compose/UI library compatibility or plugin-resolution behavior. That should be tracked as a coverage gap rather than assumed to be safe.

## Conclusions
- The most actionable dependency-hygiene gaps are missing Compose UI test coverage and inconsistent Compose version ownership/alignment.
- The updater’s default manifest URL is a supported-API risk because it is hard-coded and not centrally owned.
- Production use of `org.json` should be brought under the same explicit dependency-ownership policy as the rest of the app.
- `mavenLocal()` and caret-ranged Node tooling are acceptable only if the team explicitly accepts the reproducibility tradeoff.

## Verification
Completed by reading and cross-checking the following local files and lines:
- `gradle/libs.versions.toml`
- `app/build.gradle.kts`
- `build.gradle.kts`
- `settings.gradle.kts`
- `package.json`
- `package-lock.json` references for semantic-release packages
- `app/src/main/java/com/copynote/app/update/ReleaseManifest.kt`
- `app/src/main/java/com/copynote/app/update/UpdateChecker.kt`
- `app/src/main/java/com/copynote/app/data/AccountDatabase.kt`
- `app/src/androidTest/java/com/copynote/app/data/AccountDatabaseTest.kt`
- `app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt`
- `README.md`, `docs/README.md`, `CONTRIBUTING.md`, `.replit`, `replit.md`, `.bin/env.sh`
- `.agents/memory/update-release-origin.md`

## Remaining risks
- No online package advisory/changelog validation was performed, so this review cannot claim vulnerability status for any dependency.
- `package-lock.json` was not fully enumerated line-by-line; findings rely on targeted local searches and the manifest’s declared dependency set.
- Compose compatibility risk may be larger than the current evidence shows if transitive artifacts are silently overriding the BOM.

FILE_WRITTEN: .agents/plans/2026-08-16-full-code-review-axes-05-library-hygiene.md
