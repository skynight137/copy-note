---
id: 2026-08-15-safer-backup-recovery
name: Safer backup recovery implementation plan
kind: plan
category: implementation
status: complete
description: Add a non-mutating import preview and validation step before replacing or merging account backups.
---

# Safer Backup Recovery Implementation Plan

> **For agentic workers:** Use `delegation-mode` for resumable or multi-worker execution. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Let users inspect the consequences of a YAML or CSV backup before any local entries are replaced or merged, while keeping failed validation and persistence fully non-destructive.

**Architecture:** Decode the selected document exactly once into an immutable in-memory preview, validate required fields and supported structure, calculate counts without displaying passwords, then retain the validated entries for an explicit confirmation. The existing transactional `replaceAll` and `appendAll` methods remain the only mutation boundary.

**Tech Stack:** Kotlin, Compose Material 3, existing YAML/CSV codecs, existing `AccountRepository` and `EntryListViewModel` test seams.

**Spec:** `README.md`, `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt`, `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`

## Global Constraints

- Selecting a file must never mutate local data.
- Empty, malformed, unsupported, or structurally invalid backups must stop before replace/merge.
- Preview UI must not render passwords or write imported credentials to debug logs.
- Replace remains atomic and merge remains one transaction.
- The preview must use the already-decoded entries at confirmation time; do not reread a possibly changed document URI.

---

### Task 1: Define validated import previews

**Files:**
- Create: `app/src/main/java/com/copynote/app/data/BackupImportPreview.kt`
- Modify: `app/src/main/java/com/copynote/app/data/AccountRepository.kt`
- Modify: `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt`
- Modify: `app/src/main/java/com/copynote/app/data/LegacyAccountRepository.kt`
- Modify: `app/src/main/java/com/copynote/app/data/YamlCodec.kt`
- Modify: `app/src/main/java/com/copynote/app/data/CsvCodec.kt`
- Test: `app/src/test/java/com/copynote/app/data/YamlCodecTest.kt`
- Test: `app/src/test/java/com/copynote/app/data/CsvCodecTest.kt`

**Interfaces:**
- Consumes: A selected URI and `FileFormat`.
- Produces: `BackupImportPreview(entries, importCount, duplicateUserCount, currentCount, mergeResultCount)` plus typed validation failures.

- [x] **Step 1: Write failing codec and preview tests**

Cover valid YAML and CSV, missing required headers, malformed rows, empty files, blank user/password fields, duplicate normalized usernames in one backup, and the computed replace/merge counts. Assert that preview summaries contain counts only and never password text.

- [x] **Step 2: Run the focused tests**

Run:

```bash
./gradlew :app:testDebugUnitTest --tests 'com.copynote.app.data.YamlCodecTest' --tests 'com.copynote.app.data.CsvCodecTest'
```

Expected: FAIL for the new validation and preview behavior.

- [x] **Step 3: Implement strict, single-pass preview decoding**

Add a preview value object that owns the validated immutable `List<Entry>`. Require the YAML/CSV fields needed to construct an `Entry`, reject blank credentials and malformed values with a backup-read failure, count duplicate usernames using normalized text, and calculate the post-action row count without including password values in the summary.

- [x] **Step 4: Add repository seams**

Expose a preview/read operation that returns the immutable preview and the current total count without mutating the database. Keep existing `importFrom` implementations available only as compatibility adapters until the ViewModel uses the new operation.

- [x] **Step 5: Run the focused tests**

Run:

```bash
./gradlew :app:testDebugUnitTest --tests 'com.copynote.app.data.YamlCodecTest' --tests 'com.copynote.app.data.CsvCodecTest' --tests 'com.copynote.app.data.AccountRepositoryTest'
```

Expected: all codec and repository preview tests pass.

- [x] **Step 6: Compile, review, and commit**

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
git diff --check
git diff -- app/src/main/java/com/copynote/app/data app/src/test/java/com/copynote/app/data
git status --short
git add app/src/main/java/com/copynote/app/data app/src/test/java/com/copynote/app/data
git diff --cached --check
git diff --cached
git commit -m "feat: validate backup imports before mutation"
```

### Task 2: Add ViewModel preview and confirmation state

**Files:**
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`
- Modify: `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt`

**Interfaces:**
- Consumes: `BackupImportPreview` from Task 1.
- Produces: `importPreview` state, preview-loading/error states, `prepareImport(uri, format, merge)`, `confirmImport()`, and `cancelImport()` behavior.

- [x] **Step 1: Write failing ViewModel tests**

Cover preview success without changing visible entries, invalid backup without a save call, cancel without mutation, replace confirmation using the retained list, merge confirmation using the retained list, and persistence failure leaving the previous visible list intact.

- [x] **Step 2: Run the focused tests**

Run:

```bash
./gradlew :app:testDebugUnitTest --tests 'com.copynote.app.ui.EntryListViewModelTest'
```

Expected: FAIL until preview and confirmation state exist.

- [x] **Step 3: Implement the non-destructive state machine**

Move import work into `prepareImport`, expose only serializable summary state to the UI, retain validated entries privately, and invoke `replaceAll` or `appendAll` only from `confirmImport`. Clear retained entries after confirmation or cancellation and preserve the current page when preview validation fails.

- [x] **Step 4: Run the focused tests**

Run the same Gradle test command and expect all import preview and confirmation tests to pass.

- [x] **Step 5: Compile, review, and commit**

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
git diff --check
git diff -- app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt
git status --short
git add app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt
git diff --cached --check
git diff --cached
git commit -m "feat: stage backup imports before confirmation"
```

### Task 3: Replace immediate import with a clear preview dialog

**Files:**
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt`
- Test: `app/src/test/java/com/copynote/app/ui/DebugLogExportActionTest.kt`

**Interfaces:**
- Consumes: ViewModel preview state and confirmation methods from Task 2.
- Produces: A file-picker-to-preview-to-confirm flow for both YAML and CSV, with explicit replace/merge consequences and recovery messaging.

- [x] **Step 1: Write the failing UI contract checks**

Assert the import flow presents format selection, then a preview with entry count, duplicate count, current count, and resulting count; assert that Replace and Merge are separate explicit actions and that Cancel closes without invoking persistence.

- [x] **Step 2: Implement the Compose flow**

After file selection, request a preview instead of importing immediately. Show counts and consequences without password values, disable confirmation while validation is loading, show safe backup-read errors, and require a second explicit action for Replace or Merge.

- [x] **Step 3: Run tests and compile**

Run:

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Expected: exit 0 with no UI, lint, test, or compile errors.

- [x] **Step 4: Review and commit**

```bash
git diff --check
git diff -- app/src/main/java/com/copynote/app/ui/EntryListScreen.kt app/src/test/java/com/copynote/app/ui/DebugLogExportActionTest.kt
git status --short
git add app/src/main/java/com/copynote/app/ui/EntryListScreen.kt app/src/test/java/com/copynote/app/ui/DebugLogExportActionTest.kt
git diff --cached --check
git diff --cached
git commit -m "feat: preview backup changes before import"
```
