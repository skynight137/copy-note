---
id: 2026-08-16-full-code-review-axes-09-maintainability
name: full-code-review-axes — Review maintainability and architecture quality
kind: plan
status: done
---

## Scope
Review maintainability and architecture quality only. I inspected the current repository guidance in `replit.md`, `README.md`, `.bin/env.sh`, the earlier review results `00` through `08`, the addyosmani code-review guidance, and the live source files that define the model → data → ViewModel → Compose path. No application source, build configuration, release metadata, documentation, memory, or tests were edited.

## Controls already present
- `replit.md:122-167` explicitly states that `EntryListViewModel` owns state/side effects, Compose renders state and emits intents, and dependencies must flow model → data → ViewModel → Compose.
- `replit.md:132-140` defines the small-interface boundary pattern for storage, clipboard, and dispatchers at Android edges.
- `AccountRepository.kt:18-47` keeps the repository contract small and pushes persistence operations behind a narrow interface.
- `Entry.kt:5-15` keeps the domain model flat and explicit; `EntryStore.kt:13-32` keeps document I/O behind a tiny `EntryPersistence`/`DocumentStore` seam.
- `EntryListScreen.kt:297-316` uses `LazyColumn` for the main list, and `EntryListPerformancePolicy.kt` already isolates rendering limits and prefetch policy from the screen body.
- Earlier review files already recorded several structural debts, so this pass checked whether they remain current before re-reporting them.

## Findings

### Required
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:579-610, 620-657, 743-790` still carries multiple compatibility branches that keep legacy and current state paths alive at the same time. `confirmImport()` preserves `_entries` for legacy callers, `importFrom()` carries a second `legacyImported` snapshot, and `applyPage()`/`updateRows()`/`replacePinnedEntry()`/`removePinnedEntry()` rebuild several derived lists from the same underlying rows. This is not just “old API support”; it is duplicated state orchestration that makes the ViewModel harder to evolve and test. The cleaner move is to delete the compatibility path once the consumers are gone, or collapse the legacy view into a single read-only adapter instead of maintaining parallel mutation logic.
- `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt:149-181` keeps search debounce and prefetch dispatch in the Compose layer, while `EntryListViewModel.kt:349-352, 696-739` already owns query/page state. That splits one interaction across two layers and leaves the screen responsible for timing policy, not just rendering and intent forwarding. The structural remedy is to move the debounce/prefetch policy into the ViewModel flow pipeline or a dedicated policy helper so the screen stops hosting control-flow logic.
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:127-178, 579-610` duplicates import-preview selection and summary computation in `ImportPreviewModel` rather than treating `BackupImportPreview` as the canonical source of truth. `selectedEntries`, `summary`, and `selectOnly()` all re-scan `rows` with their own filtering rules, so the model contains both the raw preview and a second policy layer. The simpler structure is to keep one preview model and expose the few derived values needed by the UI, or move the selection policy into `BackupImportPreview` so the UI model becomes a thin adapter.
- `app/src/main/java/com/copynote/app/data/LegacyAccountRepository.kt:21-56, 94-123` reimplements ordering, paging, windowing, pin filtering, and export traversal in pure Kotlin even though `AccountDatabase.kt:93-166, 184-263` already defines the database contract and `SQLiteAccountRepository.kt:56-259` already uses it. This is a compatibility path, but it is now a parallel repository implementation with enough logic to drift from the canonical SQL path. The structural remedy is to keep only the minimum legacy shim needed for migration/recovery, then delete the rest once the fallback is no longer required.
- `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt:56-259` and `app/src/main/java/com/copynote/app/data/AccountDatabase.kt:93-263, 385-585` split related storage logic across two large files, but the boundary is not always clean: repository methods rewrap storage errors, the database class still knows about legacy YAML migration, and both layers encode paging/export assumptions. That is workable, but the split is broad enough that a reader must hold a lot of cross-file context. The structural fix is to collapse responsibilities where possible: keep database/query logic in one place, move document import/export details into the storage boundary, and delete wrapper methods that merely forward without adding policy.
- `app/src/main/java/com/copynote/app/update/UpdateChecker.kt:137-188, 245-312` and `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt:365-401` share update-path assumptions through file names, cache directory shape, and verified-install flow, but those contracts are enforced in multiple places rather than one boundary. The current design works, yet it makes the installer path brittle to small drift. The better structure is a single updater contract object or helper that owns cache directory naming and verified APK path checks, instead of repeating those invariants in the screen and checker.

