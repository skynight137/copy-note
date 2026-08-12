# Local Storage Error Recovery Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the generic `Unable to access local storage` notice with
root-cause-preserving storage errors, serialized persistence, safe recovery
guidance, and device verification for encrypted local data.

**Architecture:** Keep `EntryStore` as the only persistence boundary and
`EncryptedFileStore` as the Android Keystore/AES-GCM boundary. Introduce typed
storage failures at those boundaries, map them to non-sensitive user notices in
`EntryListViewModel`, and serialize all internal saves so rapid UI actions cannot
race or overwrite one another. Keep YAML/CSV import and export as explicit
plaintext backup operations.

**Tech Stack:** Kotlin, Android Keystore, AES-GCM, Jetpack Compose, coroutines,
StateFlow, JUnit 4, Android lint, Gradle.

## Global Constraints

- Keep package and application ID `com.copynote.app`.
- Keep min/target/compile SDK `26 / 37 / 37`.
- Keep all entries local and offline.
- Never include usernames, passwords, serialized entries, file contents, paths,
  ciphertext, or raw exception messages in logs or user-facing errors.
- Never silently replace an unreadable encrypted file with a new key or empty
  entry list.
- Delete legacy plaintext data only after the encrypted replacement is written
  and read back successfully.
- Preserve YAML and CSV import/export formats and replace/merge behavior.
- Preserve the existing `EntryPersistence` boundary and JVM-testable seams.
- Re-throw `CancellationException`; do not convert coroutine cancellation into a
  storage failure notice.
- Use the persistent development Gradle daemon; do not pass `--no-daemon` for
  local development commands.
- Every implementation task follows write-test, observe-failure, implement,
  verify, and focused Conventional Commit steps.

---

## Current Failure Surface

The symptom is emitted from several unrelated paths:

- `EntryListViewModel` catches every `Exception` during initial load, save,
  import, and export and replaces it with the same message.
- `EncryptedFileStore.loadOrCreateKey()` can fail while opening or generating
  the Android Keystore key.
- `EncryptedFileStore.readText()` can fail because the encrypted file is
  missing, malformed, tampered with, or no longer decryptable by the current
  Keystore key.
- `EncryptedFileStore.migratePlaintext()` catches every migration error and
  returns only `false`, losing the operation and failure reason.
- `EntryStore.load()` can fail during legacy-file deletion even when encrypted
  data was already readable.
- `EntryStore.save()` can fail during temporary-file writing or replacement.
- `ContentResolverDocumentStore` can return `null` for a failed picker read or
  silently do nothing when a picker output stream is unavailable.
- Each ViewModel mutation starts an independent IO coroutine, so quick add,
  edit, pin, copy, or delete operations can write snapshots concurrently.

No single device root cause should be assumed from the generic message. Task 1
must make each boundary observable through safe failure codes before changing
recovery behavior.

## Failure Categories

| Category | Typical trigger | Safe user direction |
| --- | --- | --- |
| Keystore unavailable | KeyStore/provider or key generation failure | Restart and retry; do not reset local data |
| Encrypted data unreadable | Authentication failure, malformed envelope, or key mismatch | Import a YAML/CSV backup |
| Legacy migration failed | Plaintext read, encrypted write, read-back, or delete failure | Keep original plaintext and retry |
| Encrypted write failed | Temporary write or replacement failure | Retry; do not report the optimistic state as durable |
| Backup read failed | Picker returned no readable stream | Reopen the file picker |
| Backup write failed | Picker returned no writable stream | Choose another destination |
| Unknown storage failure | Unexpected boundary failure | Show a generic safe message and retain a diagnostic code |

---

### Task 1: Preserve typed storage failure reasons

**Files:**
- Create: `app/src/main/java/com/copynote/app/data/StorageFailure.kt`
- Modify: `app/src/main/java/com/copynote/app/data/EncryptedFileStore.kt`
- Modify: `app/src/main/java/com/copynote/app/data/EntryStore.kt`
- Test: `app/src/test/java/com/copynote/app/data/EncryptedFileStoreTest.kt`
- Test: `app/src/test/java/com/copynote/app/data/EntryStoreTest.kt`

