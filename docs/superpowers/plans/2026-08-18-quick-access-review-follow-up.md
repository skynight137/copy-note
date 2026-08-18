# Quick Access Regression Test Hardening Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the quick-access mutation-race regression test deterministic and prove that a stale off-window open cannot overwrite the refreshed bounded list.

**Architecture:** Keep the production ViewModel and Compose behavior unchanged. Improve only the test repository double and its synchronization points so the test distinguishes initial paging, the blocked quick-access lookup, and the mutation refresh without relying on elapsed timing or broad call-order assumptions.

**Tech Stack:** Kotlin, AndroidX ViewModel, Kotlin coroutines, JUnit, Gradle.

**Spec:** `README.md` under the Quick access behavior section, `.agents/memory/quick-access-navigation.md`, and the review finding that the existing deferred fixture does not expose refresh completion or explicitly prove stale-result rejection.

## Global Constraints

- Opening a pinned account clears search, preserves the ordered main list, and scrolls to the target on every Open tap.
- Pinning or unpinning must preserve the current loaded bounded window and its ordering.
- Do not change production behavior or move persistence/business logic into Compose.
- Keep the test deterministic; do not use sleeps to establish ordering.
- Add or update tests beside the layer whose behavior is being verified.

---

### Task 1: Make the deferred repository expose explicit request phases

**Files:**
- Modify: `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt:1727-1785`

**Interfaces:**
- Consumes: `AccountRepository.page`, `AccountRepository.setPinned`, and the existing `CountDownLatch` synchronization used by `EntryListViewModelTest`.
- Produces: `DeferredQuickAccessRepository.refreshFinished`, which is counted down only after the mutation refresh page has been fully constructed, plus request routing that remains explicit for the initial page, second page, target lookup, and refresh.

- [ ] **Step 1: Add a refresh-completion signal to the repository double.**

  Add a `CountDownLatch` beside `refreshStarted`:

  ```kotlin
  val refreshStarted = CountDownLatch(1)
  val refreshFinished = CountDownLatch(1)
  ```

- [ ] **Step 2: Split the mutation-refresh branch into a named local result.**

  In the `mutationInFlight && offset == 0` branch, keep `refreshStarted.countDown()` before constructing the page, construct the page in a local `refreshedPage`, count down `refreshFinished` after construction, and return `refreshedPage`:

  ```kotlin
  query.isEmpty() && mutationInFlight && offset == 0 -> {
      refreshStarted.countDown()
      val refreshedPage =
          AccountPage(
              entries = entries.sortedBy(Entry::user).take(limit),
              totalMatches = entries.size,
              offset = 0,
              hasNext = entries.size > limit,
          )
      refreshFinished.countDown()
      refreshedPage
  }
  ```

  This signal must represent the repository response being ready, not merely the refresh request having started.

- [ ] **Step 3: Keep unexpected request shapes failing loudly.**

  Preserve the existing `else -> error("unexpected page request: ...")` branch and ensure the phase guards still reject a second initial-page request, an unexpected nonzero refresh offset, or a lookup request with a non-empty query.

- [ ] **Step 4: Compile the focused test source.**

  Run:

  ```bash
  source .bin/env.sh
  ./gradlew :app:compileDebugUnitTestKotlin
  ```

  Expected: `BUILD SUCCESSFUL`.

### Task 2: Assert stale-open rejection independently of refresh timing

**Files:**
- Modify: `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt:370-437`

**Interfaces:**
- Consumes: `DeferredQuickAccessRepository.refreshFinished`, `targetLookupFinished`, `EntryListViewModel.visibleEntries`, and `EntryListViewModel.page`.
- Produces: A regression test that observes the refreshed original window before releasing the blocked stale lookup, then verifies the same state after that lookup completes.

- [ ] **Step 1: Wait for refresh completion before releasing the stale lookup.**

  After the existing `refreshStarted` assertion, add:

  ```kotlin
  assertTrue(repository.refreshFinished.await(2, TimeUnit.SECONDS))
  assertEquals(loadedIds, viewModel.visibleEntries.map(Entry::id))
  assertEquals(loadedIds.size, viewModel.visibleEntries.size)
  assertNull(viewModel.page.value.openedId)
  assertNull(viewModel.page.value.openedIndex)
  assertFalse(viewModel.page.value.isLoading)
  ```

  These assertions verify that pinning refreshed the current window rather than resetting it or showing the target before the blocked lookup is allowed to return.

- [ ] **Step 2: Release the blocked lookup and assert it cannot overwrite the refresh.**

  Keep the release and completion synchronization, then assert the same state after the stale request returns:

  ```kotlin
  repository.releaseTargetLookup.countDown()
  assertTrue(repository.targetLookupFinished.await(2, TimeUnit.SECONDS))
  assertTrue(
      eventually(2_000) {
          viewModel.visibleEntries.map(Entry::id) == loadedIds &&
              viewModel.visibleEntries.size == loadedIds.size &&
              !viewModel.page.value.isLoading &&
              viewModel.page.value.openedId == null &&
              viewModel.page.value.openedIndex == null
      }
  )
  ```

- [ ] **Step 3: Verify the regression test remains meaningful against the old refresh behavior.**

  Temporarily compare the test's expected window against the old offset-zero refresh behavior, without committing a production change. The test must fail if the mutation refresh replaces the loaded window with only the first page or if the stale open result applies after the refresh.

- [ ] **Step 4: Run the focused regression test.**

  Run:

  ```bash
  source .bin/env.sh
  ./gradlew :app:testDebugUnitTest --tests 'com.copynote.app.ui.EntryListViewModelTest.quick access open interrupted by pin mutation keeps the loaded window stable'
  ```

  Expected: `BUILD SUCCESSFUL`.

### Task 3: Run the review verification set

**Files:**
- No production files.
- Test-only verification for `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt`.

- [ ] **Step 1: Run the complete ViewModel test class.**

  ```bash
  source .bin/env.sh
  ./gradlew :app:testDebugUnitTest --tests 'com.copynote.app.ui.EntryListViewModelTest'
  ```

  Expected: `BUILD SUCCESSFUL`; any existing deprecation warnings may remain, but no test may fail.

- [ ] **Step 2: Inspect the final diff for test-only scope.**

  ```bash
  git diff --check
  git diff -- app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt
  ```

  Confirm that the change adds synchronization and assertions only, leaves production source untouched, and does not introduce sleeps or new dependencies.

- [ ] **Step 3: Commit the focused test hardening.**

  ```bash
  git add app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt
  git commit -m "test: make quick access race deterministic"
  ```