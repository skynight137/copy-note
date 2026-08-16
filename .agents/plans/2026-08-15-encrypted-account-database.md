---
id: 2026-08-15-encrypted-account-database
name: Encrypted account database implementation plan
kind: plan
category: implementation
status: blocked
description: Replace plaintext account-database storage with SQLCipher and a Keystore-protected database key while preserving reversible password access and backup recovery.
---

# Encrypted Account Database Implementation Plan

> **For agentic workers:** Use `delegation-mode` for resumable or multi-worker execution. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Encrypt the local relational account database at rest so copied app data does not expose usernames or reversible passwords, while keeping normal search, sorting, pinning, editing, and password reveal behavior.

**Architecture:** Use SQLCipher as the database engine and preserve the existing schema/query boundary. Generate a random database passphrase once, wrap it with an Android Keystore AES-GCM key, and store only the wrapped bytes and IV in app-private preferences. New installs create an encrypted database; existing plaintext `accounts.db` files migrate into a temporary encrypted database before an atomic replacement. A missing or invalid Keystore key must never trigger silent data loss.

**Tech Stack:** Kotlin, SQLCipher for Android, Android Keystore, Android instrumentation tests, existing SQLite repository abstraction.

**Spec:** `README.md`, `app/src/main/java/com/copynote/app/data/AccountDatabase.kt`, `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt`

## Global Constraints

- Passwords must remain reversibly readable to the authenticated local app; hashing is not a valid storage solution.
- The database passphrase must never be logged, placed in ordinary plaintext preferences, or returned through UI state.
- Existing `accounts.db`, legacy `entries.yml`, YAML imports, and CSV imports require explicit migration or recovery behavior.
- `android:allowBackup="false"` must be set, and the app must not silently regenerate a key when an encrypted database already exists.
- Explicit YAML and CSV exports remain plaintext user-managed backups and must be documented as such.
- Database encryption must not remove bounded prefix search, Quick access navigation, or transactional replace/merge behavior.

---

### Task 1: Add Keystore-backed database-key storage

**Files:**
- Create: `app/src/main/java/com/copynote/app/data/DatabaseKeyStore.kt`
- Create: `app/src/test/java/com/copynote/app/data/DatabaseKeyStoreTest.kt`
- Modify: `app/build.gradle.kts`

**Interfaces:**
- Consumes: An Android `Context` and app-private key-storage preferences.
- Produces: `getOrCreateDatabasePassphrase(): ByteArray` and a typed failure for missing or invalid key material.

- [x] **Step 1: Write failing key-storage tests**

Test that first access creates a non-empty random passphrase, later access returns the same passphrase, stored values contain no raw passphrase bytes, and a malformed or unavailable wrapped value fails without generating a replacement.

- [x] **Step 2: Run the focused tests**

Run:

```bash
./gradlew :app:testDebugUnitTest --tests 'com.copynote.app.data.DatabaseKeyStoreTest'
```

Expected: FAIL because the key-store abstraction does not exist.

- [x] **Step 3: Implement the key boundary**

Create or retrieve a Keystore AES-GCM key, generate a cryptographically random database passphrase, encrypt it with a fresh IV, and persist only the ciphertext, IV, and format version. Clear temporary byte arrays where practical and never include key material in exception messages or debug logs.

- [x] **Step 4: Run the focused tests**

Run the same Gradle test command and expect all key-store tests to pass.

- [x] **Step 5: Compile the affected project or package**

Run:

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Expected: exit 0 with no compile errors.

- [x] **Step 6: Review and commit**

```bash
git diff --check
git diff -- app/src/main/java/com/copynote/app/data/DatabaseKeyStore.kt app/src/test/java/com/copynote/app/data/DatabaseKeyStoreTest.kt app/build.gradle.kts
git status --short
git add app/src/main/java/com/copynote/app/data/DatabaseKeyStore.kt app/src/test/java/com/copynote/app/data/DatabaseKeyStoreTest.kt app/build.gradle.kts
git diff --cached --check
git diff --cached
git commit -m "feat: protect account database key with keystore"
```

### Task 2: Migrate `accounts.db` to SQLCipher without data loss

**Files:**
- Modify: `app/src/main/java/com/copynote/app/data/AccountDatabase.kt`
- Modify: `app/src/main/java/com/copynote/app/data/SQLiteAccountRepository.kt`
- Modify: `app/src/main/java/com/copynote/app/data/StorageFailure.kt`
- Modify: `app/build.gradle.kts`
- Test: `app/src/androidTest/java/com/copynote/app/data/AccountDatabaseTest.kt`

**Interfaces:**
- Consumes: The Keystore-protected database passphrase and the existing account schema.
- Produces: An encrypted `accounts.db` compatible with the repository's existing page, mutation, migration, and export APIs.

