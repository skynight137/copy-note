---
id: 2026-08-16-full-code-review-axes-07-data-integrity-concurrency
name: full-code-review-axes — Review data integrity and concurrency
kind: plan
status: done
---

## Scope

Reviewed the end-to-end data integrity and concurrency path across:
- encrypted database initialization and legacy plaintext migration
- CRUD, paging, pinning, and last-used updates
- YAML/CSV import/export and preview validation
- ViewModel mutation sequencing, cancellation, and stale-state handling
- existing unit tests covering race/recovery behavior

Primary evidence came from:
- `app/src/main/java/com/copynote/app/data/AccountDatabase.kt`
- `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt`
- `app/src/main/java/com/copynote/app/data/EntryStore.kt`
- `app/src/main/java/com/copynote/app/data/YamlCodec.kt`
- `app/src/main/java/com/copynote/app/data/CsvCodec.kt`
- `app/src/main/java/com/copynote/app/data/BackupImportPreview.kt`
- `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`
- `app/src/test/java/com/copynote/app/data/AccountRepositoryTest.kt`
- `app/src/test/java/com/copynote/app/data/EntryStoreTest.kt`
- `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt`

## Findings

### Required

1. **Optional/Consider — repository write atomicity is explicit for bulk/save paths but not uniform across single-row mutations.**
   - Evidence: `SQLiteAccountRepository.save()`, `replaceAll()`, and `appendAll()` already wrap their database work in explicit `beginTransaction()` / `setTransactionSuccessful()` / `endTransaction()` blocks (`SQLiteAccountRepository.kt:96-162`). `delete()`, `setPinned()`, and `markUsed()` instead rely on one autocommit `DELETE` or `UPDATE` statement (`SQLiteAccountRepository.kt:111-125, 291-296`) and do not check affected-row counts.
   - Risk: the bulk import/replace paths are not exposed to row-by-row partial commits as previously stated. The remaining concern is that a stale or concurrently changed ID can be reported as a successful single-row mutation even when no row was affected, which makes retries and ViewModel state reconciliation less explicit.
   - Remedy: document the single-statement atomicity contract and return/check affected-row counts, or route all repository mutations through a small transaction/result helper that distinguishes “updated”, “missing”, and “rolled back”.

2. **Required — migration recovery depends on file moves without an explicit lock/ownership model.**
   - Evidence: `AccountDatabase.open()` performs plaintext-to-encrypted migration with `Files.move(...)` between `source`, `recovery`, and `temporary`; `ensureMigrated()` then imports legacy rows inside a DB transaction. The open path also conditionally deletes the recovery file after opening the database.
   - Risk: concurrent app startups, a crash during the move sequence, or a partially completed migration can produce a split-brain state where plaintext, recovery, and encrypted copies disagree. The code is resilient to some rollback cases, but not to concurrent entry into the same migration path.
   - Remedy: enforce a single-writer migration lock at the file or database level, and encode migration state explicitly in metadata before mutating files. Prefer a monotonic migration marker that can be resumed or rolled back deterministically.

3. **Required — import duplicate handling is preview-only; commit paths do not make duplicate invariants explicit.**
   - Evidence: `BackupImportPreview.duplicateUserCount` reports duplicates by normalized username, but `EntryListViewModel.confirmImport()` calls `accountRepository.appendAll(...)` or `replaceAll(...)` directly based on preview selection. Existing tests cover validation and preview summaries, but there is no direct test showing that commit-time duplicate usernames are rejected, merged, or stable across imports.
   - Risk: a preview can report duplicates while the eventual import writes them anyway, or a later repository change can silently alter duplicate ordering/selection.
   - Remedy: move duplicate policy into the repository contract and return an explicit import result that names kept/rejected rows. Make the commit path validate the same invariants as preview, rather than relying on UI-side counting.

