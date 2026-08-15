package com.copynote.app.data

import com.copynote.app.model.Entry
import java.io.IOException
import java.util.Locale

enum class BackupImportValidationReason {
    EMPTY_BACKUP,
    MISSING_REQUIRED_HEADER,
    MALFORMED_ROW,
    BLANK_REQUIRED_FIELD,
}

class BackupImportValidationException(val reason: BackupImportValidationReason) :
    IOException("Backup import validation failed")

data class BackupImportPreview(
    val entries: List<Entry>,
    val importCount: Int,
    val duplicateUserCount: Int,
    val currentCount: Int,
    val mergeResultCount: Int,
) {
    val summary: String
        get() = buildString {
            append("Import ")
            append(importCount)
            append(if (importCount == 1) " account" else " accounts")
            if (duplicateUserCount > 0) {
                append("; ")
                append(duplicateUserCount)
                append(" duplicate ")
                append(if (duplicateUserCount == 1) "username" else "usernames")
            }
            append("; ")
            append(mergeResultCount)
            append(" accounts after merge")
        }

    companion object {
        fun fromEntries(entries: Iterable<Entry>, currentCount: Int): BackupImportPreview {
            require(currentCount >= 0) { "currentCount must be non-negative" }
            val snapshot = entries.toList()
            validateEntries(snapshot)
            val duplicateUserCount =
                snapshot
                    .groupingBy { it.user.trim().lowercase(Locale.ROOT) }
                    .eachCount()
                    .values
                    .sumOf { (it - 1).coerceAtLeast(0) }
            return BackupImportPreview(
                entries = snapshot,
                importCount = snapshot.size,
                duplicateUserCount = duplicateUserCount,
                currentCount = currentCount,
                mergeResultCount = currentCount + snapshot.size,
            )
        }
    }
}

internal fun validateEntries(entries: Iterable<Entry>): List<Entry> {
    val snapshot = entries.toList()
    if (snapshot.isEmpty()) {
        throw BackupImportValidationException(BackupImportValidationReason.EMPTY_BACKUP)
    }
    if (snapshot.any { it.user.isBlank() || it.pass.isBlank() }) {
        throw BackupImportValidationException(BackupImportValidationReason.BLANK_REQUIRED_FIELD)
    }
    return snapshot
}
