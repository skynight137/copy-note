# Prevent stale list results

## What & Why

Keep the visible account list consistent with persisted storage when users edit, import, search, prefetch, or request updates quickly. The current ViewModel now guards the save/import races and coalesces duplicate update checks; the remaining work is tracked below.

## Current reconciliation (2026-08-18)

- Completed in the current source and tests:
  - A page started during save cannot overwrite the refreshed saved state.
  - A page started during import cannot overwrite the refreshed imported state.
  - Mutation sequencing prevents an older queued mutation from refreshing over a newer mutation.
  - Failed current mutations attempt a reload before surfacing the safe storage notice.
  - Duplicate update checks share one active gateway request.
  - Existing stale-next-page/search and cancelled-import-preview regressions remain covered.
- Still open:
  - Add an explicit failed-older-mutation/newer-successful-mutation regression.
  - Replace exact-count-on-every-page behavior with bounded continuation or a documented cached-count policy.
  - Complete the remaining Compose/state responsibility split and compatibility-adapter work.
- The 2026-08-18 focused verification passed:
  `:app:testDebugUnitTest --tests 'com.copynote.app.ui.EntryListViewModelTest'`.
- The 2026-08-18 full gate also passed with bounded Gradle resources:
  `check`, `:app:assembleDebug`, and
  `:app:compileDebugAndroidTestKotlin`, together with Spotless, shell syntax,
  JSON, and `git diff --check` validation.

## Done looks like

- Page results from before a save or import cannot overwrite newer visible state.
- Search and prefetch requests cannot apply stale results after a newer query.
- Failed mutations restore or reload state so the UI does not remain ahead of storage.
- Duplicate update checks share one active request.
- Page continuation avoids an exact match count on every page while preserving `hasNext`, ordering, and bounded rendering.
- Compose/ViewModel responsibilities are separated without changing the user flow.
- JVM, Android compilation, lint, debug assembly, and diff checks pass.

## Out of scope

- Changing the backup format or import validation rules already reconciled in the backup plan.
- Adding cloud sync, remote storage, or new authentication.
- Rewriting historical review artifacts.
- Running device-only migration tests without an available Android device or emulator.

## Steps

1. Add deterministic tests for page-vs-mutation, search-vs-prefetch, cancellation, failed writes, and duplicate update requests using controlled dispatchers and deferred repository results. Page-vs-save, page-vs-import, stale-next-page/search, cancelled-preview, and duplicate-update cases are covered; the failed-older/newer-success case remains.
2. Complete the ViewModel state-transition policy so every applied read is generation-checked and every write refreshes or restores state after failure. Save/import sequencing and current-mutation recovery are implemented; the remaining edge-case regression is listed above.
3. Coalesce duplicate update requests into one active job and preserve sanitized failure reporting. **Complete.**
4. Replace exact-count-on-every-page behavior with bounded lookahead or an explicit cached-count policy, preserving the existing page result contract and ordering.
5. Extend Compose smoke coverage for list rendering, pinned actions, import preview, update errors, password reveal clearing, and accessibility labels.
6. Extract focused screen components and move compatibility adaptation behind a single data adapter without changing public ViewModel intents.
7. Run the repository verification gate, inspect the diff, and commit each independently testable slice with a focused Conventional Commit.

## Relevant files

- `.agents/plans/2026-08-17-state-boundaries-and-ui-decomposition.md`
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`
- `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt`
- `app/src/main/java/com/copynote/app/data/AccountDatabase.kt`
- `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt`
- `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt`
- `app/src/test/java/com/copynote/app/data/AccountRepositoryTest.kt`
- `app/src/androidTest/java/com/copynote/app/ui/EntryListScreenTest.kt`