---
id: 2026-08-14-million-account-search
name: Million-account search implementation plan
kind: plan
category: implementation
status: complete
description: Make local account lookup, paging, and bookmark navigation responsive for collections around one million accounts.
---

# Million-account Search Implementation Plan

> **For agentic workers:** Use `delegation-mode` for resumable or multi-worker execution. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Let users search account numbers or usernames, open a bookmarked account, and see nearby accounts without loading or sorting the complete collection in memory.

**Architecture:** Replace the UI's all-entries YAML snapshot with a local SQLite-backed account index. Keep YAML and CSV as explicit import/export backup formats, migrate existing `entries.yml` data once after a successful database transaction, and keep credential values out of debug logs. The ViewModel will expose bounded pages and an account window around a bookmarked row; Compose will render only those rows and request more pages as the user scrolls.

**Tech Stack:** Android API 26+, Kotlin 2.4, AndroidX ViewModel/StateFlow, Jetpack Compose Material 3, platform `SQLiteOpenHelper`/`SQLiteDatabase`, existing YAML and CSV codecs, JVM unit tests plus Android instrumentation tests for SQLite behavior.

**Spec:** This plan captures the accepted Task Panel request; product behavior and local-storage constraints are documented in `README.md` and `replit.md`.

## Global Constraints

- Support the existing Android 8.0+ minimum (`minSdk = 26`), JDK 24, Kotlin DSL, and Compose stack.
- Keep account data local and offline. Do not add a server, cloud sync, login service, or external integration.
- Preserve the existing `Entry` fields: `id`, `user`, `pass`, `pinned`, and `lastUsedAt`.
- Preserve YAML and CSV import/export as user-selected plaintext backup operations.
- Preserve password masking in the list/editor and never include account usernames or passwords in debug logs or user-facing storage errors.
- Preserve pin state and last-used state across migration, CRUD, imports, exports, and app restarts.
- Search is case-insensitive and supports account-number or username prefix lookup; an empty query returns the first page in stable, case-insensitive user order. Pinning only adds an account to Quick access and does not reorder the main list.
- Use bounded pages of 50 rows and a 25-row account window on either side of an opened bookmark; retain no more than 150 rendered rows and never materialize the full account table in Compose state.
- Every task ends with a real test/compile command, `git diff --check`, staged diff review, and a Conventional Commit.

---

### Task 1: Add the scalable local account index

**Files:**
- Create: `app/src/main/java/com/copynote/app/data/AccountDatabase.kt`
- Create: `app/src/main/java/com/copynote/app/data/AccountRepository.kt`
- Modify: `app/src/main/java/com/copynote/app/data/EntryStore.kt`
- Modify: `app/src/main/java/com/copynote/app/data/PlainTextFileStore.kt`
- Modify: `app/src/main/java/com/copynote/app/data/YamlCodec.kt`
- Modify: `app/src/main/java/com/copynote/app/data/CsvCodec.kt`
- Modify: `app/src/main/java/com/copynote/app/data/StorageFailure.kt`
- Test: `app/src/test/java/com/copynote/app/data/AccountRepositoryTest.kt`
- Test: `app/src/androidTest/java/com/copynote/app/data/AccountDatabaseTest.kt`

**Interfaces:**
- Consumes: `Entry`, `EntryPersistence`, `LocalTextStore`, `YamlCodec`, `CsvCodec`, and `EntryStorageException` from the existing data layer.
- Produces: `AccountRepository`, used by the ViewModel in Task 2.
- `AccountRepository.page(query: String, offset: Int, limit: Int): AccountPage` returns at most `limit` rows, total matches, and `hasNext`.
- `AccountRepository.pinned(limit: Int): List<Entry>` returns pinned rows ordered by normalized user.
- `AccountRepository.openWindow(id: String, radius: Int): AccountWindow` returns the target row plus nearby rows in the same stable user order and the target index within that window.
- `AccountRepository.save(entry: Entry)`, `delete(id: String)`, `setPinned(id: String, pinned: Boolean)`, and `markUsed(id: String, timestamp: Long)` update only the affected SQLite row.
- `AccountRepository.replaceAll(entries: Sequence<Entry>)` writes a replacement dataset in batches and does not expose the complete dataset to the UI.
- `AccountRepository.export(format: FileFormat, sink: Appendable)` streams rows in order for YAML/CSV backup generation.

