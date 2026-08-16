---
id: 2026-08-15-copy-note-sequential-code-review-04-infra-fit
name: copy-note-sequential-code-review — 04-infra-fit findings
kind: plan
category: review
status: done
reusable: false
description: Findings from the Infrastructure review.
tags: [code-review, 04-infra-fit]
---

**Scope:** Infrastructure review of existing project wiring, boundaries, and operations.

**Axis:** Infrastructure

**Verification:** Reviewed Gradle wiring, release tooling, manifest/configuration files, backup/update boundaries, and canonical docs. Baseline note: the full command was previously reported to fail only at `:app:spotlessKotlinCheck` because of formatting violations in `app/src/main/java/com/copynote/app/update/UpdateChecker.kt` and `app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt`; this review does not claim a clean build without a fresh rerun.

| ID | Severity | Location | Impact | Recommended fix | Evidence | Status |
| --- | --- | --- | --- | --- | --- | --- |
| INF-1 | LOW | `app/build.gradle.kts`, `README.md`, `docs/releasing.md` | The documented updater manifest override path is wired only through Gradle property defaults and docs, so release/debug behavior depends on consistent manual invocation and can drift between environments. | Keep the current wiring, but add a small config test or release-task assertion that verifies `BuildConfig.RELEASE_MANIFEST_URL` matches the expected branch/default for debug vs. stable release. | `app/build.gradle.kts` sets the default manifest to `main` and debug to `dev`; `README.md` and `docs/releasing.md` document the split. No automated check was found for the branch-specific URL contract. | recommended |
| INF-2 | LOW | `app/src/main/AndroidManifest.xml`, `app/src/main/res/xml/backup_rules.xml`, `app/src/main/res/xml/data_extraction_rules.xml`, `README.md`, `SECURITY.md` | Backup/restore boundaries are intentionally disabled for the encrypted store, but there is no single canonical source of truth; a manifest or XML edit could silently diverge from the policy described in docs. | Add or keep a dedicated regression test that asserts `allowBackup=false` and the encrypted database/key preferences remain excluded in both legacy backup rules and modern data extraction rules. | Manifest disables backup, and both XML files exclude `accounts.db` and `encrypted_account_database.xml`; the androidTest suite already checks these boundaries, which is good, but the docs also rely on this behavior for recovery claims. | accepted-risk |
| INF-3 | MEDIUM | `.github/workflows/release.yml`, `.releaserc`, `.github/scripts/prepare-release.sh`, `.github/scripts/publish-release-json.sh`, `app-release.json` | Release automation is split across semantic-release, shell scripts, and manifest JSON. That makes the publishing pipeline operationally fragile if any one step changes asset names or branch assumptions without a corresponding contract update. | Introduce a lightweight release-contract check (for example, a Node-based JSON/schema validation or a shell smoke test in CI) that verifies the APK name, signature URL, and required release metadata fields before publish. | The workflow drives semantic-release; `prepare-release.sh` rewrites `app-release.json` and signs the APK; `publish-release-json.sh` waits for the APK/signature URLs and pushes the JSON. The manifest shape is documented, but there is no dedicated validation step in the workflow. | recommended |
| INF-4 | LOW | `gradle/libs.versions.toml`, `app/build.gradle.kts`, `docs/releasing.md` | The release toolchain depends on SQLCipher and a high Java/Kotlin target, but the dependency/wiring rationale is only documented informally. Future infra edits could accidentally drop the encrypted-storage requirements or ABI-heavy release assumptions. | Preserve the explicit dependency comments and add a short dependency note in the build docs or a build-time assertion if the encrypted-store stack is considered non-negotiable. | `libs.versions.toml` pins `sqlcipher`; `app/build.gradle.kts` includes `implementation(libs.sqlcipher)`; `docs/releasing.md` explains the APK size is dominated by SQLCipher native libraries and should not be removed for size reasons. | accepted-risk |
| INF-5 | LOW | `docs/README.md`, `README.md`, `SECURITY.md` | Canonical operational docs are split across three entry points, which can lead to inconsistent guidance on release, recovery, and security boundaries if one doc is updated without the others. | Keep the current structure but link any future release- or storage-boundary changes through the top-level README and security policy together. | `docs/README.md` points readers to `docs/releasing.md`; `README.md` covers storage/recovery; `SECURITY.md` covers the local data boundary. The content is coherent, but it is distributed. | accepted-risk |

FILE_WRITTEN: .agents/plans/2026-08-15-copy-note-sequential-code-review-04-infra-fit.md