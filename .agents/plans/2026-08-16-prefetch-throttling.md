---
id: 2026-08-16-prefetch-throttling
name: Prefetch throttling implementation plan
kind: plan
category: performance
status: complete
implementation_status: superseded
description: Emit a stable near-end boundary state so fast scrolling does not repeatedly evaluate page-prefetch work.
---

# Keep Fast Scrolling from Triggering Duplicate Page Prefetch Work Implementation Plan

> **Current-state note:** This historical plan specified a one-shot collector.
> Remediation batch 4 superseded that lifecycle with a continuous threshold
> collector in `EntryListScreen.kt` (`2627fad`), so the current implementation
> no longer uses `take(1)`.

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the entry-list prefetch effect observe a stable threshold state so repeated intermediate scroll/layout updates do not repeatedly traverse the paging trigger path.

**Architecture:** Keep the existing `LazyColumn` and `EntryListViewModel` paging contract unchanged. Move the threshold calculation into the value emitted by `snapshotFlow`, so the flow emits a Boolean boundary state rather than every raw visible-index value; retain `distinctUntilChanged()` and `take(1)` so one effect instance requests at most one next page. Keep the pure threshold helper in `EntryListPerformancePolicy.kt` and extend its JVM tests for boundary and invalid-input behavior.

**Tech Stack:** Kotlin 2.4.10, Jetpack Compose, AndroidX `LazyListState`, Kotlin Coroutines `snapshotFlow`, JVM unit tests with JUnit 4, Gradle/Spotless verification.

**Source context:** The completed sequential code-review record that motivated this plan was removed during plan cleanup. This plan retains the Compose prefetch requirements and verification record.

## Global Constraints

- Preserve the existing `LazyColumn`; do not replace it with a non-lazy list.
- Preserve `PREFETCH_DISTANCE = 10`.
- Preserve the current page size, bounded rendered-row behavior, `hasNext`, `isLoading`, and request-generation guards.
- Do not add a paging library or a new coroutine dependency.
- Keep prefetch disabled for an empty list, while loading, or when there is no next page.
- Keep `shouldPrefetchNextPage` deterministic and JVM-testable.
- Run `source .bin/env.sh && ./gradlew check :app:assembleDebug`, `git diff --check`, and release JSON parsing before the implementation commit.

---

### Task 1: Specify the stable prefetch boundary policy

**Files:**
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListPerformancePolicy.kt`
- Test: `app/src/test/java/com/copynote/app/ui/EntryListPerformancePolicyTest.kt`

**Interfaces:**
- Consumes: `lastVisibleIndex: Int`, `rowCount: Int`, `hasNext: Boolean`, and `isLoading: Boolean`.
- Produces: the existing `internal fun shouldPrefetchNextPage(...)` plus a small pure boundary helper:

```kotlin
internal fun isWithinPrefetchBoundary(
    lastVisibleIndex: Int,
    rowCount: Int,
): Boolean =
    rowCount > 0 &&
        lastVisibleIndex >= (rowCount - PREFETCH_DISTANCE).coerceAtLeast(0)
```

`shouldPrefetchNextPage` must remain:

```kotlin
internal fun shouldPrefetchNextPage(
    lastVisibleIndex: Int,
    rowCount: Int,
    hasNext: Boolean,
    isLoading: Boolean,
): Boolean =
    hasNext &&
        !isLoading &&
        isWithinPrefetchBoundary(
            lastVisibleIndex = lastVisibleIndex,
            rowCount = rowCount,
        )
```

- [x] **Step 1: Add failing policy tests for the exact boundary**

Extend `EntryListPerformancePolicyTest` with cases covering:

```kotlin
@Test
fun `prefetch boundary changes only when threshold is crossed`() {
    assertFalse(isWithinPrefetchBoundary(lastVisibleIndex = 39, rowCount = 50))
    assertTrue(isWithinPrefetchBoundary(lastVisibleIndex = 40, rowCount = 50))
    assertTrue(isWithinPrefetchBoundary(lastVisibleIndex = 49, rowCount = 50))
}

