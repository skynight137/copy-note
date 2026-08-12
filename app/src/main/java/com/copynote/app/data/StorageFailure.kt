package com.copynote.app.data

import java.io.IOException

enum class StorageOperation {
    LOAD,
    SAVE,
    BACKUP_READ,
    BACKUP_WRITE,
}

enum class StorageFailureReason {
    LOCAL_READ_FAILED,
    LOCAL_WRITE_FAILED,
    BACKUP_READ_FAILED,
    BACKUP_WRITE_FAILED,
}

class EntryStorageException(
    val operation: StorageOperation,
    val reason: StorageFailureReason,
    cause: Throwable? = null,
) : IOException("Local storage operation failed", cause)
