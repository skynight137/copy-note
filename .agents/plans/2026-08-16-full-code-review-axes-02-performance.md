---
id: 2026-08-16-full-code-review-axes-02-performance
name: full-code-review-axes — Review performance and hot paths
kind: plan
status: done
---

## Scope
Review performance and hot paths across database queries/indexing, import/export, codec work, ViewModel flows, Compose recomposition and list rendering, updater downloads/hash verification, Gradle tasks, release scripts, and test execution. I read the prior review plans first, then verified each claim against the current source and canonical docs. No application source, build configuration, release metadata, documentation, memory, or tests were edited.

## Prior-plan claim verification

- The correctness plan’s major performance-adjacent claims remain current in the tree: `EntryListScreen.kt` still debounces search in composition and still uses a one-shot prefetch collector; `EntryListViewModel.kt` still keeps dual page/entry state; the updater still uses bounded download and hash verification; and the release docs still describe a same-origin updater contract. I verified those locations directly below.
- The context-reconciliation plan’s environment/tooling claims are still accurate: `.bin/env.sh` is present, `.replit` still names `Setup Project`, and the documented Gradle verification command remains `source .bin/env.sh && ./gradlew check :app:assembleDebug`.
- The saved memory note about Compose account-list performance still matches the code’s intent, but the current implementation only partially follows it because the prefetch effect is one-shot rather than a continuous threshold stream.
- The Gradle resource-pressure memory remains relevant for verification strategy, but I did not run Gradle in this review pass.

## Findings

### Required
- `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt:149-160` performs search debouncing with `delay()` inside a `LaunchedEffect`. The cost is not huge, but every keystroke starts a new coroutine and the debounce logic is duplicated at the UI layer instead of being shared as a flow operator. This creates avoidable cancellation churn on every edit and makes the hot path harder to reason about. Structural remedy: move search debouncing into the ViewModel flow pipeline so the UI only emits intent.
- `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt:169-182` still uses `snapshotFlow { ... }.distinctUntilChanged().filter { it }.take(1)` for pagination prefetch. Because the collector exits after the first threshold crossing, later scrolls do not emit further prefetch requests unless the effect restarts for unrelated state changes. That is both a functional stall risk and a performance anti-pattern: deeper scrolling can trigger extra recompositions without actually advancing data fetches. Replace the one-shot collection with a continuously observed derived state or a long-lived collector that can emit on each boundary crossing.
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:579-611` and `620-657` import data by first materializing `imported` into memory, then for legacy snapshot handling materializing `legacyImported = imported.toList()`. For large backups this duplicates the full import payload in memory and forces a second traversal before write. The effect is bounded by user-selected files, but the duplicate collection is unnecessary. Prefer a single immutable snapshot at the repository boundary or a streamed persistence path that does not require both `Sequence` and `List` copies.
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:743-764`, `766-787`, and `789-790` rebuild `_pinnedEntries` repeatedly with full-list filters and sorts on every page load or mutation. With the current `PINNED_LIMIT = 200` this is acceptable, but it is still an O(n log n) rewrite on each change and duplicates the ordering work already performed by the repository/database. Structural remedy: derive the pinned list from a single source of truth or update only the changed row instead of re-sorting the entire list.
- `app/src/main/java/com/copynote/app/data/AccountDatabase.kt:93-113`, `116-128`, `164-165`, and `240-263` rely on `COUNT(*)` and `LIMIT/OFFSET` paging over the indexed `user_normalized, id` order. The indexes are present, so the current query shape is viable, but the architecture still pays repeated offset scans when users jump deep into the list. The risk is workload growth, not an immediate regression. If very large datasets become a target again, keyset pagination would remove the repeated offset work.
- `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt:164-191`, `194-219`, and `221-259` read the full backup or export stream into memory only where required, but `previewImport()` and `importFrom()` both parse the entire selected document before any write begins. This is expected for validation, yet it means very large backups are fully buffered and parsed twice during preview-then-confirm flows. Consider a single parse result reused between preview and import to avoid re-reading the same file.
- `app/src/main/java/com/copynote/app/data/YamlCodec.kt:32-41`, `43-133`, `135-188` and `app/src/main/java/com/copynote/app/data/CsvCodec.kt:32-41`, `43-167`, `178-267` each parse the full document into row objects before producing entries, and their `decode()` helpers collapse failures to `emptyList()`. The parsing cost is acceptable for backup files, but the empty-list fallback is an unnecessary extra branch that can hide malformed input from callers and encourage retry loops with the same bad payload. Prefer one failure-returning path and keep the one-pass preview/validation result reusable for import.
- `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:151-188` downloads the APK to a temp file, computes the digest, then renames it. That is the correct security sequence, but all local download/hash/move failures collapse into `DownloadFailure("The update could not be downloaded.")`, which encourages repeated retries even when the cache directory or filesystem is the actual issue. The hot path is already bounded by `MAX_APK_BYTES = 100 MB`, so the remaining optimization opportunity is diagnostic: surface the local failure class so callers can avoid blind retries.
- `.github/scripts/prepare-release.sh:28-30` stops the Gradle daemon and then always runs a full release assemble. That is a heavy release-path build step, and in a constrained workspace it increases wall-clock time and memory pressure relative to the documented debug verification gate. The script is correct for release publication, but it should be treated as a costly path; avoid invoking it for non-release validation.