- [x] **Step 1: Write the failing repository contract tests**

Add tests in `AccountRepositoryTest.kt` using a fake SQL adapter or repository test double for:

```kotlin
assertEquals(
    listOf("5000", "5010"),
    repository.page(query = "50", offset = 0, limit = 50).entries.map { it.user },
)
assertTrue(repository.page(query = "50", offset = 0, limit = 1).hasNext)
assertEquals(
    "5010",
    repository.openWindow(id = "account-5010", radius = 1).entries[1].user,
)
```

Also cover stable user ordering independent of pin state, case-insensitive matching, empty results, row-level pin/last-used updates, and preservation of all `Entry` fields.

- [x] **Step 2: Run the contract tests and confirm they fail**

Run:

```bash
source .bin/env.sh
./gradlew :app:testDebugUnitTest --tests 'com.copynote.app.data.AccountRepositoryTest'
```

Expected: FAIL because `AccountRepository`, `AccountPage`, and `AccountWindow` do not exist yet.

- [x] **Step 3: Implement the SQLite schema and repository**

Create a versioned `SQLiteOpenHelper` database with an `entries` table containing:

```sql
id TEXT PRIMARY KEY NOT NULL,
user TEXT NOT NULL,
user_normalized TEXT NOT NULL,
pass TEXT NOT NULL,
pinned INTEGER NOT NULL DEFAULT 0,
last_used_at INTEGER NULL
```

Add indexes for `user_normalized` and `(user_normalized, id)`. Normalize with `lower(Locale.ROOT)`. Implement prefix search with an escaped `user_normalized LIKE :prefix || '%'`, bounded `LIMIT/OFFSET`, a count query for `totalMatches`, and stable case-insensitive user ordering independent of pin state. Implement `openWindow` by calculating the target's ordered position and querying the bounded window around it.

Keep database I/O behind `AccountRepository`; no `SQLiteDatabase` or cursor may be referenced by Compose code or tests for the ViewModel.

- [x] **Step 4: Add safe one-time migration and streaming backup support**

On first database open, if the database is empty and the legacy app-private `entries.yml` exists, parse it into a `Sequence<Entry>` and insert batches inside a transaction. Only mark migration complete after the transaction commits; leave the legacy file untouched as a recovery source. If migration fails, surface `LOCAL_READ_FAILED` or `LOCAL_WRITE_FAILED` through the existing `EntryStorageException` reasons without exposing credentials.

Update the local store and codecs with reader/appendable paths so migration and export do not build a one-million-row `List` or one giant encoded `String`. Keep the existing list-based methods for small unit-test fixtures and explicit compatibility behavior.

- [x] **Step 5: Add database instrumentation coverage**

In `AccountDatabaseTest.kt`, seed more rows than one page and verify:

- a query returns only the requested page and correct `hasNext`;
- account `5010` can be opened with neighboring accounts visible;
- pin and last-used updates survive reopening the database;
- a legacy YAML fixture migrates once without losing metadata;
- a failed migration leaves the legacy file available and reports a classified storage failure.

- [x] **Step 6: Run the repository tests and compile**

Run:

```bash
source .bin/env.sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Expected: exit 0, with all existing data tests and the new repository contract tests passing. If an Android emulator/device is available, also run:

```bash
./gradlew :app:connectedDebugAndroidTest
```

Expected: exit 0 for the SQLite instrumentation suite.

- [x] **Step 7: Review and commit the storage increment**

Run:

```bash
git diff --check
git diff -- app/src/main/java/com/copynote/app/data app/src/test/java/com/copynote/app/data app/src/androidTest
git status --short
git add app/src/main/java/com/copynote/app/data app/src/test/java/com/copynote/app/data app/src/androidTest
git diff --cached --check
git diff --cached
git commit -m "feat: add scalable local account index"
```

Record the commit hash and test results before starting Task 2.

---

### Task 2: Move ViewModel state to bounded search pages

**Files:**
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`
- Modify: `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt`

