### Task 1: Add a regression test for navigation interrupted by pin mutation

**Files:**
- Modify: `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt`
- Use: existing repository doubles near `PagedAccountRepository` and deferred page repositories in the same test file

**Interfaces:**
- Consumes: `EntryListViewModel.openEntry(String)`, `EntryListViewModel.togglePin(String)`, `EntryListViewModel.visibleEntries`, and `EntryListViewModel.page`.
- Produces: A deterministic regression test proving that an in-flight off-window open cannot cause a later pin refresh to reset or replace the loaded range.

- [ ] **Step 1: Add a deferred repository scenario with an ordered list larger than `PAGE_SIZE`.**

  Seed entries whose loaded window is not the first page, pin the target account outside that window, and block the repository page call used by `openEntry()`. Expose latches or deferred signals for page-started, release-page, and refresh-page events, following the existing deferred repository test patterns.

- [ ] **Step 2: Write the failing behavior test.**

  The test should:

  ```kotlin
  viewModel.loadNextPage()
  val loadedIds = viewModel.visibleEntries.map(Entry::id)

  viewModel.openEntry(targetId)
  awaitTargetLookupStarted()

  viewModel.togglePin(visibleId)
  releaseTargetLookup()
  awaitMutationRefresh()

  assertEquals(loadedIds, viewModel.visibleEntries.map(Entry::id))
  assertEquals(loadedIds.size, viewModel.visibleEntries.size)
  assertFalse(viewModel.page.value.isLoading)
  ```

  Assert that the current bounded rows and ordering survive the mutation, and that the stale open result does not replace them afterward.

- [ ] **Step 3: Run only the new focused JVM test and confirm it fails for the current implementation.**

  Run:

  ```bash
  ./gradlew :app:testDebugUnitTest --tests com.copynote.app.ui.EntryListViewModelTest.<new_test_name>
  ```

  Expected before implementation: the loaded window is reset or the stale navigation result wins.

- [ ] **Step 4: Commit the regression test.**

  ```bash
  git add app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt
  git commit -m "test: cover quick access mutation race"
  ```

