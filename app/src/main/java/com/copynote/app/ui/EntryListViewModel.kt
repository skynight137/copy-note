package com.copynote.app.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.copynote.app.BuildConfig
import com.copynote.app.data.AccountPage
import com.copynote.app.data.AccountRepository
import com.copynote.app.data.BackupImportPreview
import com.copynote.app.data.BackupImportRow
import com.copynote.app.data.BackupImportValidationException
import com.copynote.app.data.BackupImportValidationReason
import com.copynote.app.data.EntryPersistence
import com.copynote.app.data.EntryStorageException
import com.copynote.app.data.EntryStore
import com.copynote.app.data.FileFormat
import com.copynote.app.data.LegacyAccountRepository
import com.copynote.app.data.SQLiteAccountRepository
import com.copynote.app.data.StorageFailureReason
import com.copynote.app.data.StorageOperation
import com.copynote.app.debug.DebugLogMetadata
import com.copynote.app.debug.logLines
import com.copynote.app.model.Entry
import com.copynote.app.update.UpdateChecker
import com.copynote.app.update.UpdateGateway
import com.copynote.app.update.UpdateResult
import com.copynote.app.update.UpdateUiState
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface ClipboardGateway {
    fun copy(context: Context, label: String, text: String)
}

private const val LEGACY_SENSITIVE_CLIP_DESCRIPTION_KEY = "android.content.extra.IS_SENSITIVE"

internal fun sensitiveClipboardExtraKey(sdkInt: Int): String =
    if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
        ClipDescription.EXTRA_IS_SENSITIVE
    } else {
        LEGACY_SENSITIVE_CLIP_DESCRIPTION_KEY
    }

fun copyToClipboardSecure(context: Context, label: String, text: String) {
    val clipboardManager = context.getSystemService(ClipboardManager::class.java)
    val description =
        ClipDescription(label, arrayOf(ClipDescription.MIMETYPE_TEXT_PLAIN)).apply {
            setExtras(
                PersistableBundle().apply {
                    putBoolean(sensitiveClipboardExtraKey(Build.VERSION.SDK_INT), true)
                }
            )
        }
    clipboardManager.setPrimaryClip(ClipData(description, ClipData.Item(text)))
}