- [x] **Step 1: Write failing instrumentation tests**

Cover a new encrypted database, reopening with the same key, migration of a populated plaintext database, preservation of `pinned` and `lastUsedAt`, preservation of `entries.yml` when migration fails, and refusal to open an encrypted database when its key is unavailable.

- [x] **Step 2: Run the instrumentation compile/test command**

Run:

```bash
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
```

Expected: the test APK compiles, while the new migration tests fail until SQLCipher is wired in. Running them requires an Android device or emulator.

- [x] **Step 3: Replace the database engine behind the existing boundary**

Pin a SQLCipher dependency compatible with `minSdk 26`, update the database imports and helper lifecycle, load the SQLCipher native library through its supported initialization path, and keep schema versioning and all existing parameterized queries intact.

- [x] **Step 4: Implement one-way plaintext-to-encrypted migration**

When a plaintext `accounts.db` exists and no encrypted key record exists, close all old connections, copy schema, metadata, and rows into an encrypted temporary database, verify row counts and representative metadata, then atomically replace the original file while retaining a recoverable rollback copy until the encrypted database opens successfully. Never delete the only readable copy before verification.

- [x] **Step 5: Preserve legacy YAML migration**

Run the existing `entries.yml` migration only after the encrypted database is ready. Keep the legacy file until the database migration marker is committed, and classify parse or key failures as `LOCAL_READ_FAILED` so the existing import-backup recovery path remains available.

- [ ] **Step 6: Run instrumentation tests**

Run:

```bash
./gradlew :app:connectedDebugAndroidTest
```

Expected: all database migration, reopening, query, and failure-classification tests pass on a connected Android device.

- [x] **Step 7: Compile, review, and commit**

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest
git diff --check
git diff -- app/src/main/java/com/copynote/app/data app/src/androidTest/java/com/copynote/app/data/AccountDatabaseTest.kt app/build.gradle.kts
git status --short
git add app/src/main/java/com/copynote/app/data app/src/androidTest/java/com/copynote/app/data/AccountDatabaseTest.kt app/build.gradle.kts
git diff --cached --check
git diff --cached
git commit -m "feat: encrypt account database with sqlcipher"
```

### Task 3: Disable backup of encrypted app state and document the security boundary

**Files:**
- Modify: `app/src/main/AndroidManifest.xml`
- Create: `app/src/main/res/xml/backup_rules.xml`
- Modify: `README.md`
- Modify: `SECURITY.md`
- Test: `app/src/androidTest/java/com/copynote/app/data/AccountDatabaseTest.kt`

**Interfaces:**
- Consumes: The SQLCipher database and Keystore-key lifecycle from Tasks 1 and 2.
- Produces: Explicit Android backup policy and user-facing documentation describing encrypted local storage, key loss, and plaintext export behavior.

- [x] **Step 1: Write the failing policy assertion**

Add a manifest/resource test or static validation that requires `android:allowBackup="false"` and excludes the account database and key-storage preferences from any configured backup rules.

- [x] **Step 2: Implement the policy and documentation**

Set the manifest backup flag, add the Android backup-rules resource for supported API levels, explain that uninstall or Keystore invalidation can make encrypted local data unrecoverable without an explicit export, and retain the warning that YAML/CSV backups contain plaintext passwords.

- [x] **Step 3: Run verification**

Run:

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
git diff --check
```

Expected: exit 0 with no manifest, lint, test, or formatting errors.

- [x] **Step 4: Review and commit**

```bash
git diff -- app/src/main/AndroidManifest.xml app/src/main/res/xml/backup_rules.xml README.md SECURITY.md app/src/androidTest/java/com/copynote/app/data/AccountDatabaseTest.kt
git status --short
git add app/src/main/AndroidManifest.xml app/src/main/res/xml/backup_rules.xml README.md SECURITY.md app/src/androidTest/java/com/copynote/app/data/AccountDatabaseTest.kt
git diff --cached --check
git diff --cached
git commit -m "security: disable backup of encrypted app state"
```

## Reconciliation record

- SQLCipher now backs the existing account repository boundary, with verified
  plaintext migration and Keystore-wrapped passphrases.
- Backup is disabled and encrypted database/key preferences are excluded from
  both legacy and modern Android backup rules.
- Unit tests, lint, debug packaging, and instrumentation APK compilation pass.
- Connected instrumentation was attempted with
  `source .bin/env.sh && ./gradlew :app:connectedDebugAndroidTest` and reached
  the device runner, but failed with `DeviceException: No connected devices!`.
  The implementation is therefore blocked on an Android device or emulator,
  not on a compile or test failure.