**Interfaces:**

```kotlin
enum class StorageOperation {
    LOAD,
    SAVE,
    MIGRATE,
    BACKUP_READ,
    BACKUP_WRITE,
}

enum class StorageFailureReason {
    KEYSTORE_UNAVAILABLE,
    ENCRYPTED_DATA_UNREADABLE,
    ENCRYPTED_WRITE_FAILED,
    LEGACY_MIGRATION_FAILED,
    LEGACY_DELETE_FAILED,
    BACKUP_READ_FAILED,
    BACKUP_WRITE_FAILED,
}

class EntryStorageException(
    val operation: StorageOperation,
    val reason: StorageFailureReason,
    cause: Throwable? = null,
) : IOException("Local storage operation failed", cause)
```

- [ ] **Step 1: Write failing tests for encrypted failure classification**

Add tests that prove:

- A decrypt/authentication failure is reported as
  `ENCRYPTED_DATA_UNREADABLE`.
- An encrypted write failure is reported as
  `ENCRYPTED_WRITE_FAILED`.
- A failed plaintext migration reports `LEGACY_MIGRATION_FAILED`.
- A failed migration leaves the original `entries.yml` content intact.
- The exception message does not contain the plaintext fixture, username, or
  password.

Use deterministic fake stores for `EntryStore` tests. Keep Android Keystore
helper tests focused on `AesGcmCipher`; do not require a device for pure crypto
classification.

- [ ] **Step 2: Run the focused tests and confirm they fail for the missing reason**

Run:

```bash
source .bin/env.sh
./gradlew :app:testDebugUnitTest \
  --tests 'com.copynote.app.data.EncryptedFileStoreTest' \
  --tests 'com.copynote.app.data.EntryStoreTest'
```

Expected: the existing implementation either exposes no failure reason or
returns a boolean from migration, so the new assertions fail before production
code is changed.

- [ ] **Step 3: Add the typed failure model**

Create `StorageFailure.kt` with the exact enums and exception above. Keep the
stable exception message generic; retain the original throwable only as an
internal cause for debugging and test inspection.

- [ ] **Step 4: Map failures at the storage boundaries**

Update `EncryptedFileStore` so:

- Keystore load and key generation failures become
  `KEYSTORE_UNAVAILABLE`.
- Decryption and envelope validation failures become
  `ENCRYPTED_DATA_UNREADABLE`.
- Temporary-file write or replacement failures become
  `ENCRYPTED_WRITE_FAILED`.
- `migratePlaintext()` throws a typed migration failure instead of returning
  `false`; it must read back the encrypted value before deleting the legacy
  file.

Update `EntryStore` so:

- A readable encrypted file is returned without treating missing legacy cleanup
  as a missing data file.
- Legacy cleanup failure is reported as `LEGACY_DELETE_FAILED` only after the
  encrypted data has already been verified.
- A null backup input stream becomes `BACKUP_READ_FAILED`.
- A null backup output stream becomes `BACKUP_WRITE_FAILED` instead of silently
  succeeding.

- [ ] **Step 5: Run the focused tests and confirm the reasons pass**

Run the same focused Gradle command. Expected: all encrypted-store and
entry-store tests pass, including migration-preservation assertions.

- [ ] **Step 6: Commit the typed storage failures**

```bash
git add app/src/main/java/com/copynote/app/data/StorageFailure.kt \
  app/src/main/java/com/copynote/app/data/EncryptedFileStore.kt \
  app/src/main/java/com/copynote/app/data/EntryStore.kt \
  app/src/test/java/com/copynote/app/data/EncryptedFileStoreTest.kt \
  app/src/test/java/com/copynote/app/data/EntryStoreTest.kt
git commit -m "fix: preserve local storage failure reasons"
```

### Task 2: Map failures to safe user-facing notices