**Interfaces:**
- Consumes: `AccountRepository.page`, `pinned`, `openWindow`, and row-level mutation methods from Task 1.
- Produces: `query: StateFlow<String>`, `page: StateFlow<AccountPageState>`, `pinnedEntries: StateFlow<List<Entry>>`, and `openEntry(id: String)` for `EntryListScreen`.
- `AccountPageState` contains `rows: List<Entry>`, `query: String`, `offset: Int`, `totalMatches: Int`, `hasNext: Boolean`, `isLoading: Boolean`, `openedId: String?`, `openedIndex: Int?`, and a sanitized `error: String?`.
- `setQuery(value: String)` resets the page offset and loads the first page; `loadNextPage()` advances one page while retaining a bounded render window only when `hasNext` is true and no request is active; `openEntry(id: String)` loads the bounded account window and marks the target index.

- [x] **Step 1: Write failing ViewModel tests**

Add tests using a fake `AccountRepository` for:

```kotlin
viewModel.setQuery("5010")
assertEquals(listOf("5010"), viewModel.page.value.rows.map { it.user })

viewModel.loadNextPage()
assertEquals(100, viewModel.page.value.rows.size)

viewModel.openEntry("account-5010")
assertEquals("account-5010", viewModel.page.value.openedId)
assertEquals(25, viewModel.page.value.openedIndex)
```

Also verify query changes discard stale results, empty results are represented without an exception, pin/copy/delete operations refresh only the affected page, and storage failures remain generic.

- [x] **Step 2: Run the focused tests and confirm they fail**

Run:

```bash
source .bin/env.sh
./gradlew :app:testDebugUnitTest --tests 'com.copynote.app.ui.EntryListViewModelTest'
```

Expected: FAIL because the paged `AccountPageState` API does not exist.

- [x] **Step 3: Implement paged ViewModel coordination**

Replace the all-entries initialization and `visibleEntries` recomputation with repository-backed page loading on the existing IO dispatcher. Use request generations or `mapLatest` so a newer query cannot be overwritten by an older database result. Preserve the existing `ValidationResult`, notice, clipboard, debug-event, import/export, and save sequencing behavior.

When `openEntry` is called, clear the query, request the repository window, retain `openedId` and `openedIndex`, and expose the rows as the current page. Refresh pinned rows after pin/delete/import changes without loading every account.

- [x] **Step 4: Run focused tests and compile**

Run:

```bash
source .bin/env.sh
./gradlew :app:testDebugUnitTest --tests 'com.copynote.app.ui.EntryListViewModelTest' :app:assembleDebug
```

Expected: exit 0 with the existing ViewModel behavior and new paging tests passing.

- [x] **Step 5: Review and commit the ViewModel increment**

Run:

```bash
git diff --check
git diff -- app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt
git status --short
git add app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt
git diff --cached --check
git diff --cached
git commit -m "feat: page account search results"
```

Record the commit hash and verification evidence before starting Task 3.

---

### Task 3: Render scalable search and bookmark navigation

