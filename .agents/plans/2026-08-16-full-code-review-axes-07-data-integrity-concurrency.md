---
id: 2026-08-16-full-code-review-axes-07-data-integrity-concurrency
name: full-code-review-axes — Review data integrity and concurrency
kind: plan
status: done
---

## Scope
Reviewed the end-to-end write/read/migration/import/export/update paths with emphasis on transaction boundaries, atomic replacement, rollback/recovery, duplicate handling, ordering, stable IDs, partial failures, idempotency, retries, cancellation, dispatcher ownership, database locking, concurrent ViewModel events, stale state, and test coverage.

## Evidence reviewed
- `app/src/main/java/com/copynote/app/data/AccountDatabase.kt`
- `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt`
- `app/src/main/java/com/copynote/app/data/EntryStore.kt`
- `app/src/main/java/com/copynote/app/data/LegacyAccountRepository.kt`
- `app/src/main/java/com/copynote/app/data/PlainTextFileStore.kt`
- `app/src/main/java/com/copynote/app/data/BackupImportPreview.kt`
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`
- `app/src/main/java/com/copynote/app/update/UpdateChecker.kt`
- `app/src/test/java/com/copynote/app/data/AccountRepositoryTest.kt`
- `app/src/test/java/com/copynote/app/data/EntryStoreTest.kt`
- `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt`
- `app/src/test/java/com/copynote/app/update/UpdateCheckerTest.kt`

## Conclusions

### Critical
1. `AccountDatabase.ensureMigrated()` is only synchronized at the method level and `SQLiteAccountRepository.ensureReady()` invokes it from every public read/write path without any stronger process-wide lock. Concurrent repository instances can still race through migration and post-migration access, especially during app start and multi-ViewModel access. The migration path mutates the on-disk database files and uses a recovery swap, so the absence of an explicit DB/file lock is a correctness risk, not just a performance concern. Evidence: `AccountDatabase.kt:70-85`, `SQLiteAccountRepository.kt:56-94, 313-330`.
2. `EntryListViewModel.importFrom()` and `confirmImport()` update in-memory state after persistence, but they do not deduplicate by stable ID before saving. On merge flows, `appendAll()` writes the imported sequence verbatim, and the ViewModel reconstructs `_entries` by concatenation in legacy mode. If the imported backup contains an existing ID, the database layer will reject or overwrite inconsistently depending on the backing implementation, while the UI state can momentarily present duplicates or stale rows. Evidence: `SQLiteAccountRepository.kt:146-162`, `LegacyAccountRepository.kt:102-110`, `EntryListViewModel.kt:579-651`.

### Required
1. `replaceFile()` performs a multi-step rename/copy sequence with a `.bak` fallback, but it never fsyncs or validates the recovered target after rollback. That makes the “atomic replacement” story weaker than the code implies: a crash between copy and rename can leave both `.tmp` and `.bak` artifacts, and a rollback path can silently restore a partially written target without a post-restore verification step. Evidence: `PlainTextFileStore.kt:26-82`.
2. `SQLiteAccountRepository.save()` deletes by ID and then inserts outside a transaction wrapper that guards both operations against intermediate failures. The `replaceAll()` and `appendAll()` paths do use a transaction, but the single-row save path can still lose the original row if insert fails after delete, which is a classic read/modify/write hazard on the primary mutation path. Evidence: `SQLiteAccountRepository.kt:96-108`.
3. `updateRow()` issues raw SQL with a dynamic column name and no explicit “row exists” check. If the target ID is missing, the method reports success and the ViewModel assumes the local state is authoritative, which can conceal drift between UI and storage after partial failures or stale selections. Evidence: `SQLiteAccountRepository.kt:291-297`, `EntryListViewModel.kt:435-462`.
4. `EntryListViewModel.confirmImport()` captures `ready.model.selectedEntries` before launching, but it relies on the old preview snapshot throughout the async job. A user can change the preview selection or dismiss the dialog while the job is queued, and the method will still persist the stale snapshot. The code intentionally uses a snapshot, but it should make the immutability boundary explicit and reject mid-flight selection changes rather than merely hoping the UI path won’t race. Evidence: `EntryListViewModel.kt:579-612`.
5. `downloadAndVerify()` removes the temporary file on digest mismatch and generic exceptions, but it does not explicitly clean up the destination on all failure paths before `Files.move(...)`. That leaves the cache directory’s final artifact lifecycle dependent on the exact exception timing; if a partial file already exists at destination, the code only deletes it on digest mismatch, not on earlier write failures. Evidence: `UpdateChecker.kt:148-188`.

### Optional / Consider
1. `LegacyAccountRepository.currentEntries()` mutates cached state and enforces the growth boundary only on access, not at construction. That is acceptable for a migration shim, but it hides the invariant behind lazy failure instead of making the upper bound explicit in the constructor or repository factory. Evidence: `LegacyAccountRepository.kt:12-19, 133-149`.
2. `BackupImportPreview` computes duplicate-user counts on the imported set only, without considering existing store contents or stable-ID collisions. That is fine for preview UX, but the merge path should document that duplicates are advisory and not enforced invariants. Evidence: `BackupImportPreview.kt:45-78`, `EntryListViewModel.kt:579-651`.
3. The ViewModel’s concurrent request guards (`requestGeneration`, `pageJob`, `mutationMutex`) are directionally correct, but they are uneven: page requests are generation-guarded, mutations are mutex-guarded, and import/export/update flows are only partially serialized. There is room to collapse this into a single explicit event queue or repository-side transaction policy instead of sprinkling concurrency rules across call sites. Evidence: `EntryListViewModel.kt:321-325, 696-769`.
4. `UpdateChecker.downloadAndVerify()` already uses a temporary `.part` file and host pinning; however, retry behavior is entirely caller-driven. If transient network failures are expected, a dedicated retry policy with backoff would be clearer than re-invoking the action manually. Evidence: `UpdateChecker.kt:137-188`.

### Nit
- `EntryListViewModel.importFrom()` has duplicate branches for `legacyImported != null` that obscure the actual invariants; extracting a single `persistImportedRows()` helper would make the sequence/collection boundary easier to reason about. Evidence: `EntryListViewModel.kt:620-651`.
- `AccountDatabase.countBefore()` and `queryPage()` depend on `user_normalized` ordering, but the repository API does not state that order as part of the contract. A short KDoc on the stable ordering would remove ambiguity. Evidence: `AccountDatabase.kt:93-165`.

### FYI
- Coverage is decent for happy-path migration, import/export, and update verification, and there is at least one concurrency-focused test for serialized writes: `EntryListViewModelTest.kt:721-748`.
- Missing coverage remains around migration interruption/recovery, duplicate-ID import collisions, and cross-instance repository access during first-run migration. Those are the highest-value gaps to close next.

## Verification
Reviewed the canonical docs and current source only; did not run the app or modify source, build, release, docs, or tests. Test evidence was inspected statically in the repository:
- `AccountRepositoryTest` covers ordering, pinning, preview counts, and legacy fallback size limits.
- `EntryStoreTest` covers plaintext import/export and local/document failure classification.
- `EntryListViewModelTest` covers validation, import preview, cancel/confirm behavior, and one concurrent write serialization case.
- `UpdateCheckerTest` covers origin pinning, digest verification, and redirect constraints.

## Remaining risks
- Cross-process or cross-instance locking on SQLite migration is still unproven.
- Duplicate ID handling during import/append is not explicitly defined at the repository boundary.
- File replacement recovery semantics rely on rename/copy behavior rather than a clearly verified atomic-write primitive.
- Concurrency coverage does not yet exercise concurrent imports, export during mutation, or migration recovery after a forced failure.

FILE_WRITTEN: .agents/plans/2026-08-16-full-code-review-axes-07-data-integrity-concurrency.md
