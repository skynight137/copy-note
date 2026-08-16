---
id: 2026-08-15-copy-note-sequential-code-review-07-data-concurrency
name: copy-note-sequential-code-review — Data integrity and concurrency findings
kind: plan
category: review
status: done
reusable: false
description: Findings from the Data integrity and concurrency review.
tags: [code-review, data-concurrency]
---

**Scope:** app/src/main/java/com/copynote/app/data, app/src/main/java/com/copynote/app/update, app/src/main/java/com/copynote/app/ui, app/src/test/java/com/copynote/app, app/src/androidTest/java/com/copynote/app, app/build.gradle.kts, build.gradle.kts, settings.gradle.kts, gradle/libs.versions.toml, app-release.json, .releaserc, package.json/package-lock.json, README.md, SECURITY.md, NOTICE, docs/, .github/, and .bin/; reviewed with emphasis on atomicity, idempotency, races, ordering, and retries.

**Axis:** Data integrity and concurrency

**Verification:** Read the relevant production code, tests, release metadata, build configuration, and repository guidance. No source changes were made. Prior known baseline noted: `source .bin/env.sh && ./gradlew check :app:assembleDebug` previously failed at `:app:spotlessKotlinCheck` due to formatting violations in `app/src/main/java/com/copynote/app/update/UpdateChecker.kt` and `app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt`; that command was not rerun in this review. `git diff --check` and release JSON/config parsing were reported as already passing in the provided baseline.

| ID | Severity | Location | Impact | Recommended fix | Evidence | Status |
| --- | --- | --- | --- | --- | --- | --- |
| DC-01 | LOW | `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:45-65` | All manifest-read failures, semantic-version parse errors, and transient network errors collapse into the same `MetadataFailure`, so callers cannot distinguish retryable transport issues from permanent metadata defects. This weakens retry ordering/diagnostics for manual update checks, though it does not corrupt data. | Split metadata parsing, version comparison, and transport errors into typed results or distinct messages; preserve the current no-update path. | `check()` wraps the entire manifest read/parse/compare block in `catch (_: Exception)` and returns `MetadataFailure("Release metadata could not be read.")` for any exception. | required |
| DC-02 | LOW | `app/src/main/java/com/copynote/app/data/AccountDatabase.kt:323-357,385-477` | Recovery during plaintext-to-encrypted migration is robust but relies on a best-effort rollback copy; if the post-move verification path is interrupted after moving the source to recovery and before cleanup, a stale recovery file can persist until the next open. That is recoverable, but it introduces extra ordering state the opener must reconcile. | Keep the recovery-file reconciliation, but add an explicit recovery-marker/cleanup test that exercises interruption between replacement and verification so the reopen path remains intentionally idempotent. | Migration moves the plaintext database to `*.plaintext-recovery`, replaces the original, verifies row count by reopening, and only then deletes recovery. On failure, it restores the recovery copy. | optional |
| DC-03 | LOW | `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt:194-218` and `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:529-617` | Import preview is non-mutating and confirmation reuses the retained preview, which is good for idempotency. However, if previewed rows are later reselected or the preview state is altered, the confirmation path uses the retained in-memory snapshot rather than re-reading storage, so the operation is intentionally isolated from later file changes. | No change required; retain the one-shot preview contract and add/keep tests asserting that confirmation does not re-read the URI and does not mutate on preview failure. | `previewImport()` reads once and returns a `BackupImportPreview`; `confirmImport()` only uses the retained `selectedEntries` and then calls `replaceAll`/`appendAll`. Existing tests already cover preview non-mutation and retained confirmation behavior. | accepted-risk |

No other data-integrity or concurrency findings were identified in the reviewed scope.

FILE_WRITTEN: .agents/plans/2026-08-15-copy-note-sequential-code-review-07-data-concurrency.md
