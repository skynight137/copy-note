---
id: 2026-08-16-full-code-review-axes-03-scalability
name: full-code-review-axes — Review scalability under growth and concurrency
kind: plan
status: done
---

## Scope
Review current behavior as entry/account counts, backup sizes, simultaneous operations, repeated searches, update artifacts, and test/build workloads grow. Focused on pagination/page bounds, indexes, memory retention, flow backpressure, cancellation, concurrent repository access, database locks, large-file handling, and operational limits. Reviewed the addyosmani-style code review axis for scalability/concurrency only; no source changes were made.

## Evidence and conclusions

### Critical
- **Large backup import/export currently materializes entire files in memory before validation or write.** `SQLiteAccountRepository.importFrom()` and `previewImport()` both call `reader.readText()` before decoding, and `EntryStore.importFrom()` / `previewImport()` do the same for document-backed imports. This means backup size growth is bounded by available heap, not by streaming. The YAML and CSV codecs themselves are also text-first (`YamlCodec.decodePreview(text)`, `CsvCodec.decodePreview(text)`), so large backups can trigger OOM or long GC pauses before any validation feedback. Evidence: `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt:164-201`, `app/src/main/java/com/copynote/app/data/EntryStore.kt:64-88`, `app/src/main/java/com/copynote/app/data/YamlCodec.kt:32-133`, `app/src/main/java/com/copynote/app/data/CsvCodec.kt:32-166`.
- **Database migration/copy paths also scale linearly in a single transaction with full-row iteration and no chunking.** `AccountDatabase.migratePlaintextDatabase()` copies every row into a temporary encrypted DB inside one transaction, then verifies by reopening and recounting. For very large legacy databases, this prolongs lock holding and makes migration failures expensive to retry. Evidence: `app/src/main/java/com/copynote/app/data/AccountDatabase.kt:385-530`.

### Required
- **Search paging is bounded by a fixed page size, but there is no explicit guard against pathological offsets or repeated page churn.** The repository uses `LIMIT ? OFFSET ?` and prefix selection on `user_normalized`, which is good for growth, but `page()` accepts any non-negative offset and the ViewModel can keep requesting new pages as the user scrolls. Very large offsets will still force the database to walk past skipped rows, so latency grows with deep navigation even though page size stays fixed. Evidence: `SQLiteAccountRepository.page()` and `AccountDatabase.queryEntries()` at `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt:56-70` and `app/src/main/java/com/copynote/app/data/AccountDatabase.kt:240-263`. The memory note about the account-list performance policy is validated here: the UI caps rendered rows at `MAX_RENDERED_ROWS = 1000`, which prevents unbounded Compose retention, but it does not eliminate backend offset cost (`EntryListViewModel.kt:268-275`, `696-739`).
- **The in-memory fallback repository has a hard 10,000-entry ceiling and uses O(n log n) filtering/sorting per page request.** `LegacyAccountRepository.currentEntries()` loads the full store into a mutable list, `page()` re-sorts the whole list for every search, and `openWindow()` derives its window by paging the entire collection. This is a deliberate fallback limit, but it becomes a performance cliff near the cap and a hard failure past it. Evidence: `app/src/main/java/com/copynote/app/data/LegacyAccountRepository.kt:14-57`, `133-153`; test confirmation at `app/src/test/java/com/copynote/app/data/AccountRepositoryTest.kt:82-115`.
- **Import preview selection and summary calculations re-scan the full preview repeatedly.** `ImportPreviewModel.selectedEntries`, `summary`, `selectOnly()`, `toggleImportRow()`, and `selectAllImportRows()` repeatedly iterate `rows` with `any`, `filter`, and `count`, so large previews incur quadratic-style churn during repeated selection changes. This is acceptable for small imports but degrades with backup size growth and repeated toggling. Evidence: `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:127-178`, `549-569`.
- **Concurrent mutation serialization is correct but coarse.** The ViewModel serializes persistence with `mutationMutex`, and the test suite confirms concurrent writes do not overlap (`rapid mutations serialize writes...`). However, `persistMutation()` launches a coroutine for every mutation without explicit cancellation of superseded save jobs, so bursts still queue work and can lag UI feedback when users spam edits or pin toggles. Evidence: `EntryListViewModel.kt:793-807`; test at `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt:720-748`.
- **Page load cancellation is partial: the previous page job is canceled, but the repository call is not intrinsically cancellable.** `requestPage()` cancels the prior `pageJob`, yet repository/database work is synchronous, so cancellation only takes effect when the coroutine resumes. That limits responsiveness under repeated searches or rapid pagination, especially with large offsets or slow I/O. Evidence: `EntryListViewModel.kt:696-739` and repository/database sync calls in `SQLiteAccountRepository.kt:56-70`.
- **Update artifact handling is size-bounded but still copies the full APK to disk before success/failure resolution.** `UpdateChecker.downloadAndVerify()` streams to a `.part` file and enforces a 100 MiB ceiling, which is good, but every check still duplicates the payload on disk until digest verification succeeds, and failures only clean up after the transfer completes. Very large artifacts near the limit will consume significant cache space and time, and repeated retries can churn the cache directory. Evidence: `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:137-189`, `238-241`.

