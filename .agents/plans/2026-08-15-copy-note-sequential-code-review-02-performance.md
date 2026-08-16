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

Scope: Review of the current checkout on branch `chore/sequential-code-review`, focused on updater redirect handling, encrypted-storage migration, backup recovery flow, release metadata, and tests. No application source modifications were made.

Axis: Performance

Verification:
- Ran `git diff --check` — no whitespace or patch-format errors reported.
- Ran `source .bin/env.sh && ./gradlew check :app:assembleDebug` — build and test execution reached `:app:spotlessKotlinCheck` and failed due to formatting violations in `app/src/main/java/com/copynote/app/update/UpdateChecker.kt` and `app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt`; no performance-specific test failures were observed before that stop.
- Unavailable: deeper runtime profiling or device-level benchmarking was not performed in this review-only pass.

| ID | Severity | Location | Impact | Recommended fix | Evidence | Status |
|---|---|---|---|---|---|---|
| P-1 | LOW | `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:45-65` | `check()` always downloads and parses the full manifest on each invocation, then swallows every exception into a generic failure. For a manual-only path this is acceptable, but if UI/state triggers repeat checks it can add avoidable network latency and repeated parsing work. | Cache the last successful manifest result for the session or gate repeated checks while one is in flight; keep the existing HTTPS validation and bounded read. | The method performs a network fetch via `transport.open(manifestUrl)` and `ReleaseManifest.parse(...)` every call, with no memoization, throttling, or in-flight suppression. | optional |
| P-2 | LOW | `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:227-239` | `readBoundedText()` buffers the whole manifest into a `ByteArrayOutputStream` before parsing, which is fine for the current 64 KiB cap but still creates an extra copy and allocation burst on every update check. | Parse the manifest from the stream incrementally or keep the bounded copy but reduce churn with a reusable buffer/object pool if this path becomes frequent. | The helper accumulates all bytes into `ByteArrayOutputStream` and then converts the whole body to UTF-8 text, guaranteeing at least one full-buffer copy. | accepted-risk |
| P-3 | LOW | `app/src/main/java/com/copynote/app/data/PlainTextFileStore.kt:45-82` | File replacement performs multiple rename/copy/delete attempts and creates a `.bak` side file on every save fallback. This is robust, but on slower storage it can introduce extra I/O and temporary disk pressure during each write failure path. | Keep the current flow, but consider a direct atomic move path where supported and limit fallback copying to the minimum necessary branch. | `replaceFile()` first tries `renameTo`, then copies to `.bak`, then copies the source to target, and cleans up afterward; the fallback path is several filesystem operations deep. | accepted-risk |
| P-4 | LOW | `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt:140-146` | `mostRecentId` recomputes by scanning all `entries` on every recomposition. For large account lists this adds an O(n) pass to a hot UI path even when only unrelated state changes. | Move the derived value into the ViewModel or use a cheaper derived state keyed only on entry identity/metadata changes. | The code calls `entries.asSequence().filter { it.lastUsedAt != null }.maxByOrNull { it.lastUsedAt!! }` inside `remember(entries)`, which still traverses the full list whenever `entries` changes. | recommended |
| P-5 | LOW | `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt:154-184` | The pagination trigger uses `snapshotFlow` tied to `listState`, `visible.size`, `page.hasNext`, and `page.isLoading`. Each change restarts the flow and re-evaluates scroll state, which is slightly noisy for a scrolling list. | Narrow the keys or move prefetch detection to a single long-lived effect that reacts only to scroll changes and the next-page gate. | The effect is re-launched whenever the visible list size or loading flags change, then immediately computes `visibleItemsInfo.lastOrNull()?.index` and `shouldPrefetchNextPage(...)`. | optional |

No findings were found beyond these low-severity performance observations.

FILE_WRITTEN: /home/runner/workspace/.agents/plans/2026-08-15-copy-note-sequential-code-review-02-performance.md