**Files:**
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`
- Test: `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt`

**Interfaces:**

Keep the existing `StateFlow<String?> message` API for this task and add one
private mapping function:

```kotlin
private fun EntryStorageException.userMessage(): String
```

The mapping must be stable and must not include the exception cause.

- [ ] **Step 1: Write failing ViewModel tests for each safe notice**

Extend `EntryListViewModelTest` with cases for:

- `KEYSTORE_UNAVAILABLE` → “Encrypted local storage is unavailable. Restart the app and try again.”
- `ENCRYPTED_DATA_UNREADABLE` → “Saved entries could not be opened. Import a YAML or CSV backup.”
- `LEGACY_MIGRATION_FAILED` → “Existing local data could not be migrated. Your original data was kept.”
- `ENCRYPTED_WRITE_FAILED` → “Entries could not be saved. Try again.”
- `BACKUP_READ_FAILED` → “The backup could not be opened. Choose another file.”
- `BACKUP_WRITE_FAILED` → “The backup could not be written. Choose another location.”

Assert that neither the exception cause nor fixture credentials appear in the
notice.

- [ ] **Step 2: Run the focused ViewModel tests and confirm they fail**

Run:

```bash
source .bin/env.sh
./gradlew :app:testDebugUnitTest \
  --tests 'com.copynote.app.ui.EntryListViewModelTest'
```

Expected: the ViewModel currently catches the exception as an unclassified
`Exception` and emits the old generic message.

- [ ] **Step 3: Implement reason-aware error mapping**

Update the initial load, persistence, import, and export catches to:

1. Re-throw `CancellationException`.
2. Catch `EntryStorageException` and emit `userMessage()`.
3. Catch any remaining exception and emit the old generic safe fallback.

Do not log raw exception messages. If diagnostic logging is needed, log only
the operation and enum reason, for example `LOAD/KEYSTORE_UNAVAILABLE`.

- [ ] **Step 4: Verify the focused ViewModel tests**

Run the focused command again. Expected: all reason-specific notices pass and
existing add/edit/delete/import/export tests remain green.

- [ ] **Step 5: Commit the user-facing error mapping**

```bash
git add app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt \
  app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt
git commit -m "fix: explain local storage failures safely"
```

### Task 3: Serialize internal saves and preserve the latest snapshot

**Files:**
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`
- Test: `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt`

**Interfaces:**

Add a monotonically sequenced save path with one storage write helper:

```kotlin
private fun persist(entries: List<Entry> = _entries.value)
```

`persist()` must snapshot the list and assign a sequence number using
`AtomicLong`. The IO coroutine must protect `store.save(entries.toList())` with
a single `kotlinx.coroutines.sync.Mutex`, and skip a snapshot whose sequence is
older than the latest queued sequence while holding the mutex. All add, edit,
delete, pin, copy, and import save operations must use this helper rather than
calling `store.save` independently. This prevents overlap and prevents an older
snapshot from overwriting a newer one regardless of coroutine scheduling order.

- [ ] **Step 1: Write a failing concurrency regression test**

Create a fake `EntryPersistence` that tracks active writes and blocks the first
write until the test releases it. Trigger two mutations quickly and assert:

- `activeWrites` never exceeds one.
- The final persisted snapshot contains the latest in-memory list even if the
  older coroutine acquires the mutex after the newer coroutine.
- A failure from one serialized write emits one safe notice without exposing
  entry data.

- [ ] **Step 2: Run the focused test and confirm concurrent writes are observable**

Run:

```bash
source .bin/env.sh
./gradlew :app:testDebugUnitTest \
  --tests 'com.copynote.app.ui.EntryListViewModelTest'
```

Expected: the current independent `viewModelScope.launch(dispatcher)` calls do
not provide a shared serialization guarantee, so the concurrency assertion
fails or the fake store observes overlapping writes.

- [ ] **Step 3: Implement one serialized save path**

Add a ViewModel-level `AtomicLong` and `Mutex`, and route every internal save
through the sequenced `persist(entries)` helper. Snapshot the list and allocate
the sequence before switching to the IO dispatcher. Under the mutex, skip a
snapshot when its sequence is older than the latest queued sequence; otherwise
write it. Keep UI mutation semantics unchanged, but ensure each save is
serialized and failures are reported through the typed error mapping.