### Optional/Consider
- **Pinned-entry refresh currently re-sorts the pinned list in memory on each mutation.** The sorted pinned list is small by policy (`PINNED_LIMIT = 200`), so this is likely acceptable, but it still creates repeated allocations on every pin/copy/update. Evidence: `EntryListViewModel.kt:763-786`.
- **`countMatches()` and `countBefore()` issue separate count queries alongside the page/window fetch.** That is correct for accurate paging, but it doubles read work on every search/open operation. On large datasets the extra count may become noticeable, especially when combined with repeated search input. Evidence: `AccountDatabase.kt:87-162`.
- **The current index set is minimal but appropriate for the access pattern.** `entries_user_normalized` and `entries_order` support prefix search and stable ordering, but there is no dedicated index for `pinned = 1` or `last_used_at`, so pinned and recency queries can still scan the main table. If pinned volume grows materially, a partial or composite index could reduce load. Evidence: `AccountDatabase.kt:35-54`, `116-129`, `167-200`.
- **Debug-log retention is bounded to 200 events, which prevents unbounded memory growth.** That is good, though `recordDebug()` still constructs strings eagerly for each event. Evidence: `EntryListViewModel.kt:268-275`, `843-879`.

### Nit
- **`LegacyAccountRepository` is still the pessimistic growth fallback even though the encrypted SQLCipher path is now the primary store.** This is not wrong, but the 10k cap is easy to misread as a global product limit; it is only the legacy fallback path. Evidence: `LegacyAccountRepository.kt:133-153`.

### FYI
- **The Compose rendering side already has a growth guard, but the real limit is still backend and codec behavior.** The ViewModel trims rendered rows to 1,000 (`MAX_RENDERED_ROWS`) and the UI prefetch policy waits until near the end of a page. That helps visible-list growth, but it does not protect backup import/export or synchronous database scans. Evidence: `EntryListViewModel.kt:268-275`, `696-739`, `app/src/main/java/com/copynote/app/ui/EntryListPerformancePolicy.kt:10-26`.
- **Current tests cover some concurrency and growth behavior, but not the largest failure modes.** Existing tests validate paging retention across 800 accounts, serialization of rapid mutations, and the legacy 10,000-entry ceiling, but there are no dedicated tests for multi-megabyte backup imports, cancellation under repeated search input, or deep-offset pagination latency. Evidence: `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt:183-199`, `720-748`; `app/src/test/java/com/copynote/app/data/AccountRepositoryTest.kt:82-115`.

## Verification
- Read all currently relevant implementation files for storage, UI paging, import/export, and update flows.
- Read the performance policy test to validate the rendered-row cap and prefetch boundary.
- Cross-checked repository/build context in `README.md`, `replit.md`, `app/build.gradle.kts`, `settings.gradle.kts`, `gradle/libs.versions.toml`, and `.replit` to confirm the stack and current operational constraints.
- Sourced `.bin/env.sh` before inspection as requested.

## Remaining risks
- Backup handling remains the largest scalability risk because the codecs and repository import/export paths are text-buffered rather than streamed.
- Deep pagination will eventually be slower even with indexes because OFFSET-based paging is inherently O(n) in skip cost.
- The synchronous repository API limits cancellation effectiveness under repeated searches and rapid mutations.
- The review did not execute the app or benchmarks, so thresholds above are reasoned from code structure and existing tests rather than measured on-device throughput.

FILE_WRITTEN: .agents/plans/2026-08-16-full-code-review-axes-03-scalability.md
