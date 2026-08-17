---
id: 2026-08-17-backup-integrity-and-bounds
name: Backup integrity and bounded import contract
kind: plan
status: planned
implementation_status: partial
---

# Backup Integrity and Bounded Import Contract Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Prevent malformed or oversized YAML/CSV backups from becoming partial permanent data or exhausting app memory.

**Architecture:** Make codec parsing return explicit validated outcomes instead of silently converting failures to empty lists. Enforce byte and row ceilings at the document boundary, make legacy migration use strict decoding, and apply the same import result at preview and commit. Keep bulk writes transactional and preserve recovery material until verification succeeds.

**Tech Stack:** Kotlin, Kotlin serialization/YAML/CSV codecs already in the repository, SQLCipher SQLite repository, JUnit 4.

**Spec:** `replit.md` sections 1-3 and `.agents/plans/2026-08-16-full-code-review-axes-07-data-integrity-concurrency.md`.

## Global Constraints

- Required fields remain `user` and `pass`; malformed input is not equivalent to empty input.
- Existing valid YAML/CSV round trips and preview behavior must remain compatible.
- Do not introduce a second codec or parser architecture.
- Keep import writes inside one repository transaction.
- All new Kotlin files must end with a terminal newline and pass Spotless.

---

## Current reconciliation

The current source tree contains the first backup-hardening batch and part of
the preview/commit contract:

- **Task 1 — implemented:** YAML and CSV preview parsing now returns typed
  validation issues, distinguishes empty input from malformed input, enforces
  the 10 MiB document and 100,000-row ceilings, validates required fields and
  headers, and uses `Locale.ROOT` for CSV header matching. Focused codec tests
  cover the rejection and compatibility cases.
- **Task 2 — implemented, runtime verification blocked:** legacy migration now
  consumes an eager strict YAML result, closes the source reader before rows
  enter the transaction, and keeps the existing marker/lock/recovery ordering.
  Regression coverage is under
  `app/src/androidTest/java/com/copynote/app/data/AccountDatabaseTest.kt`;
  this environment has no connected Android device, so the instrumentation
  cases have compiled but have not executed here.
- **Task 3 — implemented:** interactive confirmation retains one validated
  `ImportPreviewModel`, and `confirmImport` commits that selected snapshot
  without reparsing. The deprecated direct-import path also builds its model
  from `previewImport` and routes the write through the same
  `commitImport`/`mutationMutex` path. Focused tests cover the direct-import
  snapshot, merge summary, selected-row behavior, and serialized writes.

Fresh verification on 2026-08-17 passed with the repository's bounded fallback:
`:app:testDebugUnitTest`, `:app:compileDebugAndroidTestKotlin`, `check`,
`:app:assembleDebug`, shell syntax checks, JSON validation, and
`git diff --check`. The first unbounded combined Gradle invocation timed out
during initial SDK/build provisioning without reporting a task failure; the
one-worker, bounded-heap retry completed successfully.

Implementation status is based on the current source and fresh verification,
not on this plan artifact's `status` field.

---

### Task 1: Lock down malformed and oversized input behavior

**Files:**
- Modify: `app/src/main/java/com/copynote/app/data/YamlCodec.kt`
- Modify: `app/src/main/java/com/copynote/app/data/CsvCodec.kt`
- Modify: `app/src/main/java/com/copynote/app/data/BackupImportPreview.kt`
- Test: `app/src/test/java/com/copynote/app/data/YamlCodecTest.kt`
- Test: `app/src/test/java/com/copynote/app/data/CsvCodecTest.kt`

**Interfaces:**
- Produces one explicit parse result that distinguishes valid rows, validation failures, empty documents, and limit failures.
- Keeps existing public encode/decode behavior only where callers already require it; callers that need error fidelity must use the explicit result.

- [x] **Step 1: Write failing tests** for truncated legacy YAML, invalid required fields, a document over the byte ceiling, a document over the row ceiling, Turkish locale CSV parsing, duplicate headers, and blank headers.
- [x] **Step 2: Run the focused codec tests** and confirm the new cases fail against the current permissive behavior.
- [x] **Step 3: Implement strict canonicalization and limits** using `Locale.ROOT`, nonblank unique headers, explicit required-column checks, and bounded reader consumption. Remove parser-path `!!` assumptions by constructing entries only after validated fields exist.
- [x] **Step 4: Run the focused codec tests** and confirm valid round trips plus all new rejection cases pass.
- [x] **Step 5: Commit**:

