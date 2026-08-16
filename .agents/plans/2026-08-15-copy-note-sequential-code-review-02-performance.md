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

**Scope:** Reviewed the repository contracts and relevant source/tests for the Copy Note checkout at HEAD 70ce56c on branch `chore/sequential-code-review`, with attention to the updater redirect fix, SQLCipher/encrypted-storage migration, backup recovery, release metadata, and performance-relevant hot paths in `app/src/main/java/com/copynote/app/**`, `app/src/test/java/com/copynote/app/**`, `app/src/androidTest/java/com/copynote/app/**`, `README.md`, `docs/releasing.md`, `.releaserc`, `app-release.json`, `.bin/env.sh`, and the sequential review plans.

**Axis:** Performance

**Verification:** Ran repository reads with `find`, `rg`, and `sed` across the referenced docs, configs, plans, and source files. I also ran `source .bin/env.sh && ./gradlew check :app:assembleDebug` and it completed successfully (`BUILD SUCCESSFUL in 25s`, `60 actionable tasks: 1 executed, 59 up-to-date`).

| ID | Severity | Location | Impact | Recommended fix | Evidence | Status |
|---|---|---|---|---|---|---|
| PERF-01 | LOW | `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:679-681` | Exporting the debug log waits for every outstanding mutation job to finish and then serializes the entire debug buffer under a mutex. On a busy screen, this can add unnecessary tail latency to an export action, especially if many short-lived jobs are queued. | Keep the current safety barrier, but bound the wait set to jobs that can actually mutate persisted state, or snapshot the debug buffer before the join if exact interleaving is not required. | `exportDebugLog()` calls `mutationJobs.toList().joinAll()` and then `debugSnapshot()`; the debug log is intentionally capped but still waits on all jobs before file I/O. | accepted-risk |
| PERF-02 | LOW | `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:718-724` | Paging appends combine the existing in-memory rows with each freshly loaded page using list concatenation and `takeLast(MAX_RENDERED_ROWS)`. That is simple and correct, but it reallocates and copies on every append, which becomes unnecessary work if users scroll through many pages. | Maintain a rolling buffer or a deque-like structure for rendered rows so appends do not repeatedly rebuild the full bounded window. | The append branch computes `(_page.value.rows + result.entries).takeLast(MAX_RENDERED_ROWS)` on every page load. | accepted-risk |
| PERF-03 | LOW | `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:861-870` | The debug ring buffer uses `removeAt(0)` when full, which shifts the entire list on each overflow. This is only on debug logging, but it is still O(n) per insertion once saturated. | Replace the list with a circular buffer or `ArrayDeque`-style structure if debug logging is expected to stay hot in stress scenarios. | `recordDebug()` trims the oldest element with `debugEvents.removeAt(0)` before appending the next message. The buffer is capped at 200 entries, so the absolute cost is bounded. | accepted-risk |
| PERF-04 | LOW | `app/src/main/java/com/copynote/app/data/AccountDatabase.kt:449-465` and `:526` | Migration verification and file replacement perform full row counts and file copies/moves to validate the encrypted-storage migration path. This is appropriate for one-time migration safety, but it is necessarily expensive for large datasets and should stay off the hot path. | Keep the migration isolated to startup/first-open only, and avoid re-running verification on subsequent launches once the migrated schema/version is committed. | The migration code explicitly checks row counts and reopen success, and file replacement falls back to copy/delete on failed rename, which is heavier than an atomic move. | accepted-risk |

No additional performance findings were identified in the reviewed scope.

FILE_WRITTEN: .agents/plans/2026-08-15-copy-note-sequential-code-review-02-performance.md
