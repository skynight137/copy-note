---
id: 2026-08-15-copy-note-sequential-code-review-05-library-hygiene
name: copy-note-sequential-code-review — 05-library-hygiene findings
kind: plan
category: review
status: done
reusable: false
description: Findings from the Library hygiene review.
tags: [code-review, 05-library-hygiene]
---

**Scope:** dependencies, supported APIs, versions, and usage across app/build.gradle.kts, gradle/libs.versions.toml, package.json/package-lock.json, release metadata/config, and source call sites in the update/storage paths.

**Axis:** Library hygiene

**Verification:** Reviewed dependency declarations, version catalog entries, release-tooling manifests, and the update/encrypted-storage callers referenced by the dependency set. No application source was modified. Baseline build verification was not rerun here; the provided context says the last full run only failed at :app:spotlessKotlinCheck in UpdateChecker.kt and UpdateCheckerTest.kt, so no clean-build claim is made.

| ID | Severity | Location | Impact | Recommended fix | Evidence | Status |
| --- | --- | --- | --- | --- | --- | --- |
| LH-001 | LOW | gradle/libs.versions.toml:5, app/build.gradle.kts:28-30 | Compose Material 3 is pinned to an alpha release, which increases API churn risk and makes hygiene/support expectations weaker than a stable dependency line. | Move to the latest stable Material 3 release once the app is compatible; if alpha is intentional, document the reason in the dependency catalog. | The catalog uses `compose-material3 = "1.5.0-alpha25"` and app code depends on it through `libs.compose.material3` in `EntryListScreen.kt`, `EntryEditorDialog.kt`, and `MainActivity.kt`. | recommended |
| LH-002 | LOW | gradle/libs.versions.toml:13, app/build.gradle.kts:25-33 | `ui-tooling` is included as a production `implementation` dependency, which is usually unnecessary outside debug/inspection paths and increases shipped surface area. | Restrict `compose-ui-tooling` to debug-only or test-only scopes if no release code actually references it. | `implementation(libs.compose.ui.tooling)` is declared in the app module, while the catalog version `ui-tooling = "1.11.4"` is a tooling artifact and the visible source imports do not show release-path usage. | recommended |
| LH-003 | LOW | app/build.gradle.kts:12-16 | Direct, hardcoded test dependency versions bypass the version catalog and make maintenance uneven across the dependency set. | Move the JUnit and AndroidX test coordinates into the version catalog for consistency, or document why these test-only versions are intentionally managed inline. | The app module uses inline strings for `junit:junit:4.13.2`, `org.json:json:20240303`, and AndroidX test artifacts rather than `libs.versions.toml`. | recommended |
| LH-004 | LOW | package.json:4-13, package-lock.json | Release tooling uses broad caret ranges in `package.json`, which can drift from the locked state and obscure the exact supported semantic-release/plugin versions. | Pin release-tooling dependencies more explicitly or add a documented update workflow that explains when the lockfile is the authoritative source. | `package.json` declares caret ranges for semantic-release packages; `package-lock.json` captures exact resolved versions, so the project depends on lockfile discipline for reproducibility. | recommended |
| LH-005 | LOW | app/build.gradle.kts:20-23, gradle/libs.versions.toml:12, docs/releasing.md:174-176 | SQLCipher is intentionally retained for encrypted local storage, but its large native payload dominates APK size and should be explicitly treated as an accepted dependency cost. | Keep SQLCipher pinned only as long as encrypted-storage requirements remain; if reconsidered, evaluate ABI split distribution rather than removing the library. | The release docs explicitly state the app uses `net.zetetic:sqlcipher-android`, that its native libraries account for most release size, and that they preserve 16 KB alignment for Android 15+ devices. | accepted-risk |
| LH-006 | LOW | app/src/main/java/com/copynote/app/update/ReleaseManifest.kt:14-35, app/src/main/java/com/copynote/app/update/UpdateChecker.kt:45-115 | JSON parsing and HTTPS validation are implemented with platform classes, which is acceptable but should be tracked because release metadata parsing is security-sensitive and library-light. | No code change required; keep the current minimal parser unless a new dependency is introduced for stronger validation. | The release manifest parser uses `org.json.JSONObject` and manual validation, while update download paths enforce HTTPS and SHA-256 checks without adding a heavier JSON stack. | accepted-risk |

FILE_WRITTEN: .agents/plans/2026-08-15-copy-note-sequential-code-review-05-library-hygiene.md