```bash
git add app/src/main/java/com/copynote/app/data/YamlCodec.kt app/src/main/java/com/copynote/app/data/CsvCodec.kt app/src/main/java/com/copynote/app/data/BackupImportPreview.kt app/src/test/java/com/copynote/app/data/YamlCodecTest.kt app/src/test/java/com/copynote/app/data/CsvCodecTest.kt
git commit -m "fix(backup): reject malformed and oversized imports"
```

### Task 2: Make legacy migration strict and retryable

**Files:**
- Modify: `app/src/main/java/com/copynote/app/data/AccountDatabase.kt`
- Modify: `app/src/main/java/com/copynote/app/data/YamlCodec.kt`
- Test: `app/src/androidTest/java/com/copynote/app/data/AccountDatabaseTest.kt`

**Interfaces:**
- Consumes the strict parse result from Task 1.
- Produces a migration path that writes the completion marker only after all rows and post-write verification succeed.

- [x] **Step 1: Write migration regression tests** for malformed/truncated YAML, missing required fields, a failed write followed by retry, and successful migration retaining the recovery source until verification.
- [ ] **Step 2: Run the focused migration tests**; blocked because no Android device or emulator is connected. The test APK compiles successfully.
- [x] **Step 3: Change migration orchestration** to reject invalid input before the marker is committed, preserve the source/recovery copy through verification, and retain the existing migration lock.
- [ ] **Step 4: Run migration and codec tests** together; JVM codec/repository tests, Android test compilation, lint, and debug assembly pass, while runtime migration execution remains blocked by the missing device.
- [x] **Step 5: Commit**:

```bash
git add app/src/main/java/com/copynote/app/data/AccountDatabase.kt app/src/main/java/com/copynote/app/data/YamlCodec.kt app/src/test/java/com/copynote/app/data/AccountDatabaseTest.kt
git commit -m "fix(storage): make legacy backup migration retryable"
```

### Task 3: Reconcile preview and commit with one validated import result

**Files:**
- Modify: `app/src/main/java/com/copynote/app/data/AccountRepository.kt`
- Modify: `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt`
- Modify: `app/src/main/java/com/copynote/app/data/EntryStore.kt`
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`
- Test: `app/src/test/java/com/copynote/app/data/AccountRepositoryTest.kt`
- Test: `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt`

**Interfaces:**
- Preview produces an immutable validated import snapshot with selected rows and explicit duplicate policy.
- Confirm consumes that snapshot and returns an explicit append/replace result; it must not reparse into a second list or silently apply a different duplicate rule.

- [x] **Step 1: Write failing tests** for preview/confirm reuse, duplicate policy at commit time, preserved IDs, malformed-versus-empty error mapping, and direct import serialization with another mutation.
- [x] **Step 2: Run the focused repository/ViewModel tests** and confirm the current contract allows divergence or bypasses the mutation coordinator.
- [x] **Step 3: Implement the typed import contract** and route every repository write, including direct import, through the existing mutation coordinator.
- [x] **Step 4: Run focused tests, then the global verification gate** from the roadmap.
- [x] **Step 5: Commit**:

```bash
git add app/src/main/java/com/copynote/app/data/AccountRepository.kt app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt app/src/main/java/com/copynote/app/data/EntryStore.kt app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt app/src/test/java/com/copynote/app/data/AccountRepositoryTest.kt app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt
git commit -m "refactor(backup): unify validated import commits"
```

## Deferred follow-ons

- Stream database import/export end-to-end if the current reader contract cannot keep memory bounded.
- Add a single-row affected-count result contract for `delete`, `setPinned`, and `markUsed`.
- Add an atomic SAF export strategy where the selected document provider supports replacement.

FILE_WRITTEN: .agents/plans/2026-08-17-backup-integrity-and-bounds.md