### Optional / Consider
- `app/src/main/java/com/copynote/app/data/AccountDatabase.kt:385-585` still bundles plaintext migration, copy/verify, rollback, and cleanup into one nested block. The logic is coherent, but it is hard to scan and easy to break when a new migration step is added. Consider splitting the migration flow into named phases or a tiny state machine so each branch disappears from the top-level open path.
- `app/src/main/java/com/copynote/app/data/EntryStore.kt:64-117` duplicates the same document-read and storage-error wrapping pattern for import, preview, export, and debug-log writes. That is acceptable at the current size, but a small helper for the read/write boundary would remove repeated try/catch structure without changing behavior.
- `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt:532-760` is still the largest single Compose file in the tree and mixes screen orchestration, dialog state, pinned-panel UI, row rendering, and update/import flows. The file is not yet pathological, but any new feature logic added here will be difficult to isolate. Keep future additions in smaller composables/helpers rather than extending the screen body.
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:793-869` centralizes mutation dispatch, debug logging, and failure mapping in one class. That is better than scattering the logic, but the class is now large enough that additional branching should move into focused helpers or policies instead of being inlined.
- `app/src/main/java/com/copynote/app/data/AccountRepository.kt:33-40` exposes `previewImport()` as a default method that simply calls `importFrom()` and wraps the result. That is a convenient compatibility shim, but it also makes the interface a little less explicit about the preview/import distinction. If all implementations override it anyway, the default could be removed to reduce indirection.
- `README.md:108-114` and `replit.md:122-140` describe the architecture cleanly, but they still reflect the current legacy/compatibility layering without naming it as temporary. That is fine for now, though it raises the risk that the compatibility path becomes permanent by omission.

### Nit
- `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt:47-54` uses two internal singleton objects for labels/instructions that could eventually live beside the owning feature policies, but this is a minor readability issue rather than a design flaw.
- `app/src/main/java/com/copynote/app/data/LegacyAccountRepository.kt:133-152` hard-codes the fallback ceiling in the same file as the rest of the compatibility logic. That is reasonable, but a named policy constant already does most of the work.

### FYI
- Earlier review files already identified some of the same structural themes: duplicated legacy repository behavior (`01-correctness`), dual ViewModel state (`01-correctness`), duplicate import materialization (`02-performance`), and duplicated backup-rule configuration (`04-infrastructure`). This pass confirmed the current code still carries the legacy ViewModel/repository compatibility layer, but stale claims from earlier plans about plain-text helper files or missing current paths should be ignored.
- The present code does follow the project’s stated dependency direction in the main flow: model → data → ViewModel → Compose. The maintainability concern is not a broken direction, but the amount of compatibility and policy logic that has accumulated inside the ViewModel and screen layers.
- I did not run Gradle, Android workflows, or tests, per the delegated review-only scope.

## Verification
- Read the governing architecture guidance in `replit.md`, the product and verification context in `README.md`, and the environment bootstrap in `.bin/env.sh`.
- Cross-checked all prior review result files `00` through `08` to identify which structural concerns were already established and which needed current confirmation.
- Inspected the live source in `Entry.kt`, `AccountRepository.kt`, `EntryStore.kt`, `LegacyAccountRepository.kt`, `SQLiteAccountRepository.kt`, `AccountDatabase.kt`, `EntryListViewModel.kt`, `EntryListScreen.kt`, `EntryListPerformancePolicy.kt`, `UpdateChecker.kt`, and `UpdateUiState.kt`.
- Verified file-size pressure with a line-count scan; `EntryListViewModel.kt` and `EntryListScreen.kt` are both near the top of the tree and deserve continued decomposition if they grow further.

## Remaining risks
- The legacy compatibility path is still the main maintainability risk because it duplicates state and policy across the ViewModel and fallback repository.
- The Compose screen still carries timing/prefetch policy that should ideally live in the ViewModel or a dedicated policy helper.
- The updater boundary remains split across checker, screen, and file-provider assumptions; small changes there are easy to drift.
- If the legacy repository path is still needed for a short transition, it should be explicitly time-boxed so it does not become an unbounded second implementation.

FILE_WRITTEN: .agents/plans/2026-08-16-full-code-review-axes-09-maintainability.md