private class AndroidClipboardGateway : ClipboardGateway {
    override fun copy(context: Context, label: String, text: String) {
        copyToClipboardSecure(context, label, text)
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

internal fun backupImportNoticeText(error: BackupImportValidationException): String {
    val issue = error.issue
    val row = issue?.rowNumber?.let { " on row $it" }.orEmpty()
    val column = issue?.column?.let { " '$it'" }.orEmpty()
    return when (error.reason) {
        BackupImportValidationReason.EMPTY_BACKUP ->
            "The backup is empty. Choose a YAML or CSV backup containing accounts."
        BackupImportValidationReason.DOCUMENT_TOO_LARGE ->
            "The backup is too large. Choose a smaller backup file."
        BackupImportValidationReason.TOO_MANY_ROWS ->
            "The backup contains too many accounts. Split it into smaller backup files."
        BackupImportValidationReason.MISSING_REQUIRED_HEADER ->
            "The backup is missing required header$column. Expected CSV columns: " +
                "user, pass, pinned (optional), lastUsedAt (optional)."
        BackupImportValidationReason.BLANK_HEADER ->
            "The backup contains a blank CSV header. Expected CSV columns: " +
                "user, pass, pinned (optional), lastUsedAt (optional)."
        BackupImportValidationReason.DUPLICATE_HEADER ->
            "The backup contains duplicate CSV header$column. Each column may appear only once."
        BackupImportValidationReason.UNSUPPORTED_HEADER ->
            "The backup has unsupported header$column. Expected CSV columns: " +
                "user, pass, pinned (optional), lastUsedAt (optional)."
        BackupImportValidationReason.MALFORMED_ROW ->
            "The backup contains a malformed row$row. Expected CSV shape: " +
                "user, pass, pinned (optional), lastUsedAt (optional)."
        BackupImportValidationReason.BLANK_REQUIRED_FIELD ->
            "The backup has a blank required field$column$row. Usernames and passwords " +
                "cannot be blank."
    }
}

data class AccountPageState(
    val rows: List<Entry> = emptyList(),
    val query: String = "",
    val offset: Int = 0,
    val totalMatches: Int = 0,
    val hasNext: Boolean = false,
    val isLoading: Boolean = false,
    val openedId: String? = null,
    val openedIndex: Int? = null,
    val error: String? = null,
)

data class ImportPreviewModel(
    val format: FileFormat,
    val merge: Boolean,
    val rows: List<com.copynote.app.data.BackupImportRow>,
    val currentCount: Int,
    val selectedRowNumbers: Set<Int>,
    val replaceConfirmed: Boolean = false,
) {
    val selectedEntries: List<Entry>
        get() =
            rows.filter { it.isValid && it.rowNumber in selectedRowNumbers }.mapNotNull { it.entry }

    val summary: ImportPreviewSummary
        get() {
            val selectedRows = rows.filter { it.isValid && it.rowNumber in selectedRowNumbers }
            return ImportPreviewSummary.from(
                preview =
                    BackupImportPreview.fromRows(
                        rows = selectedRows,
                        currentCount = currentCount,
                    ),
                format = format,
                merge = merge,
                selectedCount = selectedRows.size,
                invalidCount = rows.count { !it.isValid },
            )
        }

    fun selectOnly(rowNumbers: Set<Int>): ImportPreviewModel =
        copy(
            selectedRowNumbers =
                rowNumbers.filterTo(mutableSetOf()) { rowNumber ->
                    rows.any { it.rowNumber == rowNumber && it.isValid }
                }
        )

    fun withReplaceConfirmation(confirmed: Boolean): ImportPreviewModel =
        copy(replaceConfirmed = confirmed)

    companion object {
        fun from(preview: BackupImportPreview, format: FileFormat, merge: Boolean) =
            ImportPreviewModel(
                format = format,
                merge = merge,
                rows = preview.rows,
                currentCount = preview.currentCount,
                selectedRowNumbers =
                    preview.rows.filter(BackupImportRow::isValid).mapTo(mutableSetOf()) {
                        it.rowNumber
                    },
            )
    }
}

data class ImportPreviewSummary(
    val format: FileFormat,
    val merge: Boolean,
    val importCount: Int,
    val duplicateUserCount: Int,
    val currentCount: Int,
    val resultCount: Int,
    val invalidCount: Int = 0,
    val selectedCount: Int = importCount,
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
            append(resultCount)
            append(if (merge) " accounts after merge" else " accounts after replace")
        }

    companion object {
        fun from(
            preview: BackupImportPreview,
            format: FileFormat,
            merge: Boolean,
            selectedCount: Int = preview.importCount,
            invalidCount: Int = preview.invalidRows.size,
        ): ImportPreviewSummary =
            ImportPreviewSummary(
                format = format,
                merge = merge,
                importCount = preview.importCount,
                duplicateUserCount = preview.duplicateUserCount,
                currentCount = preview.currentCount,
                resultCount = if (merge) preview.currentCount + selectedCount else selectedCount,
                invalidCount = invalidCount,
                selectedCount = selectedCount,
            )
    }
}

sealed interface ImportPreviewState {
    data object Loading : ImportPreviewState

    data class Ready(val model: ImportPreviewModel) : ImportPreviewState {
        val summary: ImportPreviewSummary
            get() = model.summary
    }

    data class Applying(val summary: ImportPreviewSummary) : ImportPreviewState