Do not use a second persistence store, database, or network queue.

- [ ] **Step 4: Run all JVM tests**

```bash
source .bin/env.sh
./gradlew :app:testDebugUnitTest
```

Expected: codec, encryption, migration, ViewModel, and serialization tests all
pass.

- [ ] **Step 5: Commit serialized persistence**

```bash
git add app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt \
  app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt
git commit -m "fix: serialize local entry saves"
```

### Task 4: Add a guided recovery action and device verification

**Files:**
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListScreen.kt`
- Modify: `app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt`
- Modify: `README.md`
- Test: `app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt`

**Interfaces:**

Add a recovery-aware notice state without exposing storage internals:

```kotlin
enum class StorageRecoveryAction {
    IMPORT_BACKUP,
}

data class StorageNotice(
    val text: String,
    val action: StorageRecoveryAction? = null,
)
```

Use the existing import flow when the notice action is selected; do not add a
new backup format or an automatic destructive reset.

- [ ] **Step 1: Write failing notice-action tests**

Assert that unreadable encrypted data and a failed migration produce an
`IMPORT_BACKUP` action, while a transient write failure produces no destructive
action. Assert that the action label is “Import backup”.

- [ ] **Step 2: Implement the recovery-aware notice**

Replace the string-only notice state with `StateFlow<StorageNotice?>` or an
equivalent state that preserves the current snackbar behavior. Update
`EntryListScreen` so:

- Load failures show a long-lived snackbar with “Import backup”.
- Selecting the action opens the existing format/merge/import flow.
- The app never offers “clear data”, “reset encryption”, or “delete backup” as
  an automatic recovery.
- Existing add/edit/delete/copy/pin/import/export controls remain available
  when the list is empty.

- [ ] **Step 3: Document troubleshooting**

Add a README section explaining:

- Restarting is safe and does not reset local data.
- YAML/CSV backups are the recovery path if encrypted data cannot be opened.
- Exported YAML/CSV files are plaintext and must be protected by the user.
- Reinstalling or clearing app data can remove the Keystore key and make
  encrypted local data unrecoverable.

- [ ] **Step 4: Run the complete local gate**

```bash
source .bin/env.sh
./gradlew check :app:assembleDebug
```

- [ ] **Step 5: Perform the Android device matrix**

On a real emulator or device, verify:

1. Fresh install opens without a storage notice.
2. Add, edit, pin, copy, and delete persist after relaunch.
3. A legacy `entries.yml` is encrypted and removed only after successful
   read-back.
4. A failed migration leaves the original plaintext file intact.
5. YAML and CSV export/import work after migration.
6. A corrupted `entries.enc` shows the backup recovery action instead of
   crashing or silently showing an empty list.
7. Relaunching after a transient write failure does not report an unverified
   optimistic state as durable.

Capture only package, operation, and failure-reason diagnostics. Do not capture
credentials or backup contents in screenshots or logs.

- [ ] **Step 6: Commit guided recovery**

```bash
git add app/src/main/java/com/copynote/app/ui/EntryListScreen.kt \
  app/src/main/java/com/copynote/app/ui/EntryListViewModel.kt \
  app/src/test/java/com/copynote/app/ui/EntryListViewModelTest.kt \
  README.md
git commit -m "feat: guide recovery from local storage errors"
```

## Release Gate

- [ ] Every storage boundary emits a typed reason without leaking data.
- [ ] Keystore, decryption, migration, encrypted-write, backup-read, and
  backup-write failures have separate tests.
- [ ] Coroutine cancellation is not converted to a user storage error.
- [ ] Internal saves are serialized and the latest snapshot is verified.
- [ ] The app offers backup import for unrecoverable encrypted data.
- [ ] No automatic key replacement, plaintext fallback, or destructive reset
  exists.
- [ ] `./gradlew check :app:assembleDebug` passes with the development daemon.
- [ ] The Android device matrix passes on at least one API 26+ emulator/device.