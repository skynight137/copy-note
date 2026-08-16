---
id: 2026-08-15-copy-note-sequential-code-review-08-observability
name: 2026-08-15-copy-note-sequential-code-review — Observability findings
kind: plan
category: review
status: done
reusable: false
description: Findings from the Observability review.
tags: [code-review, 08-observability]
---

**Scope:** Reviewed `replit.md`, `README.md`, `CONTRIBUTING.md`, `docs/releasing.md`, `.releaserc`, `gradle/libs.versions.toml`, `app/build.gradle.kts`, `.bin/env.sh`, `app-release.json`, `SECURITY.md`, the relevant implementation plans under `.agents/plans/`, memory guidance available in the repository, and the complete current source/test tree under `app/src/main/java/com/copynote/app/**` and `app/src/test/java/com/copynote/app/**`. Focused on logs, metrics, traces, alerts, diagnostics, and failure visibility.

**Axis:** Observability

**Verification:** Performed static review only. Used `find`, `rg`, and `sed`/file reads to inspect the requested docs, configuration, implementation plans, and all app source/tests relevant to observability (`EntryListViewModel`, `EntryStore`, `AccountRepository`, `SQLiteAccountRepository`, `PlainTextFileStore`, `StorageFailure`, `EntryListScreen`, `UpdateChecker`, and associated tests). I did not run Gradle, emulator, or app workflows in this review pass, so no runtime verification, build verification, or log capture was performed.

| ID | Severity | Location | Impact | Recommended fix | Evidence | Status |
|---|---|---|---|---|---|---|
| OBS-01 | LOW | `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:675-894` | The app has a credential-free debug log export path, but the snapshot is strictly local and event-only. There are no structured metrics, counters, or trace spans for storage, import/export, update checks, or recovery flows, so operational visibility depends entirely on manual log export and UI notices. That makes repeated or fleet-wide failures harder to detect and trend. | Add lightweight structured telemetry hooks for key user-visible failure/success paths (storage save/load, import/export, update check/download/install), while keeping payloads sanitized and opt-in if any external reporting is introduced. Preserve the existing local debug export as a fallback. | `recordDebug()` stores capped in-memory strings, `debugSnapshot()` is only surfaced through `exportDebugLog()`, and the codebase contains no metric, tracing, or alerting integration. Tests only assert local debug-log contents, not any export/aggregation behavior. | recommended |
| OBS-02 | LOW | `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:479-526` and `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt:180-240` | Update checking and downloading surface only generic UI messages such as “The update could not be checked” or “The update could not be downloaded.” Those messages protect users, but they do not preserve a durable reason code in the user-facing failure channel, so support can lose the distinction between metadata, network, integrity, and install failures unless the manual debug log is exported after the fact. | Include sanitized, stable failure codes in `UpdateUiState.Failure` and the snackbar/notice path, then map them to friendly copy in the UI. Keep sensitive exception details out of the UI, but preserve enough classification for diagnosis. | `checkForUpdates()` and `downloadUpdate()` collapse multiple exception types into generic notices, and the UI presents only the human message; the richer cause classification is only available indirectly through the manual debug log. | recommended |
| OBS-03 | LOW | `app/src/main/java/com/copynote/app/data/EntryStore.kt:53-114` and `app/src/main/java/com/copynote/app/data/PlainTextFileStore.kt:12-40` | Local storage import/export failures are translated into `EntryStorageException`, but the persistence layer does not emit any persistent diagnostic record beyond the caller’s in-memory debug log. If the process dies before a user exports the log, the exact failure context is lost, which weakens post-incident diagnosis for local storage problems. | Record sanitized structured failure metadata at the persistence boundary or expose a stable diagnostic event sink that survives process death, while continuing to avoid entry contents, passwords, or raw paths. | `EntryStore` and `PlainTextFileStore` catch IO errors and rethrow `EntryStorageException`; the only downstream classification is in `EntryListViewModel.recordDebug()`, which is in-memory only and capped at `MAX_DEBUG_EVENTS`. | optional |

No additional observability findings were identified for the reviewed scope.

FILE_WRITTEN: .agents/plans/2026-08-15-copy-note-sequential-code-review-08-observability.md