    data class Error(val message: String) : ImportPreviewState
}

class EntryListViewModel(
    application: Application,
    private val store: EntryPersistence? = null,
    repository: AccountRepository? = null,
    private val clipboard: ClipboardGateway = AndroidClipboardGateway(),
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    initialEntries: List<Entry>? = null,
    private val updateGateway: UpdateGateway? = null,
    private val repositoryFactory: (() -> AccountRepository)? = null,
    private val debugLogMetadata: DebugLogMetadata = DebugLogMetadata.current(),
) : AndroidViewModel(application) {

    constructor(
        application: Application
    ) : this(
        application = application,
        clipboard = AndroidClipboardGateway(),
        dispatcher = Dispatchers.IO,
        initialEntries = null,
        repositoryFactory = { SQLiteAccountRepository(application) },
        updateGateway =
            UpdateChecker(
                manifestUrl = BuildConfig.RELEASE_MANIFEST_URL,
                artifactOriginUrl = BuildConfig.RELEASE_DOWNLOAD_ORIGIN,
                installedVersion = BuildConfig.VERSION_NAME,
                cacheDirectory = java.io.File(application.cacheDir, "updates"),
            ),
    )

    private companion object {
        const val PAGE_SIZE = 50
        const val PINNED_LIMIT = 200
        const val MAX_RENDERED_ROWS = PAGE_SIZE * 20
        const val BOOKMARK_RADIUS = 25
        const val STORAGE_ERROR_MESSAGE = "Unable to access local storage"
        const val MAX_DEBUG_EVENTS = 200
    }

    private val accountRepository: AccountRepository by lazy {
        try {
            repository
                ?: repositoryFactory?.invoke()
                ?: LegacyAccountRepository(
                    store = store ?: EntryStore(application),
                    initialEntries = initialEntries,
                )
        } catch (error: EntryStorageException) {
            throw error
        } catch (error: Exception) {
            throw EntryStorageException(
                operation = StorageOperation.LOAD,
                reason = StorageFailureReason.LOCAL_READ_FAILED,
                cause = error,
            )
        }
    }
    private val preserveLegacyEntriesSnapshot = initialEntries != null

    private val _page = MutableStateFlow(AccountPageState())
    val page: StateFlow<AccountPageState> = _page.asStateFlow()

    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()

    private val _pinnedEntries = MutableStateFlow<List<Entry>>(emptyList())
    val pinnedEntries: StateFlow<List<Entry>> = _pinnedEntries.asStateFlow()

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _notice = MutableStateFlow<StorageNotice?>(null)
    val notice: StateFlow<StorageNotice?> = _notice.asStateFlow()

    private val _importPreview = MutableStateFlow<ImportPreviewState?>(null)
    val importPreview: StateFlow<ImportPreviewState?> = _importPreview.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    private val requestGeneration = AtomicLong()
    private val importGeneration = AtomicLong()
    private val mutationSequence = AtomicLong()
    private val mutationMutex = Mutex()
    private val mutationJobs = mutableSetOf<Job>()
    private val debugEvents = mutableListOf<String>()
    private var pageJob: Job? = null
    private var importPreviewJob: Job? = null
    private var updateCheckJob: Job? = null

    init {
        if (initialEntries != null) {
            try {
                applyPage(accountRepository.page("", 0, PAGE_SIZE))
                _entries.value = initialEntries
                recordDebug("view model initialized with ${initialEntries.size} entries")
            } catch (error: Exception) {
                handleStorageFailure("load failed", error)
            }
        } else {
            recordDebug("load requested")
            requestPage("", 0, append = false, preserveOpened = false)
        }
    }

    /**
     * The currently loaded bounded page. It is retained as a compatibility property for callers
     * that predate [AccountPageState].
     */
    val visibleEntries: List<Entry>
        get() = _page.value.rows

    fun setQuery(value: String) {
        _query.value = value
        requestPage(value, 0, append = false, preserveOpened = false)
    }

    fun loadNextPage() {
        val current = _page.value
        if (current.isLoading || !current.hasNext) return
        requestPage(
            current.query,
            current.offset + current.rows.size,
            append = true,
            preserveOpened = true,
        )
    }

    fun openEntry(id: String) {
        val generation = requestGeneration.incrementAndGet()
        pageJob?.cancel()
        _query.value = ""
        _page.value =
            _page.value.copy(
                query = "",
                isLoading = true,
                openedId = id,
                openedIndex = null,
                error = null,
            )
        viewModelScope.launch(dispatcher) {
            try {
                val window = accountRepository.openWindow(id, BOOKMARK_RADIUS)
                if (generation != requestGeneration.get()) return@launch
                applyPage(
                    AccountPage(
                        entries = window.entries,
                        totalMatches = window.entries.size,
                        offset = 0,
                        hasNext = false,
                    ),
                    openedId = id,
                    openedIndex = window.targetIndex.takeIf { it >= 0 },
                )
                recordDebug("open account succeeded")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (generation == requestGeneration.get())
                    handleStorageFailure("open failed", error)
            }
        }
    }

    fun addEntry(user: String, pass: String): ValidationResult {
        recordDebug("add entry requested")
        validateEntry(user, pass)?.let {
            recordDebug("add entry rejected: ${it.message}")
            return it
        }
        val entry = Entry(user = user.trim(), pass = pass)
        persistMutation(
            operation = "save",
            action = { accountRepository.save(entry) },
        )
        return ValidationResult.Success
    }

    fun updateEntry(id: String, user: String, pass: String): ValidationResult {
        recordDebug("update entry requested")
        validateEntry(user, pass)?.let {
            recordDebug("update entry rejected: ${it.message}")
            return it
        }
        val existing = findEntry(id) ?: return ValidationResult.Success
        val updated = existing.copy(user = user.trim(), pass = pass)
        persistMutation(
            operation = "save",
            action = { accountRepository.save(updated) },
        )
        return ValidationResult.Success
    }

    fun deleteEntry(id: String) {
        recordDebug("delete entry requested")
        if (findEntry(id) == null) return
        persistMutation(
            operation = "delete",
            action = { accountRepository.delete(id) },
        )
    }

    fun togglePin(id: String) {
        recordDebug("toggle pin requested")
        val entry = findEntry(id) ?: return
        val pinned = !entry.pinned
        val updated = entry.copy(pinned = pinned)
        persistMutation(
            operation = "set pin",
            action = { accountRepository.setPinned(id, pinned) },
        )
    }

    fun copyUser(id: String, context: Context) = copyField(id, context) { it.user }

    fun copyPass(id: String, context: Context) = copyField(id, context) { it.pass }

    private fun copyField(
        id: String,
        context: Context,
        field: (Entry) -> String,
    ) {
        val entry = findEntry(id) ?: return
        recordDebug("copy entry field requested")
        clipboard.copy(context, "copy-note", field(entry))
        val now = System.currentTimeMillis()
        val updated = entry.copy(lastUsedAt = now)
        persistMutation(
            operation = "mark used",
            action = { accountRepository.markUsed(id, now) },
            onSuccess = { setNotice(StorageNotice("Copied")) },
        )
    }

    fun clearMessage() {
        clearNotice()
    }

    fun clearNotice() {
        _message.value = null
        _notice.value = null
    }

    fun checkForUpdates() {
        recordDebug("update check requested")
        val gateway = updateGateway
        if (gateway == null) {
            recordDebug("update check unavailable")
            setUpdateFailure("Update checks are unavailable.")
            return
        }
        if (updateCheckJob?.isActive == true) return
        _updateState.value = UpdateUiState.Checking
        recordDebug("update check started")
        updateCheckJob =
            viewModelScope.launch(dispatcher) {
                try {
                    when (val result = gateway.check()) {
                        is UpdateResult.NoUpdate -> {
                            _updateState.value = UpdateUiState.Idle
                            recordDebug(
                                "update check completed: no update installed_version=" +
                                    result.installedVersion
                            )
                            setNotice(StorageNotice("You're up to date."))
                        }
                        is UpdateResult.UpdateAvailable -> {
                            _updateState.value =
                                UpdateUiState.Available(
                                    manifest = result.manifest,
                                    installedVersion = BuildConfig.VERSION_NAME,
                                )
                            recordDebug("update available: version=${result.manifest.version}")
                        }
                        is UpdateResult.MetadataFailure -> {
                            recordDebug("update check failed: metadata kind=${result.kind}")
                            setUpdateFailure(result.message, result.kind)
                        }
                        else -> {
                            recordDebug("update check failed: unexpected result")
                            setUpdateFailure("The update could not be checked.")
                        }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    recordDebug("update check failed: exception=${error::class.java.simpleName}")
                    setUpdateFailure("The update could not be checked.")
                } finally {
                    updateCheckJob = null
                }
            }
    }

    fun downloadUpdate() {
        val gateway = updateGateway
        if (gateway == null) {
            recordDebug("update download ignored: gateway unavailable")
            return
        }
        val manifest = (_updateState.value as? UpdateUiState.Available)?.manifest
        if (manifest == null) {
            recordDebug("update download ignored: no update available")
            return
        }
        recordDebug("update download requested: version=${manifest.version}")
        _updateState.value = UpdateUiState.Downloading(manifest)
        recordDebug("update download started: version=${manifest.version}")
        viewModelScope.launch(dispatcher) {
            try {
                when (val result = gateway.downloadAndVerify(manifest)) {
                    is UpdateResult.VerifiedUpdate -> {
                        _updateState.value = UpdateUiState.Ready(result.manifest, result.apk)
                        recordDebug("update download succeeded: version=${result.manifest.version}")
                    }
                    is UpdateResult.DigestMismatch -> {
                        recordDebug("update download failed: digest mismatch")
                        setUpdateFailure("The update failed its integrity check and was discarded.")
                    }
                    is UpdateResult.SignatureFailure -> {
                        recordDebug("update download failed: signature reason=${result.reason}")
                        setUpdateFailure("The update signature could not be verified.")
                    }
                    is UpdateResult.DownloadFailure -> {
                        recordDebug("update download failed: transport or file error")
                        setUpdateFailure(result.message)
                    }
                    else -> {
                        recordDebug("update download failed: unexpected result")
                        setUpdateFailure("The update could not be downloaded.")
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                recordDebug("update download failed: exception=${error::class.java.simpleName}")
                setUpdateFailure("The update could not be downloaded.")
            }
        }
    }

    fun dismissUpdate() {
        _updateState.value = UpdateUiState.Idle
    }

    fun prepareImport(uri: Uri, format: FileFormat, merge: Boolean) {
        recordDebug("import preview requested: format=$format merge=$merge")
        val generation = importGeneration.incrementAndGet()
        importPreviewJob?.cancel()
        _importPreview.value = ImportPreviewState.Loading
        importPreviewJob =
            viewModelScope.launch(dispatcher) {
                try {
                    val preview = accountRepository.previewImport(uri, format)
                    if (generation != importGeneration.get()) return@launch
                    _importPreview.value =
                        ImportPreviewState.Ready(ImportPreviewModel.from(preview, format, merge))
                    recordDebug("import preview ready")
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    if (generation != importGeneration.get()) return@launch
                    val notice = storageNotice(error)
                    _importPreview.value = ImportPreviewState.Error(notice.text)
                    recordDebug("import preview failed", error)
                    setNotice(notice)
                } finally {
                    if (generation == importGeneration.get()) importPreviewJob = null
                }
            }
    }

    fun toggleImportRow(rowNumber: Int) {
        val ready = _importPreview.value as? ImportPreviewState.Ready ?: return
        val selected = ready.model.selectedRowNumbers.toMutableSet()
        if (!ready.model.rows.any { it.rowNumber == rowNumber && it.isValid }) return
        if (!selected.add(rowNumber)) selected.remove(rowNumber)
        _importPreview.value = ImportPreviewState.Ready(ready.model.selectOnly(selected))
    }

    fun selectAllImportRows() {
        val ready = _importPreview.value as? ImportPreviewState.Ready ?: return
        _importPreview.value =
            ImportPreviewState.Ready(
                ready.model.selectOnly(
                    ready.model.rows.filter(BackupImportRow::isValid).map { it.rowNumber }.toSet()
                )
            )
    }

    fun clearImportSelection() {
        val ready = _importPreview.value as? ImportPreviewState.Ready ?: return
        _importPreview.value = ImportPreviewState.Ready(ready.model.selectOnly(emptySet()))
    }

    fun setReplaceConfirmed(confirmed: Boolean) {
        val ready = _importPreview.value as? ImportPreviewState.Ready ?: return
        if (ready.model.merge) return
        _importPreview.value =
            ImportPreviewState.Ready(ready.model.withReplaceConfirmation(confirmed))
    }

    fun confirmImport() {
        val ready = _importPreview.value as? ImportPreviewState.Ready ?: return
        val model = ready.model
        if (model.selectedEntries.isEmpty() || (!model.merge && !model.replaceConfirmed)) return
        val legacyBeforeImport = if (preserveLegacyEntriesSnapshot) _entries.value else null
        _importPreview.value = ImportPreviewState.Applying(ready.summary)
        viewModelScope.launch(dispatcher) {
            try {
                val count = commitImport(model, legacyBeforeImport)
                _importPreview.value = null
                recordDebug("import succeeded: $count entries")
                setNotice(StorageNotice("Imported $count entries"))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _importPreview.value = ImportPreviewState.Error(storageNotice(error).text)
                handleStorageFailure("import failed", error)
            }
        }
    }

    fun cancelImport() {
        importGeneration.incrementAndGet()
        importPreviewJob?.cancel()
        importPreviewJob = null
        _importPreview.value = null
        recordDebug("import preview cancelled")
    }

    /** merge = false replaces the whole store; true appends imported rows in one transaction. */
    @Deprecated("Use prepareImport and confirmImport")
    @Suppress("DEPRECATION")
    fun importFrom(uri: Uri, format: FileFormat, merge: Boolean) {
        recordDebug("import requested: format=$format merge=$merge")
        viewModelScope.launch(dispatcher) {
            try {
                val preview = accountRepository.previewImport(uri, format)
                val model =
                    ImportPreviewModel.from(preview, format, merge)
                        .withReplaceConfirmation(confirmed = !merge)
                val imported = model.selectedEntries
                if (imported.isEmpty()) return@launch
                val legacyBeforeImport = if (preserveLegacyEntriesSnapshot) _entries.value else null
                val count = commitImport(model, legacyBeforeImport)
                recordDebug("import succeeded: $count entries")
                setNotice(StorageNotice("Imported $count entries"))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                handleStorageFailure("import failed", error)
            }
        }
    }

    private suspend fun commitImport(
        model: ImportPreviewModel,
        legacyBeforeImport: List<Entry>?,
    ): Int {
        val imported = model.selectedEntries.toList()
        val mutationId = mutationSequence.incrementAndGet()
        invalidatePageRequests()
        try {
            val count = mutationMutex.withLock {
                if (model.merge) {
                    accountRepository.appendAll(imported.asSequence())
                } else {
                    accountRepository.replaceAll(imported.asSequence())
                }
            }
            if (mutationId == mutationSequence.get()) {
                val refreshGeneration = invalidatePageRequests()
                _query.value = ""
                val refreshed = accountRepository.page("", 0, PAGE_SIZE)
                if (refreshGeneration == requestGeneration.get()) {
                    applyPage(refreshed)
                }
            }
            if (legacyBeforeImport != null && mutationId == mutationSequence.get()) {
                _entries.value = if (model.merge) legacyBeforeImport + imported else imported
            }
            return count
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (mutationId == mutationSequence.get()) {
                val recoveryGeneration = invalidatePageRequests()
                runCatching { reloadAfterMutation(recoveryGeneration) }
            }
            throw error
        }
    }

    fun exportTo(uri: Uri, format: FileFormat) {
        recordDebug("export requested: format=$format")
        viewModelScope.launch(dispatcher) {
            try {
                accountRepository.exportTo(uri, format)
                recordDebug("export succeeded: format=$format")
                setNotice(StorageNotice("Exported"))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                handleStorageFailure("export failed", error)
            }
        }
    }

    fun exportDebugLog(uri: Uri) {
        recordDebug("debug log export requested")
        viewModelScope.launch(dispatcher) {
            try {
                synchronized(mutationJobs) { mutationJobs.toList() }.joinAll()
                mutationMutex.withLock {
                    accountRepository.exportDebugLog(uri, debugSnapshot())
                }
                recordDebug("debug log export succeeded")
                setNotice(StorageNotice("Debug log exported"))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                recordDebug("debug log export failed", error)
                setNotice(
                    StorageNotice("Debug log could not be exported. Choose another location.")
                )
            }
        }
    }

    private fun requestPage(
        query: String,
        offset: Int,
        append: Boolean,
        preserveOpened: Boolean,
    ) {
        val generation = requestGeneration.incrementAndGet()
        _page.value =
            _page.value.copy(
                query = query,
                offset = if (append) _page.value.offset else offset,
                isLoading = true,
                openedId = if (preserveOpened) _page.value.openedId else null,
                openedIndex = if (preserveOpened) _page.value.openedIndex else null,
                error = null,
                rows = if (append) _page.value.rows else emptyList(),
            )
        pageJob?.cancel()
        pageJob =
            viewModelScope.launch(dispatcher) {
                try {
                    val result = accountRepository.page(query, offset, PAGE_SIZE)
                    if (generation != requestGeneration.get()) return@launch
                    val page =
                        if (append) {
                            val rows =
                                (_page.value.rows + result.entries).takeLast(MAX_RENDERED_ROWS)
                            result.copy(
                                entries = rows,
                                offset = result.offset + result.entries.size - rows.size,
                            )
                        } else {
                            result
                        }
                    applyPage(page, preserveOpenedId())
                    recordDebug("page loaded: ${result.entries.size} rows")
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    if (generation == requestGeneration.get())
                        handleStorageFailure("load failed", error)
                }
            }
    }

    private fun preserveOpenedId(): String? = _page.value.openedId

    private fun invalidatePageRequests(): Long {
        val generation = requestGeneration.incrementAndGet()
        pageJob?.cancel()
        return generation
    }

    private fun applyPage(
        result: AccountPage,
        openedId: String? = _page.value.openedId,
        openedIndex: Int? = _page.value.openedIndex,
    ) {
        _page.value =
            AccountPageState(
                rows = result.entries,
                query = _query.value,
                offset = result.offset,
                totalMatches = result.totalMatches,
                hasNext = result.hasNext,
                isLoading = false,
                openedId = openedId,
                openedIndex = openedIndex,
                error = null,
            )
        if (!preserveLegacyEntriesSnapshot) {
            _entries.value = result.entries
        }
        _pinnedEntries.value = accountRepository.pinned(PINNED_LIMIT)
    }

    private fun findEntry(id: String): Entry? =
        _page.value.rows.firstOrNull { it.id == id }
            ?: _pinnedEntries.value.firstOrNull { it.id == id }

    private fun persistMutation(
        operation: String,
        action: () -> Unit,
        onSuccess: () -> Unit = {},
    ) {
        recordDebug("$operation requested")
        val mutationId = mutationSequence.incrementAndGet()
        invalidatePageRequests()
        viewModelScope.launch(dispatcher) {
            try {
                mutationMutex.withLock {
                    recordDebug("$operation started")
                    action()
                    if (mutationId == mutationSequence.get()) {
                        val refreshGeneration = invalidatePageRequests()
                        reloadAfterMutation(refreshGeneration)
                    }
                    if (mutationId == mutationSequence.get()) {
                        onSuccess()
                    }
                    recordDebug("$operation succeeded")
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (mutationId == mutationSequence.get()) {
                    val recoveryGeneration = invalidatePageRequests()
                    if (!preserveLegacyEntriesSnapshot) {
                        runCatching { reloadAfterMutation(recoveryGeneration) }
                    }
                    handleStorageFailure("$operation failed", error)
                }
            }
        }
    }

    private fun reloadAfterMutation(generation: Long) {
        if (generation != requestGeneration.get()) return
        val refreshed = accountRepository.page(_page.value.query, 0, PAGE_SIZE)
        if (generation != requestGeneration.get()) return
        applyPage(refreshed, openedId = null, openedIndex = null)
        if (preserveLegacyEntriesSnapshot) {
            val compatibilityLimit = maxOf(PAGE_SIZE, _entries.value.size + 1)
            _entries.value = accountRepository.page("", 0, compatibilityLimit).entries
        }
    }

    private fun handleStorageFailure(event: String, error: Throwable) {
        recordDebug(event, error)
        val notice = storageNotice(error)
        _page.value = _page.value.copy(isLoading = false, error = notice.text)
        setNotice(notice)
    }

    private fun storageNotice(error: Throwable): StorageNotice =
        when (error) {
            is BackupImportValidationException -> StorageNotice(backupImportNoticeText(error))
            is EntryStorageException -> error.userNotice()
            else -> StorageNotice(STORAGE_ERROR_MESSAGE)
        }

    private fun setUpdateFailure(
        message: String,
        metadataFailureKind: com.copynote.app.update.MetadataFailureKind? = null,
    ) {
        _updateState.value = UpdateUiState.Failure(message, metadataFailureKind)
        setNotice(StorageNotice(message))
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
                debugLogMetadata.logLines().forEach(::appendLine)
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
