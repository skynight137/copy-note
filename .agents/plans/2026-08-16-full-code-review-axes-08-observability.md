---
id: 2026-08-16-full-code-review-axes-08-observability
name: full-code-review-axes — Review observability and failure visibility
kind: plan
status: done
---

## Scope

Reviewed observability, failure visibility, and user-facing diagnostics across the local-first app, updater, storage/migration paths, and release/build automation. Focused on whether failures are distinguishable, actionable, privacy-safe, and correlatable without exposing secrets or entry contents.

Primary evidence came from:
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`
- `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt`
- `app/src/main/java/com/copynote/app/update/UpdateChecker.kt`
- `app/src/main/java/com/copynote/app/update/UpdateUiState.kt`
- `app/src/main/java/com/copynote/app/data/StorageFailure.kt`
- `app/src/main/java/com/copynote/app/data/PlainTextFileStore.kt`
- `app/src/main/java/com/copynote/app/data/EntryStore.kt`
- `app/src/main/java/com/copynote/app/data/LegacyAccountRepository.kt`
- `app/src/main/java/com/copynote/app/data/AccountDatabase.kt`
- `.github/workflows/build_pull_request.yml`
- `.github/workflows/release.yml`
- `.github/scripts/prepare-release.sh`
- `.github/scripts/publish-release-json.sh`
- `app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt`
- `app/src/test/java/com/copynote/app/ui/DebugLogExportActionTest.kt`
- `app/src/test/java/com/copynote/app/data/EntryStoreTest.kt`
- `app/src/test/java/com/copynote/app/data/AccountRepositoryTest.kt`

## Findings

### Critical

None identified in the reviewed observability paths.

### Required

1. **Required — storage failures are classified, but the user-facing notice collapses too much context for recovery.**
   - Evidence: `EntryStorageException` carries `operation` and `reason` (`app/src/main/java/com/copynote/app/data/StorageFailure.kt:11-14`), and `EntryListViewModel.recordDebug()` preserves that classification in the in-app debug log (`EntryListViewModel.kt:844-863`). But `EntryListViewModel.storageNotice()` reduces all non-validation failures to a small fixed set of messages, and `EntryStorageException.userNotice()` maps several distinct causes to near-identical copy (`EntryListViewModel.kt:881-897`).
   - Impact: users can tell “something failed,” but not whether to retry, choose a different backup, or switch to import-backup recovery unless the specific branch happens to expose it. That weakens the recovery guidance for offline/local-first failures.
   - Remedy: keep the current privacy-safe messages, but attach a stable recovery code or short action label to each storage failure variant so the UI can distinguish load, save, backup-read, and backup-write failures without exposing entry contents.

2. **Required — update failures are distinguishable in code, but the UI state still hides the origin of most errors.**
   - Evidence: `UpdateChecker` returns `MetadataFailureKind.TRANSPORT`, `MANIFEST`, or `VERSION` (`UpdateChecker.kt:52-70, 86-133`), and `UpdateUiState.Failure` can carry that kind (`UpdateUiState.kt:16-19`). However, `EntryListViewModel.setUpdateFailure()` forwards only the message into global notice state and leaves the kind out of the visible notice path (`EntryListViewModel.kt:824-829`), while the dialog renders the same generic failure block for all update problems (`EntryListScreen.kt:456-516`).
   - Impact: transport, malformed manifest, invalid installed version, digest mismatch, and download failure are not clearly separated in the user flow, so troubleshooting the release channel versus local cache versus network is harder than it needs to be.
   - Remedy: surface the failure kind in the update dialog subtitle or supporting text and keep the message stable; this preserves privacy while making the failure boundary actionable.

3. **Required — update download/verification failures are not fully correlated across the check/download boundary.**
   - Evidence: `check()` may produce `UpdateAvailable(manifest)` and `downloadAndVerify(manifest)` later emits `DownloadFailure`, `DigestMismatch`, or `VerifiedUpdate` (`UpdateChecker.kt:86-187`). The state model preserves the manifest object (`UpdateUiState.Available`, `Downloading`, `Ready`), but the error reporting path does not include a request ID, manifest version, or digest prefix in failure messages (`EntryListViewModel.kt:503-520, 824-829`).
   - Impact: when update checks fail after a successful manifest fetch, the app cannot easily correlate the user-visible error with the specific manifest or download attempt unless one inspects the raw debug log.
   - Remedy: include a short correlation token in update state transitions and debug events, derived from manifest version + digest prefix, so the check/download/result sequence can be followed without logging URLs or release contents.

4. **Required — debug logging is privacy-safe, but its transport into release and PR workflows is not consistently asserted.**
   - Evidence: the app’s debug snapshot explicitly states that events contain no entry contents or passwords (`EntryListViewModel.kt:867-874`) and only logs event names, classification, and truncated exception chains (`EntryListViewModel.kt:844-863`). The UI offers an “Export app log” action (`EntryListScreen.kt:47, 238-244`), and tests only cover the label text, not the exported payload or the failure path of the export itself (`DebugLogExportActionTest.kt:5-15`).
   - Impact: the in-app log format is good, but there is no visible test ensuring the exported artifact remains redacted or that failures in log export are surfaced with a specific retry/help path.
   - Remedy: add tests that assert the debug snapshot redacts entry contents/passwords and that export failures map to a distinct user notice, while keeping the log export path free of secrets.

### Optional/Consider

5. **Optional/Consider — release workflow output lacks an explicit success/failure summary for artifact provenance steps.**
   - Evidence: the release job runs semantic-release and attestation (`.github/workflows/release.yml:44-75`), and the PR build job renames/upload artifacts (`.github/workflows/build_pull_request.yml:18-70`). The scripts validate repository naming and manifest consistency in places, but the workflow steps themselves do not emit a concise summary of which APK name, digest, and manifest version were published.
   - Risk: when a release run fails or publishes the wrong artifact family, the only immediate signal is step failure or raw logs; that is harder to triage across branches and retries.
   - Remedy: add a compact, non-secret release summary line that prints the published version, APK filename, and digest prefix after the artifact is finalized.

6. **Optional/Consider — storage migration diagnostics are logged only indirectly through generic exception chains.**
   - Evidence: `recordDebug()` captures exception class names and truncated messages (`EntryListViewModel.kt:844-863`), while `AccountDatabase.open()` and `LegacyAccountRepository` may throw generic `IOException`/`EntryStorageException` during migration or fallback handling (`AccountDatabase.kt`, `LegacyAccountRepository.kt:145-149`, `PlainTextFileStore.kt:18-39`).
   - Risk: migration crashes are visible, but the operator cannot tell whether the failure was legacy-file migration, recovery-file cleanup, or SQLCipher initialization without reading code or reproducing locally.
   - Remedy: tag migration-phase failures with a small stable phase identifier in the exception chain or debug event so the crash origin is obvious while remaining local-only.

### Nit

7. **Nit — the update dialog wording is generic where a more specific status label would improve clarity.**
   - Evidence: `UpdateUiState.Failure` renders “Update unavailable” for all failure kinds (`EntryListScreen.kt:456-516`).
   - Remedy: use a short suffix such as “network,” “manifest,” or “verification” in the title/supporting text; this is a readability improvement, not a behavior change.

### FYI

8. **FYI — the visible tests cover core update validation and the debug log label, but not the full observability contract.**
   - Evidence: `UpdateCheckerTest` exercises manifest HTTPS rejection, foreign-host blocking, digest checks, and redirect handling; `DebugLogExportActionTest` checks the export label; `EntryStoreTest` and `AccountRepositoryTest` cover storage behaviors. None of the visible tests assert the exact notice text for each failure family, the export payload redaction guarantees, or the update-state kind propagation into UI.
   - Suggested coverage: add unit tests for `storageNotice()`, update failure kind mapping, and debug snapshot redaction/correlation text.

## Verification

Completed source review against the current tree. I checked the app-facing state models, failure enums/messages, debug log construction, update verification flow, and the release/build workflow outputs. No code or docs were modified, and no workflow was run.

## Remaining risks

- The repository may have additional UI surfaces or helper functions outside the inspected files that already enrich failure visibility.
- Some of the generic notices may be intentional to avoid overexposing internal failure details; if so, the main remaining gap is a stable recovery code rather than more text.
- Release workflow output may already be sufficient for maintainers who inspect job logs directly, but it is not surfaced in a compact user-facing or artifact-facing summary.

FILE_WRITTEN: .agents/plans/2026-08-16-full-code-review-axes-08-observability.md