@Test
fun `prefetch boundary rejects empty and negative positions`() {
    assertFalse(isWithinPrefetchBoundary(lastVisibleIndex = -1, rowCount = 50))
    assertFalse(isWithinPrefetchBoundary(lastVisibleIndex = 0, rowCount = 0))
}
```

Retain the existing tests for `hasNext` and `isLoading`.

- [x] **Step 2: Run the focused test and confirm it fails**

```bash
source .bin/env.sh
./gradlew :app:testDebugUnitTest --tests com.copynote.app.ui.EntryListPerformancePolicyTest
```

Expected: compilation fails because `isWithinPrefetchBoundary` does not yet exist.

- [x] **Step 3: Implement the pure boundary helper**

Extract the threshold expression from `shouldPrefetchNextPage` into `isWithinPrefetchBoundary`. Do not change the threshold value, public visibility, or existing `shouldPrefetchNextPage` behavior.

- [x] **Step 4: Run the focused test and confirm it passes**

Run the same focused Gradle command. Expected: all boundary, loading, final-page, and copy-label tests pass.

- [x] **Step 5: Commit the policy slice**

```bash
source .bin/env.sh && ./gradlew :app:spotlessKotlinCheck :app:testDebugUnitTest --tests com.copynote.app.ui.EntryListPerformancePolicyTest
git diff --check
git add app/src/main/java/com/copynote/app/ui/EntryListPerformancePolicy.kt app/src/test/java/com/copynote/app/ui/EntryListPerformancePolicyTest.kt
git commit -m "test(ui): define stable prefetch boundary"
```

Expected: the commit contains only the pure policy extraction and its tests.

### Task 2: Emit boundary state from the Compose scroll effect

**Files:**
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt`
- Test: `app/src/test/java/com/copynote/app/ui/EntryListPerformancePolicyTest.kt` if an additional policy assertion is needed

**Interfaces:**
- Consumes: `listState`, `visible.size`, `page.hasNext`, and `page.isLoading` from `EntryListScreen`.
- Produces: the same `viewModel.loadNextPage()` side effect, but with a Boolean `snapshotFlow`:

```kotlin
LaunchedEffect(listState, visible.size, page.hasNext, page.isLoading) {
    if (!page.hasNext || page.isLoading || visible.isEmpty()) return@LaunchedEffect
    snapshotFlow {
        isWithinPrefetchBoundary(
            lastVisibleIndex =
                listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1,
            rowCount = visible.size,
        )
    }
        .distinctUntilChanged()
        .filter { it }
        .take(1)
        .collect { viewModel.loadNextPage() }
}
```

- [x] **Step 1: Update the screen effect to emit only the boundary state**

Replace the raw-index flow and downstream `.map { shouldPrefetchNextPage(...) }` with the Boolean flow above. The effect keys remain unchanged so a new page or loading transition can establish a fresh one-shot prefetch observer.

- [x] **Step 2: Inspect the resulting diff for behavior preservation**

Confirm:

- the flow still stops after the first `true`;
- the effect still returns immediately when `hasNext` is false, loading is active, or `visible` is empty;
- `viewModel.loadNextPage()` remains the only side effect;
- no `LazyColumn`, item key, or row rendering code changes.

- [x] **Step 3: Run focused and related ViewModel tests**

```bash
source .bin/env.sh
./gradlew :app:testDebugUnitTest \
  --tests com.copynote.app.ui.EntryListPerformancePolicyTest \
  --tests com.copynote.app.ui.EntryListViewModelTest
```

Expected: both test classes pass. The policy tests prove exact threshold behavior; ViewModel tests prove the existing paging and generation behavior remains intact.

- [x] **Step 4: Run the full verification gate**

```bash
source .bin/env.sh && ./gradlew check :app:assembleDebug
git diff --check
node -e "for (const f of ['app-release.json','.releaserc']) { JSON.parse(require('fs').readFileSync(f, 'utf8')); console.log(f + ': valid JSON'); }"
```

Expected: Gradle reports `BUILD SUCCESSFUL`; diff check and JSON parsing exit successfully.

- [x] **Step 5: Commit the Compose prefetch change**

```bash
git add app/src/main/java/com/copynote/app/ui/EntryListScreen.kt
git commit -m "perf(ui): throttle list page prefetch evaluation"
```

### Self-review checklist

- [x] Repeated indices within the same prefetch state do not invoke the downstream filter/collector path repeatedly.
- [x] Crossing from below the threshold to the threshold still loads exactly one next page per effect instance.
- [x] Loading and `hasNext` guards remain active.
- [x] Empty and negative indices do not trigger prefetch.
- [x] The existing `LazyColumn` and bounded paging design remain unchanged.
- [x] No new dependency or UI behavior change was introduced.

## Reconciliation record

- Reconciled against the current Compose list implementation and the saved
  account-list performance memory before editing.
- Completed policy tests/helper in commit `c9912e6`.
- Completed Boolean boundary snapshot flow in commit `fc28aca`.
- Verification passed with `.bin/env.sh`, `./gradlew check :app:assembleDebug`,
  focused policy/ViewModel tests, `git diff --check`, and release JSON parsing.