**Files:**
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt`
- Modify: `app/src/main/java/com/copynote/app/ui/EntryEditorDialog.kt`
- Modify: `app/src/test/java/com/copynote/app/ui/DebugLogExportActionTest.kt`
- Test: `app/src/test/java/com/copynote/app/ui/EntryListPerformancePolicyTest.kt`
- Modify: `README.md`
- Modify: `replit.md`

**Interfaces:**
- Consumes: `AccountPageState`, `pinnedEntries`, `setQuery`, `loadNextPage`, `openEntry`, and existing clipboard/editor actions from Task 2.
- Produces: a UI that renders no more than the current bounded page, announces loading/empty/error states, loads the next page near the list end, and shows the opened account at its stable list position in context.

- [x] **Step 1: Write failing UI-contract tests**

Extend the existing UI contract tests for the exact user-visible copy:

```kotlin
assertEquals(
    "Search account number or username",
    SearchCopy.searchLabel,
)
assertEquals(
    "Pin accounts once, then tap Open, User, or Pass here.",
    QuickAccessPanel.instructions,
)
```

Add pure state-to-message tests for loading, no results, and storage failure so the Compose layer does not expose exception details.

- [x] **Step 2: Run the focused tests and confirm they fail**

Run:

```bash
source .bin/env.sh
./gradlew :app:testDebugUnitTest --tests 'com.copynote.app.ui.DebugLogExportActionTest'
```

Expected: FAIL because the new search copy and state messages do not exist.

- [x] **Step 3: Implement the paged Compose flow**

Change the search label to identify account numbers/usernames. Render the current page from `AccountPageState`, show a loading indicator while a page is requested, show a clear no-results message for a non-empty query, and show a safe retry notice for storage failures.

Use the main `LazyColumn` state to request `loadNextPage()` when the last visible row is within 10 rows of the current page end. Debounce search input before querying, and stop each prefetch collector after one request so a slow database read cannot create a request loop. Keep pinning as a Quick access action rather than a list-order mutation. Update Quick access **Open** to call `openEntry(id)` instead of calculating an index from an in-memory list. Scroll to `openedIndex` after the bounded window arrives so the target and nearby accounts remain visible. Keep **User** and **Pass** as separate explicit copy actions.

Ensure editor saves, deletes, pin toggles, imports, and backup exports remain available without forcing a full-table reload. Keep password masking and accessibility semantics on all account rows. Keep Quick access rows compact so the panel can show more pinned accounts without rendering password placeholders.

- [x] **Step 4: Update product and architecture references**

Update `README.md` to explain:

- pinning is for favorites, not for all accounts;
- searching `5010` or another account number returns a bounded result;
- **Open** shows the bookmarked account with nearby rows;
- large local collections use the indexed store while YAML/CSV remain backup formats.

Update `replit.md` storage references from the single plaintext `entries.yml` runtime store to the SQLite-backed local index plus legacy YAML migration and backup behavior. Do not claim encryption or cloud synchronization.

- [x] **Step 5: Run the complete verification gate**

Run:

```bash
source .bin/env.sh
./gradlew check :app:assembleDebug
git diff --check
```

Expected: exit 0 for formatting, unit tests, lint, compilation, and debug APK packaging. If an Android emulator/device is available, run `./gradlew :app:connectedDebugAndroidTest` and require the paged navigation flow to pass.

- [x] **Step 6: Review and commit the UI/documentation increment**

Run:

```bash
git diff --check
git diff -- app/src/main/java/com/copynote/app/ui app/src/test/java/com/copynote/app/ui README.md replit.md
git status --short
git add app/src/main/java/com/copynote/app/ui app/src/test/java/com/copynote/app/ui README.md replit.md
git diff --cached --check
git diff --cached
git commit -m "feat: scale account navigation"
```

Record the commit hash, test results, and any unavailable instrumentation result.

---

## Self-review

- **Spec coverage:** The plan covers the requested 5010-or-higher lookup, favorite/bookmark navigation, nearby-account visibility, and the one-million-account performance concern. Existing privacy and offline constraints are explicitly preserved.
- **Placeholder scan:** No `TODO`, `TBD`, “appropriate,” or undefined implementation step remains. All tasks name files, interfaces, tests, commands, and commit gates.
- **Type consistency:** `AccountPage`, `AccountWindow`, `AccountPageState`, `AccountRepository.page`, `AccountRepository.pinned`, and `AccountRepository.openWindow` are defined at the task boundaries where they are consumed or produced; `EntryListViewModel.loadNextPage` and `EntryListViewModel.openEntry` are defined as ViewModel operations in Task 2.
- **Known boundary:** The plan intentionally uses SQLite as the local indexed store and keeps YAML/CSV as backup formats; it does not attempt cloud sync, encryption, or cross-device account management.

## Reconciliation record

- The SQLite repository, legacy YAML migration, bounded ViewModel pages, bookmark
  windows, Compose `LazyColumn`, backup streaming, and documentation described
  above are present on the current `dev` branch.
- The final UI increment debounces search input for 250 ms, preserves stable
  row keys/content types, and continuously observes the near-end prefetch
  boundary while the page can advance. JVM policy tests cover the prefetch
  guard, user-facing copy, and literal caret-prefixed search behavior;
  caret-prefixed index navigation is intentionally not part of the product
  behavior.
- Verification completed with `./gradlew check :app:assembleDebug` and
  `git diff --check`. `connectedDebugAndroidTest` compiled the instrumentation
  APK but could not execute because no Android device was connected.
