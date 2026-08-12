package com.copynote.app.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.copynote.app.data.EntryPersistence
import com.copynote.app.data.EntryStorageException
import com.copynote.app.data.EntryStore
import com.copynote.app.data.FileFormat
import com.copynote.app.data.StorageFailureReason
import com.copynote.app.model.Entry
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface ClipboardGateway {
    fun copy(context: Context, label: String, text: String)
}

sealed interface ValidationResult {
    data object Success : ValidationResult

    data class Invalid(val message: String) : ValidationResult
}

enum class StorageRecoveryAction(val label: String) {
    IMPORT_BACKUP("Import backup")
}

data class StorageNotice(
    val text: String,
    val action: StorageRecoveryAction? = null,
)

private class AndroidClipboardGateway : ClipboardGateway {
    override fun copy(context: Context, label: String, text: String) {
        val clipboardManager =
            context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboardManager.setPrimaryClip(ClipData.newPlainText(label, text))
    }
}

class EntryListViewModel(
    application: Application,
    private val store: EntryPersistence = EntryStore(application),
    private val clipboard: ClipboardGateway = AndroidClipboardGateway(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    initialEntries: List<Entry>? = null,
) : AndroidViewModel(application) {

    constructor(
        application: Application
    ) : this(
        application = application,
        store = EntryStore(application),
        clipboard = AndroidClipboardGateway(),
        dispatcher = Dispatchers.IO,
        initialEntries = null,
    )

    private companion object {
        const val STORAGE_ERROR_MESSAGE = "Unable to access local storage"
        const val MAX_DEBUG_EVENTS = 200
    }

    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _notice = MutableStateFlow<StorageNotice?>(null)
    val notice: StateFlow<StorageNotice?> = _notice.asStateFlow()

    private val saveSequence = AtomicLong()
    private val saveMutex = Mutex()
    private val debugEvents = mutableListOf<String>()

    init {
        if (initialEntries != null) {
            _entries.value = initialEntries
            recordDebug("view model initialized with ${initialEntries.size} entries")
        } else {
            recordDebug("load requested")
            viewModelScope.launch(dispatcher) {
                try {
                    val loaded = store.load()
                    _entries.value = loaded
                    recordDebug("load succeeded: ${loaded.size} entries")
                } catch (error: CancellationException) {
                    throw error
                } catch (error: EntryStorageException) {
                    recordDebug("load failed", error)
                    setNotice(error.userNotice())
                } catch (error: Exception) {
                    recordDebug("load failed", error)
                    setNotice(StorageNotice(STORAGE_ERROR_MESSAGE))
                }
            }
        }
    }

    /**
     * Pinned first, then alphabetical by user — recompute on every read from the current entries +
     * query state.
     */
    val visibleEntries: List<Entry>
        get() {
            val q = _query.value.trim().lowercase()
            val filtered =
                if (q.isEmpty()) _entries.value
                else _entries.value.filter { it.user.lowercase().contains(q) }
            return filtered.sortedWith(
                compareByDescending<Entry> { it.pinned }.thenBy { it.user.lowercase() }
            )
        }

    fun setQuery(q: String) {
        _query.value = q
    }

    fun addEntry(user: String, pass: String): ValidationResult {
        recordDebug("add entry requested")
        validateEntry(user, pass)?.let {
            recordDebug("add entry rejected: ${it.message}")
            return it
        }
        val entry = Entry(user = user.trim(), pass = pass)
        _entries.value = _entries.value + entry
        persist()
        return ValidationResult.Success
    }

    fun updateEntry(id: String, user: String, pass: String): ValidationResult {
        recordDebug("update entry requested")
        validateEntry(user, pass)?.let {
            recordDebug("update entry rejected: ${it.message}")
            return it
        }
        if (_entries.value.none { it.id == id }) return ValidationResult.Success

        _entries.value =
            _entries.value.map { if (it.id == id) it.copy(user = user.trim(), pass = pass) else it }
        persist()
        return ValidationResult.Success
    }

    fun deleteEntry(id: String) {
        recordDebug("delete entry requested")
        if (_entries.value.none { it.id == id }) return
        _entries.value = _entries.value.filterNot { it.id == id }
        persist()
    }

    fun togglePin(id: String) {
        recordDebug("toggle pin requested")
        _entries.value =
            _entries.value.map { if (it.id == id) it.copy(pinned = !it.pinned) else it }
        persist()
    }

    fun copyUser(id: String, context: Context) = copyField(id, context) { it.user }

    fun copyPass(id: String, context: Context) = copyField(id, context) { it.pass }

    private fun copyField(id: String, context: Context, field: (Entry) -> String) {
        val entry = _entries.value.find { it.id == id } ?: return
        recordDebug("copy entry field requested")
        clipboard.copy(context, "copy-note", field(entry))
        val now = System.currentTimeMillis()
        _entries.value = _entries.value.map { if (it.id == id) it.copy(lastUsedAt = now) else it }
        persist()
        setNotice(StorageNotice("Copied"))
    }

    fun clearMessage() {
        clearNotice()
    }

    fun clearNotice() {
        _message.value = null
        _notice.value = null
    }

    /** merge = false replaces the whole list; true appends imported rows. */
    fun importFrom(uri: Uri, format: FileFormat, merge: Boolean) {
        recordDebug("import requested: format=$format merge=$merge")
        viewModelScope.launch(dispatcher) {
            try {
                val imported = store.importFrom(uri, format)
                _entries.value = if (merge) _entries.value + imported else imported
                persist(_entries.value)
                recordDebug("import succeeded: ${imported.size} entries")
                setNotice(StorageNotice("Imported ${imported.size} entries"))
            } catch (error: CancellationException) {
                throw error
            } catch (error: EntryStorageException) {
                recordDebug("import failed", error)
                setNotice(error.userNotice())
            } catch (error: Exception) {
                recordDebug("import failed", error)
                setNotice(StorageNotice(STORAGE_ERROR_MESSAGE))
            }
        }
    }

    fun exportTo(uri: Uri, format: FileFormat) {
        recordDebug("export requested: format=$format")
        viewModelScope.launch(dispatcher) {
            try {
                store.exportTo(uri, format, _entries.value)
                recordDebug("export succeeded: format=$format")
                setNotice(StorageNotice("Exported"))
            } catch (error: CancellationException) {
                throw error
            } catch (error: EntryStorageException) {
                recordDebug("export failed", error)
                setNotice(error.userNotice())
            } catch (error: Exception) {
                recordDebug("export failed", error)
                setNotice(StorageNotice(STORAGE_ERROR_MESSAGE))
            }
        }
    }

    fun exportDebugLog(uri: Uri) {
        recordDebug("debug log export requested")
        viewModelScope.launch(dispatcher) {
            val snapshot = debugSnapshot()
            try {
                store.exportDebugLog(uri, snapshot)
                recordDebug("debug log export succeeded")
                setNotice(StorageNotice("Debug log exported"))
            } catch (error: CancellationException) {
                throw error
            } catch (error: EntryStorageException) {
                recordDebug("debug log export failed", error)
                setNotice(
                    StorageNotice("Debug log could not be exported. Choose another location.")
                )
            } catch (error: Exception) {
                recordDebug("debug log export failed", error)
                setNotice(
                    StorageNotice("Debug log could not be exported. Choose another location.")
                )
            }
        }
    }

    private fun persist(entries: List<Entry> = _entries.value) {
        val snapshot = entries.toList()
        val sequence = saveSequence.incrementAndGet()
        recordDebug("save requested")
        viewModelScope.launch(dispatcher) {
            try {
                saveMutex.withLock {
                    if (sequence == saveSequence.get()) {
                        recordDebug("save started")
                        store.save(snapshot)
                        recordDebug("save succeeded")
                    } else {
                        recordDebug("save skipped stale snapshot")
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: EntryStorageException) {
                recordDebug("save failed", error)
                setNotice(error.userNotice())
            } catch (error: Exception) {
                recordDebug("save failed", error)
                setNotice(StorageNotice(STORAGE_ERROR_MESSAGE))
            }
        }
    }

    private fun validateEntry(user: String, pass: String): ValidationResult.Invalid? {
        if (user.trim().isEmpty()) return ValidationResult.Invalid("User is required")
        if (pass.trim().isEmpty()) return ValidationResult.Invalid("Password is required")
        return null
    }

    private fun setNotice(notice: StorageNotice) {
        _notice.value = notice
        _message.value = notice.text
    }

    private fun recordDebug(event: String, error: Throwable? = null) {
        val errorDetails =
            error?.let {
                val classification =
                    (it as? EntryStorageException)?.let { storageError ->
                        " operation=${storageError.operation} reason=${storageError.reason}"
                    }
                        .orEmpty()
                val causes =
                    generateSequence(it) { cause -> cause.cause }
                        .take(4)
                        .joinToString(" <- ") { cause ->
                            val message = cause.message?.replace(Regex("\\s+"), " ")?.take(240)
                            if (message.isNullOrBlank()) cause::class.java.name
                            else "${cause::class.java.name}: $message"
                        }
                " |$classification causes=$causes"
            }
                .orEmpty()
        synchronized(debugEvents) {
            if (debugEvents.size >= MAX_DEBUG_EVENTS) {
                debugEvents.removeAt(0)
            }
            debugEvents += "${System.currentTimeMillis()} $event$errorDetails"
        }
    }

    private fun debugSnapshot(): String =
        synchronized(debugEvents) {
            buildString {
                appendLine("Copy Note debug log")
                appendLine("Events contain no entry contents or passwords.")
                debugEvents.forEach(::appendLine)
            }
        }

    private fun EntryStorageException.userNotice(): StorageNotice {
        val action =
            when (reason) {
                StorageFailureReason.ENCRYPTED_DATA_UNREADABLE,
                StorageFailureReason.LEGACY_MIGRATION_FAILED,
                StorageFailureReason.LEGACY_DELETE_FAILED -> StorageRecoveryAction.IMPORT_BACKUP
                else -> null
            }
        val text =
            when (reason) {
                StorageFailureReason.KEYSTORE_UNAVAILABLE ->
                    "Encrypted local storage is unavailable. Restart the app and try again."
                StorageFailureReason.ENCRYPTED_DATA_UNREADABLE ->
                    "Saved entries could not be opened. Import a YAML or CSV backup."
                StorageFailureReason.LEGACY_MIGRATION_FAILED,
                StorageFailureReason.LEGACY_DELETE_FAILED ->
                    "Existing local data could not be migrated. Your original data was kept."
                StorageFailureReason.ENCRYPTED_WRITE_FAILED ->
                    "Entries could not be saved. Try again."
                StorageFailureReason.BACKUP_READ_FAILED ->
                    "The backup could not be opened. Choose another file."
                StorageFailureReason.BACKUP_WRITE_FAILED ->
                    "The backup could not be written. Choose another location."
            }
        return StorageNotice(text = text, action = action)
    }

}