### Optional / Consider
- `app/src/main/java/com/copynote/app/data/AccountDatabase.kt:77-84` migrates legacy YAML inside a single transaction. That is structurally sound, but it still performs `count(database)`, `readLegacy()`, row inserts, and metadata writes in one critical section. The work is bounded to first-open migration, so this is not a live hot-path issue, but if migration files get large the open path will remain blocked until the whole copy completes.
- `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt:297-316` uses `LazyColumn` with stable keys and content type, which is the correct choice for the main list. The remaining cost is from upstream data recomputation, not the list container itself.
- `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt:590-606` also uses a nested `LazyColumn` for the pinned panel with stable keys. It is fine at the current `PINNED_LIMIT`, but the panel still re-renders all pinned rows when the sorted list is rebuilt.
- `app/src/main/java/com/copynote/app/update/HttpUrlConnectionTransport` in `UpdateChecker.kt:245-312` already bounds redirects to five hops and rejects cross-origin redirects, so the network path is not open-ended. Keep that baseline if transport logic changes.
- `app/src/test/java/com/copynote/app/ui/EntryListPerformancePolicyTest.kt` and `app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt` remain the main guards for the prefetch and update hot paths. They are useful, but the current review did not execute them.

### Nit
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:843-869` builds debug log strings with several transient allocations, but the buffer is capped at 200 entries and only used for export. This is acceptable; just note it is not a production hot path.
- `app/src/main/java/com/copynote/app/data/PlainTextFileStore.kt` was mentioned in prior material, but it is not part of the current source tree. The stale reference should be ignored in future performance reviews.

### FYI
- I did not run Gradle, npm, or app workflows per the delegated review-only scope.
- The repository’s current performance strategy is still mostly aligned with the saved memory: Compose virtualizes the main list, repository pages are bounded, and update downloads are size-limited. The main remaining hot-path concern is the one-shot pagination collector and the duplicate import data materialization.
- `docs/releasing.md:138-181` still quantifies release APK size; that is documentation, not a live performance regression.

## Verification
- Read the assigned prior plans and the relevant durable-memory topics before inspecting source.
- Cross-checked the main data path in `AccountDatabase.kt`, `SQLiteAccountRepository.kt`, `YamlCodec.kt`, and `CsvCodec.kt`.
- Cross-checked state/recomposition hot paths in `EntryListViewModel.kt` and `EntryListScreen.kt`.
- Cross-checked updater behavior in `UpdateChecker.kt` and release-path script cost in `.github/scripts/prepare-release.sh`.
- Cross-checked the repository’s current performance policy against `compose-account-list-performance.md` and the release verification guidance.

## Remaining risks
- Large import files still require full parsing and can duplicate memory during preview-plus-confirm or legacy snapshot handling.
- Pagination is still sensitive to UI-effect lifecycle; if the effect does not restart, users can observe stalled deeper scrolling.
- Release verification remains expensive by design; in low-memory environments the main risk is daemon loss or long wall-clock time, not a source defect.

FILE_WRITTEN: .agents/plans/2026-08-16-full-code-review-axes-02-performance.md
