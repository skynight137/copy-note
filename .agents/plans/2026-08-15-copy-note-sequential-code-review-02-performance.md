---
id: 2026-08-15-copy-note-sequential-code-review-02-performance
name: copy-note-sequential-code-review — Performance findings
kind: plan
category: review
status: done
reusable: false
description: Findings from the Performance review.
tags: [code-review, performance]
---

**Scope:** Current checkout of the Android app, with emphasis on `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt`, `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`, `app/src/main/java/com/copynote/app/data/EntryStore.kt`, `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt`, and the related performance-focused tests under `app/src/test/java/com/copynote/app/ui/EntryListPerformancePolicyTest.kt`.

**Axis:** Performance

**Verification:**
- Ran file and call-path inspection with `ls`, `find`, and `rg` to trace the list UI, paging, storage, and import/export paths.
- Inspected the relevant production and test sources with `sed`.
- Ran `source .bin/env.sh && ./gradlew check :app:assembleDebug`; it completed successfully (`BUILD SUCCESSFUL`, 60 actionable tasks).
- Ran `git diff --check` successfully and parsed `app-release.json` and `.releaserc` as valid JSON.

| ID | Severity | Location | Impact | Recommended fix | Evidence | Status |
|---|---|---|---|---|---|---|
| PERF-1 | MEDIUM | `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt` around the `snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }` / `loadNextPage()` effect | The prefetch trigger can re-evaluate on every scroll/layout change and call into the ViewModel repeatedly during fast scrolling, increasing UI-thread work and churn on the paging hot path. | Add a stricter gate in the composable effect so it only reacts when the visible index actually advances into a new threshold window, or move the prefetch trigger to a derived state tied to stable paging boundaries. | The screen reads the lazy list layout info via `snapshotFlow` and immediately maps it to `shouldPrefetchNextPage(...)`; the existing helper only checks a fixed distance threshold, so many intermediate scroll positions still flow through the pipeline before `loadNextPage()` is filtered out. The dedicated test only validates the threshold behavior, not event suppression. | required |
| PERF-2 | LOW | `app/src/main/java/com/copynote/app/data/EntryStore.kt` `exportTo(...)` and `exportDebugLog(...)` | Backup and debug-log export buffer the full payload as a single `String` before writing, which can transiently double memory use for large exports and increase latency for big logs/backups. | Stream the codec/output directly to the document writer where possible, or at least keep large export paths on a sequence/appendable pipeline instead of materializing the whole text first. | `EntryStore.exportTo()` builds `text` with `YamlCodec.encode(entries)` / `CsvCodec.encode(entries)` before writing; `exportDebugLog()` also forwards the complete log string to the document store. This is fine for small payloads but is a clear full-buffer hot path for larger backups. | recommended |
| PERF-3 | LOW | `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt` `exportTo(...)` and `exportDebugLog(...)` | The repository allocates a writer, then flushes and closes it manually on the non-happy path, which adds extra work and makes the export path less efficient than necessary for repeated large writes. | Use `use {}` for the writer lifecycle in both export methods so flush/close semantics are centralized and the hot path avoids duplicated exception-handling code. | `exportTo()` manually flushes and closes the writer in separate steps, while `exportDebugLog()` already uses `use`. The difference is small, but the export path is still doing unnecessary bookkeeping on a potentially large backup write. | optional |

No additional performance findings were identified for the reviewed scope.

FILE_WRITTEN: .agents/plans/2026-08-15-copy-note-sequential-code-review-02-performance.md
