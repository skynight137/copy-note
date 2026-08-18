# Quick Access Navigation Hardening Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make Quick Access navigation repeatable and safe while preserving the currently rendered ordered list during account loading and pin mutations.

**Architecture:** Keep navigation intent in `AccountPageState`, but treat the loaded rows as stable UI data while an off-window target is being resolved. Use the existing request-generation and `pageJob` cancellation mechanisms so pin/unpin mutations invalidate an in-flight navigation before they refresh the current bounded window. Verify both ViewModel state behavior and the actual Compose scroll effect.

**Tech Stack:** Kotlin, AndroidX `ViewModel`, Kotlin `StateFlow`, Jetpack Compose Material 3, JUnit, Compose UI tests, Gradle.

**Spec:** Product behavior in `README.md` under Quick access, durable navigation constraints in `.agents/memory/quick-access-navigation.md`, and the code-review findings for commit `2923d5e`.

## Global Constraints

- Opening a pinned account clears search, preserves the ordered main list, and scrolls to the target on every Open tap.
- Pinning or unpinning must preserve the current loaded bounded window and its ordering.
- Do not add dependencies or move persistence/business logic into Compose.
- Keep the model → data → ViewModel → Compose dependency direction.
- Add tests beside the layer whose behavior changes.
- Run only the targeted tests and checks for this change; do not rerun unrelated suites.

---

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

### Task 2: Preserve rows and cancel in-flight Quick Access resolution

**Files:**
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:365-437`
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt:758-779`
- Test: `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt`

**Interfaces:**
- Consumes: Existing `requestGeneration`, `pageJob`, `reloadAfterMutation()`, and `AccountPageState`.
- Produces: An `openEntry()` flow that keeps the existing rows visible while resolving a target and is invalidated by mutation/page cancellation.

- [ ] **Step 1: Keep the existing rows during the off-window loading state.**

  In the `currentIndex == null` branch, update navigation metadata and `isLoading`, but do not replace `currentPage.rows` with `emptyList()`. Keep the existing query-cleared state and current offset until the target page has been resolved.

- [ ] **Step 2: Store the open coroutine in `pageJob`.**

  Replace the untracked `viewModelScope.launch(dispatcher)` assignment with `pageJob = viewModelScope.launch(dispatcher)`. Preserve the existing generation check before applying every repository result. Keep `CancellationException` propagation unchanged.

- [ ] **Step 3: Preserve navigation request identity when applying a page.**

  Update `applyPage()` so it carries forward the current `openRequestId` rather than reconstructing the state with the default value. Continue clearing `openedId` and `openedIndex` explicitly for mutation refreshes.

- [ ] **Step 4: Run the focused regression test from Task 1 and the existing Quick Access ViewModel tests.**

  Run:

  ```bash
  ./gradlew :app:testDebugUnitTest --tests com.copynote.app.ui.EntryListViewModelTest
  ```

  Expected: all focused ViewModel tests pass, including repeated opens, ordered loading through a target, pinning range preservation, and the new mutation-race test.

- [ ] **Step 5: Commit the implementation.**

  ```bash
  git add app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt
  git commit -m "fix: preserve quick access list during navigation"
  ```

### Task 3: Verify the real Compose repeat-scroll behavior

**Files:**
- Modify: `app/src/androidTest/java/com/copynote/app/ui/EntryListScreenTest.kt`
- Inspect: `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt:145-163` and `:417-565`

**Interfaces:**
- Consumes: Quick Access row semantics, the `"Open"` action semantics, and `EntryListScreen` rendering.
- Produces: An instrumentation regression test that exercises the user-visible repeated Open interaction instead of only checking ViewModel counters.

- [ ] **Step 1: Extend the seeded Compose test fixture with enough ordered entries to require scrolling.**

  Render an ordered list with a pinned target outside the initially visible viewport. Keep the existing `NoopEntryPersistence` fixture and use the existing content descriptions rather than adding test-only production semantics.

- [ ] **Step 2: Add a test that opens the same Quick Access account twice.**

  The test should:

  ```kotlin
  composeTestRule.onNodeWithContentDescription("Open <target user>").performClick()
  composeTestRule.waitForIdle()
  composeTestRule.onNodeWithText("<target user>").assertIsDisplayed()

  composeTestRule.onNodeWithContentDescription("Open <target user>").performClick()
  composeTestRule.waitForIdle()
  composeTestRule.onNodeWithText("<target user>").assertIsDisplayed()
  ```

  Use the actual content-description format exposed by `PinnedEntryRow`. Assert the target remains visible after both interactions and that the main-list order is unchanged if the test fixture exposes the visible rows.

- [ ] **Step 3: Run only the focused instrumentation test.**

  Run the project’s existing targeted Android test command for `EntryListScreenTest`; do not rerun the full test suite.

- [ ] **Step 4: Commit the UI regression coverage.**

  ```bash
  git add app/src/androidTest/java/com/copynote/app/ui/EntryListScreenTest.kt
  git commit -m "test: verify repeated quick access scrolling"
  ```

### Task 4: Review and final verification

**Files:**
- Review: all files changed by Tasks 1–3
- Documentation check: `README.md` and `.agents/memory/quick-access-navigation.md`

- [ ] **Step 1: Review the final diff for scope and state transitions.**

  Confirm that:

  - Repeated opens always change the scroll trigger.
  - Search clearing does not replace the ordered rows with a small or empty window during target lookup.
  - A pin/unpin invalidates the stale lookup and refreshes the current bounded range.
  - `applyPage()` does not accidentally reintroduce default navigation identity.
  - No new dependency, secret, or unrelated release metadata is introduced.

- [ ] **Step 2: Run the targeted formatting/diff checks only.**

  ```bash
  git diff --check
  ```

- [ ] **Step 3: Perform code review against correctness, readability, architecture, security, and performance.**

  The review must explicitly record whether the mutation race and UI repeat-scroll behavior are covered, rather than treating `openRequestId` incrementing alone as sufficient.

- [ ] **Step 4: Commit only if the focused tests and review are clean.**

  ```bash
  git status --short
  git log -4 --oneline --decorate
  ```
