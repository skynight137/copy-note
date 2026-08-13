package com.copynote.app.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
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

enum class ClipboardSensitivity {
    NORMAL,
    PASSWORD,
}

interface ClipboardGateway {
    fun copy(
        context: Context,
        label: String,
        text: String,
        sensitivity: ClipboardSensitivity = ClipboardSensitivity.NORMAL,
    )

    fun setPrivacyEnabled(enabled: Boolean) {}
}

interface ClipboardPrivacyPreferences {
    fun isEnabled(): Boolean

    fun setEnabled(enabled: Boolean)
}

internal class InMemoryClipboardPrivacyPreferences(private var enabled: Boolean = true) :
    ClipboardPrivacyPreferences {
    override fun isEnabled(): Boolean = enabled

    override fun setEnabled(enabled: Boolean) {
        this.enabled = enabled
    }
}

private class AndroidClipboardPrivacyPreferences(context: Context) : ClipboardPrivacyPreferences {
    private val preferences =
        context.getSharedPreferences("copy-note-preferences", Context.MODE_PRIVATE)

    override fun isEnabled(): Boolean = preferences.getBoolean("clipboard_privacy_enabled", true)

    override fun setEnabled(enabled: Boolean) {
        preferences.edit().putBoolean("clipboard_privacy_enabled", enabled).apply()
    }
}

internal fun interface ClipboardCleanupHandle {
    fun cancel()
}

internal interface ClipboardCleanupScheduler {
    fun schedule(delayMillis: Long, action: () -> Unit): ClipboardCleanupHandle
}

private class MainThreadClipboardCleanupScheduler : ClipboardCleanupScheduler {
    private val handler = Handler(Looper.getMainLooper())

    override fun schedule(delayMillis: Long, action: () -> Unit): ClipboardCleanupHandle {
        val runnable = Runnable(action)
        handler.postDelayed(runnable, delayMillis)
        return ClipboardCleanupHandle { handler.removeCallbacks(runnable) }
    }
}

internal class PasswordClipboardCleanup(private val scheduler: ClipboardCleanupScheduler) {
    private companion object {
        const val CLEANUP_DELAY_MILLIS = 60_000L
    }

    private var generation = 0L
    private var handle: ClipboardCleanupHandle? = null

    fun schedule(identity: Any, isCurrent: (Any) -> Boolean, clear: () -> Unit) {
        invalidate()
        val scheduledGeneration = generation
        handle =
            scheduler.schedule(CLEANUP_DELAY_MILLIS) {
                if (scheduledGeneration != generation) return@schedule
                val stillCurrent = runCatching { isCurrent(identity) }.getOrDefault(false)
                if (stillCurrent) {
                    runCatching { clear() }
                }
                if (scheduledGeneration == generation) {
                    handle = null
                }
            }
    }

    fun invalidate() {
        generation += 1
        handle?.cancel()
        handle = null
    }
}

internal class AndroidClipboardGateway(
    scheduler: ClipboardCleanupScheduler = MainThreadClipboardCleanupScheduler()
) : ClipboardGateway {
    private val passwordCleanup = PasswordClipboardCleanup(scheduler)

    override fun setPrivacyEnabled(enabled: Boolean) {
        if (!enabled) {
            passwordCleanup.invalidate()
        }
    }

    override fun copy(
        context: Context,
        label: String,
        text: String,
        sensitivity: ClipboardSensitivity,
    ) {
        val clipboardManager =
            context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, text)
        if (
            sensitivity == ClipboardSensitivity.PASSWORD &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        ) {
            val extras = clip.description.extras ?: PersistableBundle()
            extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            clip.description.extras = extras
        }
        clipboardManager.setPrimaryClip(clip)

        if (sensitivity == ClipboardSensitivity.PASSWORD) {
            passwordCleanup.schedule(
                identity = clip,
                isCurrent = { currentClip -> clipboardManager.primaryClip === currentClip },
                clear = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        clipboardManager.clearPrimaryClip()
                    } else {
                        clipboardManager.setPrimaryClip(ClipData.newPlainText("", ""))
                    }
                },
            )
        } else {
            passwordCleanup.invalidate()
        }
    }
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

class EntryListViewModel(
    application: Application,
    private val store: EntryPersistence = EntryStore(application),
    private val clipboard: ClipboardGateway = AndroidClipboardGateway(),
    private val clipboardPrivacyPreferences: ClipboardPrivacyPreferences =
        InMemoryClipboardPrivacyPreferences(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    initialEntries: List<Entry>? = null,
) : AndroidViewModel(application) {

    constructor(
        application: Application
    ) : this(
        application = application,
        store = EntryStore(application),
        clipboard = AndroidClipboardGateway(),
        clipboardPrivacyPreferences = AndroidClipboardPrivacyPreferences(application),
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

    private val _clipboardPrivacyEnabled = MutableStateFlow(clipboardPrivacyPreferences.isEnabled())
    val clipboardPrivacyEnabled: StateFlow<Boolean> = _clipboardPrivacyEnabled.asStateFlow()

    private val saveSequence = AtomicLong()
    private val saveMutex = Mutex()
    private val debugEvents = mutableListOf<String>()

    init {
        clipboard.setPrivacyEnabled(_clipboardPrivacyEnabled.value)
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

    fun setClipboardPrivacyEnabled(enabled: Boolean) {
        if (_clipboardPrivacyEnabled.value == enabled) return
        clipboardPrivacyPreferences.setEnabled(enabled)
        _clipboardPrivacyEnabled.value = enabled
        clipboard.setPrivacyEnabled(enabled)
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

    fun copyUser(id: String, context: Context) =
        copyField(id, context, ClipboardSensitivity.NORMAL) { it.user }

    fun copyPass(id: String, context: Context) =
        copyField(
            id,
            context,
            if (_clipboardPrivacyEnabled.value) {
                ClipboardSensitivity.PASSWORD
            } else {
                ClipboardSensitivity.NORMAL
            },
        ) {
            it.pass
        }

    private fun copyField(
        id: String,
        context: Context,
        sensitivity: ClipboardSensitivity,
        field: (Entry) -> String,
    ) {
        val entry = _entries.value.find { it.id == id } ?: return
        recordDebug("copy entry field requested")
        clipboard.copy(context, "copy-note", field(entry), sensitivity)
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
            error
                ?.let {
                    val classification =
                        (it as? EntryStorageException)
                            ?.let { storageError ->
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
                StorageFailureReason.LOCAL_READ_FAILED -> StorageRecoveryAction.IMPORT_BACKUP
                else -> null
            }
        val text =
            when (reason) {
                StorageFailureReason.LOCAL_READ_FAILED ->
                    "Saved entries could not be opened. Import a YAML or CSV backup."
                StorageFailureReason.LOCAL_WRITE_FAILED -> "Entries could not be saved. Try again."
                StorageFailureReason.BACKUP_READ_FAILED ->
                    "The backup could not be opened. Choose another file."
                StorageFailureReason.BACKUP_WRITE_FAILED ->
                    "The backup could not be written. Choose another location."
            }
        return StorageNotice(text = text, action = action)
    }
}
