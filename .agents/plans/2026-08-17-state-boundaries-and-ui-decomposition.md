---
id: 2026-08-17-state-boundaries-and-ui-decomposition
name: Race-safe state boundaries and UI decomposition
kind: plan
status: done
implementation_status: partial
---

# Race-Safe State Boundaries and UI Decomposition Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Keep visible state consistent with storage under concurrent reads, mutations, and update requests while making the largest UI/state files easier to test.

**Architecture:** Introduce a small repository-operation coordinator or generation token policy that makes every applied page result conditional on the current mutation generation. Deduplicate update jobs in the ViewModel. Then split the large Compose screen and ViewModel by responsibility without changing the public user flow or repository contract.

**Tech Stack:** Kotlin coroutines/StateFlow/Mutex, Jetpack Compose, JUnit 4, existing Android test setup.

**Spec:** `replit.md` sections 3-4, `.agents/memory/compose-account-list-performance.md`, and `.agents/plans/2026-08-16-full-code-review-axes-01-correctness.md`.

## Global Constraints

- Keep `LazyColumn`, stable keys/content types, bounded rendered rows, and guarded prefetch behavior.
- Preserve the existing ViewModel public intents until migrated callers are covered.
- Do not move domain/storage policy into composables.
- Sensitive password reveal state must clear on lifecycle/background or timeout.
- A failed mutation must not leave visible state ahead of persisted state.

---

## Current reconciliation (updated 2026-08-18)

- **Task 1 — partial:** the ViewModel tests now cover deterministic page-vs-save
  and page-vs-import races, stale next-page versus newer search, cancelled import
  previews, failed preview confirmation, and duplicate update requests using
  controlled repository/gateway fixtures. An explicit failed-older-mutation
  followed by newer-successful-mutation regression remains open.
- **Task 2 — mostly complete:** the ViewModel uses request-generation checks to
  discard stale page/open/import-preview results, a mutation mutex for repository
  writes and debug-log ordering, and a mutation sequence that invalidates reads,
  refreshes after current successful writes, and reloads after current failures.
  Duplicate update checks now share one active job. The remaining test gap is
  the failed-older/newer-success ordering case.
- **Task 3 — planned:** the SQLite repository still performs an exact match
  count for each page and has not moved to bounded lookahead or an explicit
  cached-count policy.
- **Task 4 — planned:** the large screen and ViewModel remain mostly
  responsibility-heavy files; compatibility adaptation and password reveal
  lifecycle policy remain open.

Implementation status is based on the current source tree, git history, and
fresh verification, not on the plan artifact's `status` field.

Fresh verification on 2026-08-18 passed with the repository's bounded fallback:
`:app:testDebugUnitTest --tests 'com.copynote.app.ui.EntryListViewModelTest'`,
`check`, `:app:assembleDebug`, and
`:app:compileDebugAndroidTestKotlin`, plus Spotless, shell syntax, JSON, and
`git diff --check` validation. The Android test assertion was adjusted to the
Compose test API available in the project before the final gate passed. This
does not close bounded page continuation or UI decomposition, and leaves the
explicit failed-older/newer-success regression as a test follow-on.

---

### Task 1: Add deterministic stale-read and failed-mutation tests

**Files:**
- Modify: `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt`
- Modify: `app/src/test/java/com/copynote/app/ui/EntryListPerformancePolicyTest.kt`
- Test support: existing fake repository/dispatcher types in the same test package

**Interfaces:**
- Tests expose the required behavior: a page result from before a mutation cannot overwrite post-mutation state, and failed writes reload or restore the previous snapshot.

- [ ] **Step 1: Write failing tests** for page-vs-save, page-vs-import, search-vs-prefetch, cancellation during mutation, and update-check duplicate requests. The current suite covers the implemented race cases; add the failed-older/newer-success case before closing this task.
- [x] **Step 2: Run the focused tests** and confirm current independent read jobs or update jobs can produce stale state/races.
- [x] **Step 3: Keep the tests deterministic** using controlled dispatchers and deferred repository results rather than sleeps.

### Task 2: Serialize and generation-guard state transitions

