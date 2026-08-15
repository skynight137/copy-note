package com.copynote.app.data

import java.io.File
import java.io.IOException

internal interface LocalTextStore {
    fun readText(): String?

    fun writeText(value: String)
}

internal class PlainTextFileStore(private val file: File) : LocalTextStore {
    override fun readText(): String? {
        if (!file.exists()) return null
        return try {
            file.readText()
        } catch (error: Exception) {
            throw EntryStorageException(
                operation = StorageOperation.LOAD,
                reason = StorageFailureReason.LOCAL_READ_FAILED,
                cause = error,
            )
        }
    }

    override fun writeText(value: String) {
        val temporaryFile = File(file.parentFile, "${file.name}.tmp")
        try {
            temporaryFile.writeText(value)
            replaceFile(temporaryFile, file)
        } catch (error: EntryStorageException) {
            temporaryFile.delete()
            throw error
        } catch (error: Exception) {
            temporaryFile.delete()
            throw EntryStorageException(
                operation = StorageOperation.SAVE,
                reason = StorageFailureReason.LOCAL_WRITE_FAILED,
                cause = error,
            )
        }
    }
}

internal fun replaceFile(source: File, target: File) {
    if (source.renameTo(target)) return

    val backup = File(target.parentFile, "${target.name}.bak")
    if (backup.exists() && !backup.delete()) {
        throw IOException("Unable to replace local data")
    }

    val hadTarget = target.exists()
    if (hadTarget && !target.renameTo(backup)) {
        try {
            target.copyTo(backup, overwrite = true)
            if (!target.delete()) {
                throw IOException("Unable to replace local data")
            }
        } catch (error: Exception) {
            backup.delete()
            throw IOException("Unable to replace local data", error)
        }
    }

    try {
        if (!source.renameTo(target)) {
            source.copyTo(target, overwrite = true)
            if (!source.delete()) {
                throw IOException("Unable to replace local data")
            }
        }
    } catch (error: IOException) {
        target.delete()
        if (hadTarget && backup.exists()) {
            backup.renameTo(target)
        }
        throw error
    }

    backup.delete()
}
