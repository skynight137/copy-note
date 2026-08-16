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

**Scope:** Reconciled the original performance review against the current `dev` checkout, with emphasis on `EntryListScreen.kt`, `EntryListPerformancePolicy.kt`, `EntryListViewModel.kt`, the bounded repository paths, and the related JVM tests after commits `c9912e6` and `fc28aca`.

**Axis:** Performance

**Verification:** Re-read the complete prefetch effect, policy helper, ViewModel paging path, and focused tests; ran `source .bin/env.sh && ./gradlew check :app:assembleDebug` and the focused prefetch/ViewModel tests successfully.

| ID | Severity | Location | Impact | Recommended fix | Evidence | Status |
|---|---|---|---|---|---|---|
| PERF-1 | MEDIUM | `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt:170-181` and `app/src/main/java/com/copynote/app/ui/EntryListPerformancePolicy.kt:10-13` | The prefetch trigger previously re-evaluated raw visible indices throughout the near-end region, increasing UI-thread work during fast scrolling. | Emit the stable Boolean boundary from `snapshotFlow`, retain `distinctUntilChanged()` and one-shot collection, and preserve the existing threshold helper/tests. | Resolved by the Boolean `snapshotFlow { isWithinPrefetchBoundary(...) }` followed by `distinctUntilChanged().filter { it }.take(1)`; boundary and invalid-input tests pass. | resolved |
| PERF-2 | LOW | `app/src/main/java/com/copynote/app/data/EntryStore.kt` `exportTo(...)` and `exportDebugLog(...)` | Backup and debug-log export buffer the full payload as a single `String` before writing, which can transiently double memory use for large exports and increase latency for big logs/backups. | Stream the codec/output directly to the document writer where possible, or at least keep large export paths on a sequence/appendable pipeline instead of materializing the whole text first. | `EntryStore.exportTo()` builds `text` with `YamlCodec.encode(entries)` / `CsvCodec.encode(entries)` before writing; `exportDebugLog()` also forwards the complete log string to the document store. This is fine for small payloads but is a clear full-buffer hot path for larger backups. | recommended |
| PERF-3 | LOW | `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt` `exportTo(...)` and `exportDebugLog(...)` | The repository allocates a writer, then flushes and closes it manually on the non-happy path, which adds extra work and makes the export path less efficient than necessary for repeated large writes. | Use `use {}` for the writer lifecycle in both export methods so flush/close semantics are centralized and the hot path avoids duplicated exception-handling code. | `exportTo()` manually flushes and closes the writer in separate steps, while `exportDebugLog()` already uses `use`. The difference is small, but the export path is still doing unnecessary bookkeeping on a potentially large backup write. | optional |

No additional performance findings were identified for the reviewed scope.

FILE_WRITTEN: .agents/plans/2026-08-15-copy-note-sequential-code-review-02-performance.md
