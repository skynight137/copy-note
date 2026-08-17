package com.copynote.app.data

import com.copynote.app.model.Entry
import java.io.IOException
import java.io.Reader
import java.nio.charset.StandardCharsets
import java.util.Locale

enum class BackupImportValidationReason {
    EMPTY_BACKUP,
    DOCUMENT_TOO_LARGE,
    TOO_MANY_ROWS,
    MISSING_REQUIRED_HEADER,
    BLANK_HEADER,
    DUPLICATE_HEADER,
    MALFORMED_ROW,
    BLANK_REQUIRED_FIELD,
    UNSUPPORTED_HEADER,
}

data class BackupImportIssue(
    val rowNumber: Int? = null,
    val column: String? = null,
    val reason: BackupImportValidationReason,
)

class BackupImportValidationException(
    val reason: BackupImportValidationReason,
    val issue: BackupImportIssue? = null,
) : IOException("Backup import validation failed")

internal object BackupImportLimits {
    const val MAX_DOCUMENT_BYTES = 10 * 1024 * 1024
    const val MAX_ROWS = 100_000

    fun validateDocument(text: String) {
        if (text.toByteArray(StandardCharsets.UTF_8).size > MAX_DOCUMENT_BYTES) {
            throw BackupImportValidationException(BackupImportValidationReason.DOCUMENT_TOO_LARGE)
        }
    }

    fun readText(reader: Reader): String {
        val text = buildString {
            val buffer = CharArray(8192)
            while (true) {
                val count = reader.read(buffer)
                if (count < 0) break
                append(buffer, 0, count)
                if (length > MAX_DOCUMENT_BYTES) {
                    throw BackupImportValidationException(
                        BackupImportValidationReason.DOCUMENT_TOO_LARGE
                    )
                }
            }
        }
        validateDocument(text)
        return text
    }
}

data class BackupImportRow(
    val rowNumber: Int,
    val entry: Entry?,
    val issue: BackupImportIssue? = null,
) {
    val isValid: Boolean
        get() = entry != null && issue == null
}

data class BackupImportPreview(
    val currentCount: Int,
    val rows: List<BackupImportRow>,
) {
    val entries: List<Entry>
        get() = rows.mapNotNull { row -> row.entry.takeIf { row.issue == null } }

    val invalidRows: List<BackupImportRow>
        get() = rows.filterNot(BackupImportRow::isValid)

    val importCount: Int
        get() = entries.size

    val duplicateUserCount: Int
        get() =
            entries
                .groupingBy { it.user.trim().lowercase(Locale.ROOT) }
                .eachCount()
                .values
                .sumOf { (it - 1).coerceAtLeast(0) }

    val mergeResultCount: Int
        get() = currentCount + importCount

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

    fun withCurrentCount(count: Int): BackupImportPreview {
        require(count >= 0) { "currentCount must be non-negative" }
        return copy(currentCount = count)
    }

    companion object {
        fun fromEntries(entries: Iterable<Entry>, currentCount: Int): BackupImportPreview {
            require(currentCount >= 0) { "currentCount must be non-negative" }
            val snapshot = entries.toList()
            validateEntries(snapshot)
            return BackupImportPreview(
                currentCount = currentCount,
                rows =
                    snapshot.mapIndexed { index, entry ->
                        BackupImportRow(rowNumber = index + 1, entry = entry)
                    },
            )
        }

        fun fromRows(rows: Iterable<BackupImportRow>, currentCount: Int): BackupImportPreview {
            require(currentCount >= 0) { "currentCount must be non-negative" }
            return BackupImportPreview(currentCount = currentCount, rows = rows.toList())
        }
    }
}

internal fun validateEntries(entries: Iterable<Entry>): List<Entry> {
    val snapshot = entries.toList()
    if (snapshot.isEmpty()) {
        throw BackupImportValidationException(BackupImportValidationReason.EMPTY_BACKUP)
    }
    snapshot.forEachIndexed { index, entry ->
        if (entry.user.isBlank()) {
            throw BackupImportValidationException(
                BackupImportValidationReason.BLANK_REQUIRED_FIELD,
                BackupImportIssue(
                    rowNumber = index + 1,
                    column = "user",
                    reason = BackupImportValidationReason.BLANK_REQUIRED_FIELD,
                ),
            )
        }
        if (entry.pass.isBlank()) {
            throw BackupImportValidationException(
                BackupImportValidationReason.BLANK_REQUIRED_FIELD,
                BackupImportIssue(
                    rowNumber = index + 1,
                    column = "pass",
                    reason = BackupImportValidationReason.BLANK_REQUIRED_FIELD,
                ),
            )
        }
    }
    return snapshot
}