4. **Required — direct import bypasses the mutation lock, and optimistic single-row mutations have no failure reconciliation.**
   - Evidence: `EntryListViewModel.confirmImport()` wraps `appendAll()` / `replaceAll()` in `mutationMutex` (`EntryListViewModel.kt:579-603`), but the direct `importFrom()` path calls those same repository mutations without the mutex (`EntryListViewModel.kt:620-640`). Separately, `addEntry()`, `updateEntry()`, `deleteEntry()`, `togglePin()`, and copy timestamp updates call `updateRows { ... }` before asynchronously invoking `persistMutation(...)` (`EntryListViewModel.kt:401-460, 766-807`); `handleStorageFailure()` reports the error but does not restore the prior snapshot or reload from storage.
   - Risk: a direct import can overlap with a queued save/delete/pin/last-used mutation, while a failed optimistic mutation can leave the UI and pinned list displaying a change that never committed.
   - Remedy: put every repository write, including direct import, behind the same mutation coordinator. Treat persistence as the source of truth for destructive writes: update in-memory state after a successful commit, or capture/restore the prior snapshot and force a fresh page reload after failure.

### Optional/Consider

5. **Optional/Consider — stable IDs are present, but import/export pathways should preserve and test them more aggressively.**
   - Evidence: `Entry` has a stable `id` defaulting to `UUID.randomUUID()`, and the database schema uses `id TEXT PRIMARY KEY NOT NULL`. Tests in `AccountRepositoryTest` verify pinning and ordering, but there is no direct race/recovery test for importing rows with preserved IDs versus regenerated IDs after CSV/YAML decode.
   - Risk: a future codec change could duplicate or drop IDs and break row identity during edit/delete/open-window flows.
   - Remedy: add explicit import/export round-trip tests asserting ID preservation for every supported format.

6. **Optional/Consider — SQLite query/update helpers should state locking assumptions.**
   - Evidence: `AccountDatabase.openWritableDatabase()` is used for reads as well as writes in `SQLiteAccountRepository.page()`, `pinned()`, and `openWindow()`. The code relies on SQLCipher/SQLite internal serialization, but the concurrency contract is not documented in the repository layer.
   - Risk: future refactors could introduce concurrent cursor use or cross-dispatcher access without realizing the same writable handle is shared for reads and writes.
   - Remedy: either separate read-only and writable accessors or document the thread/dispatcher ownership explicitly in the repository contract.

7. **Optional/Consider — backup export failure handling is all-or-nothing only at the API boundary, not at the document target boundary.**
   - Evidence: `EntryStore.exportTo()` and `SQLiteAccountRepository.exportTo()` convert format exceptions to `EntryStorageException`, but `DocumentStore.write()` writes directly to the SAF stream with no temp-file/atomic rename semantics in the code shown.
   - Risk: a partially written exported backup may be left behind if the target provider flushes a truncated stream or if the process dies mid-write.
   - Remedy: prefer a temp-document + replace pattern when the URI provider supports it, or clearly surface the possibility of partial output and gate retries on user confirmation.

### Nit

8. **Nit — the legacy plaintext migration recovery path is correct in spirit but hard to audit.**
   - Evidence: `AccountDatabase.open()` mixes passphrase creation, file migration, verification, cleanup, and fallback recovery in one large block.
   - Remedy: split the migration flow into named steps or a small state machine so rollback/recovery invariants are locally obvious.

### FYI

9. **FYI — current tests cover validation, but not the high-risk concurrent failure boundaries.**
   - Evidence: tests verify paging/search, pinning, backup preview validation, key-store reuse/error cases, and some ViewModel import selection behavior. There is no direct test in the visible suite for:
     - overlapping save/delete/import operations
     - cancellation during mutation with rollback verification
     - migration crash recovery after the temporary/recovery file moves
     - duplicate-ID or duplicate-username conflict resolution at commit time
   - Suggested coverage: add repository-level race tests using controlled executors/fakes and a migration recovery test that simulates a failure between `Files.move(...)` steps.

## Verification

Completed source review against the current tree and corroborated behavior in the visible tests. No code was modified. No app/build/release workflows were run, per instruction.

## Remaining risks

- The repository may contain additional invariants in uninspected helper classes or test fixtures that could narrow or eliminate some of the above risks.
- The bulk/save transaction claim was downgraded after checking the complete implementations; the remaining repository concern is the less explicit single-row mutation result contract.
- The ViewModel’s optimistic-update behavior may be intentionally paired with an immediate refresh elsewhere; if so, failure rollback risk should be re-evaluated against the complete mutation helpers.

FILE_WRITTEN: .agents/plans/2026-08-16-full-code-review-axes-07-data-integrity-concurrency.md
