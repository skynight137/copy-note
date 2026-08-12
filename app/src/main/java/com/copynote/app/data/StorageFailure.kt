package com.copynote.app.data

import java.io.IOException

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