**Files:**
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`
- Modify: `app/src/main/java/com/copynote/app/data/AccountRepository.kt` only if a snapshot/result contract is required
- Test: `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt`

**Interfaces:**
- Repository reads return page data plus a stable generation or are applied only while a captured `readGeneration` still equals the current mutation generation.
- All writes, including direct imports and last-used updates, pass through one mutation coordinator.
- Update actions retain one active job and reject or coalesce duplicate requests.

- [x] **Step 1: Implement the smallest generation/coordinator seam** while preserving current paging limits and repository calls.
- [x] **Step 2: Move refresh/page application inside the same state-transition policy** and restore/reload after failed writes.
- [x] **Step 3: Add update-job cancellation/deduplication and record sanitized failure context without exposing credentials.
- [ ] **Step 4: Run the focused ViewModel/performance tests** and confirm all race cases pass. The implemented cases pass; the failed-older/newer-success ordering case remains.
- [x] **Step 5: Commit**:

```bash
git add app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt app/src/main/java/com/copynote/app/data/AccountRepository.kt app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt app/src/test/java/com/copynote/app/ui/EntryListPerformancePolicyTest.kt
git commit -m "fix(ui): guard state against stale repository results"
```

### Task 3: Remove avoidable query and derived-state work

**Files:**
- Modify: `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt`
- Modify: `app/src/main/java/com/copynote/app/data/AccountDatabase.kt`
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`
- Test: `app/src/test/java/com/copynote/app/data/AccountRepositoryTest.kt`

**Interfaces:**
- Paging exposes `hasNext` using a bounded lookahead or cached count instead of requiring `COUNT(*)` on every page.
- Pinned and retained-row updates use bounded keyed state without changing ordering semantics.

- [ ] **Step 1: Write failing query-policy tests** for page continuation, final-page detection, search, and pinned ordering.
- [ ] **Step 2: Replace exact-count-on-every-page with `limit + 1` or an explicitly cached count** and preserve the public page result shape.
- [ ] **Step 3: Memoize or index repeated derived scans** where it does not complicate the state model.
- [ ] **Step 4: Run repository and performance tests, then the global verification gate.**
- [ ] **Step 5: Commit**:

```bash
git add app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt app/src/main/java/com/copynote/app/data/AccountDatabase.kt app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt app/src/test/java/com/copynote/app/data/AccountRepositoryTest.kt
git commit -m "perf(data): bound page continuation work"
```

### Task 4: Split UI and compatibility responsibilities

**Files:**
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt`
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`
- Create: focused files under `app/src/main/java/com/copynote/app/ui/` for list rows, pinned content, import preview, update dialog, and editor/dialog state as needed
- Test: `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt`
- Test: Android Compose tests under `app/src/androidTest/`

**Interfaces:**
- The screen shell renders state and emits intents only.
- Row, pinned, import, update, and editor components receive explicit state and callbacks.
- Legacy `EntryPersistence` support moves behind a composition/data adapter so the ViewModel has one primary repository state model.

- [ ] **Step 1: Add or extend Compose smoke tests** for list rendering, pinned actions, import preview, update error state, password reveal, and accessibility labels.
- [ ] **Step 2: Extract one focused component at a time without changing behavior**, running the Compose tests after each extraction.
- [ ] **Step 3: Move password reveal state to a lifecycle-aware or time-limited policy and test that it clears.
- [ ] **Step 4: Move compatibility adaptation out of the ViewModel and delete only code with no remaining callers, after checking references with `rg`.
- [ ] **Step 5: Run the full Android/Gradle gate and inspect the diff for accidental behavior changes.
- [ ] **Step 6: Commit**:

```bash
git add app/src/main/java/com/copynote/app/ui app/src/test/java/com/copynote/app/ui app/src/androidTest
git commit -m "refactor(ui): split state and screen responsibilities"
```

## Deferred follow-ons

- Surface typed update failure categories in user-facing copy after the updater contract is stable.
- Add stress tests for 200 pinned rows and 1,000 retained rows.
- Replace direct `org.json` ownership with the version catalog after dependency policy is agreed.

FILE_WRITTEN: .agents/plans/2026-08-17-state-boundaries-and-ui-decomposition.md