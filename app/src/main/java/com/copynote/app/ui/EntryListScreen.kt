package com.copynote.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.copynote.app.BuildConfig
import com.copynote.app.data.FileFormat
import com.copynote.app.model.Entry
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

internal object DebugLogExportAction {
    const val label = "Export app log"
    const val fileName = "copy-note-debug.log"
}

internal object QuickAccessPanel {
    const val instructions = "Pin accounts once, then tap Open, User, or Pass here."
}

private enum class Action {
    IMPORT,
    EXPORT,
}

private sealed class Step {
    data object None : Step()

    data class ChooseFormat(val action: Action) : Step()

    data class ChooseMergeMode(val format: FileFormat) : Step()
}

private sealed class EditorMode {
    data object Add : EditorMode()

    data class Edit(val entry: Entry) : EditorMode()
}

private const val PASSWORD_MASK = "••••••"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntryListScreen(viewModel: EntryListViewModel = viewModel()) {
    val context = LocalContext.current
    val query by viewModel.query.collectAsState()
    val page by viewModel.page.collectAsState()
    val notice by viewModel.notice.collectAsState()
    val entries by viewModel.entries.collectAsState()
    val pinnedEntries by viewModel.pinnedEntries.collectAsState()
    val importPreview by viewModel.importPreview.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarScope = rememberCoroutineScope()

    var step by remember { mutableStateOf<Step>(Step.None) }
    var pendingFormat by remember { mutableStateOf(FileFormat.YAML) }
    var pendingMerge by remember { mutableStateOf(false) }
    var editorMode by remember { mutableStateOf<EditorMode?>(null) }
    var editorError by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<Entry?>(null) }
    var pinnedExpanded by rememberSaveable { mutableStateOf(true) }
    var actionsMenuOpen by rememberSaveable { mutableStateOf(false) }
    var searchText by rememberSaveable { mutableStateOf(query) }
    val listState = rememberLazyListState()

    val importLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            uri?.let { viewModel.prepareImport(it, pendingFormat, pendingMerge) }
        }
    val exportLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri: Uri?
            ->
            uri?.let { viewModel.exportTo(it, pendingFormat) }
        }
    val debugLogLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) {
            uri: Uri? ->
            uri?.let(viewModel::exportDebugLog)
        }

    LaunchedEffect(notice) {
        val currentNotice = notice ?: return@LaunchedEffect
        val result =
            snackbarHostState.showSnackbar(
                message = currentNotice.text,
                actionLabel = currentNotice.action?.label,
                duration =
                    if (currentNotice.action != null) {
                        SnackbarDuration.Indefinite
                    } else {
                        SnackbarDuration.Short
                    },
            )
        if (
            result == SnackbarResult.ActionPerformed &&
                currentNotice.action == StorageRecoveryAction.IMPORT_BACKUP
        ) {
            step = Step.ChooseFormat(Action.IMPORT)
        }
        viewModel.clearNotice()
    }

    val mostRecentId =
        remember(entries) {
            entries
                .asSequence()
                .filter { it.lastUsedAt != null }
                .maxByOrNull { it.lastUsedAt!! }
                ?.id
        }
    val visible = viewModel.visibleEntries

    LaunchedEffect(query) {
        if (searchText != query) {
            searchText = query
        }
        listState.scrollToItem(0)
    }

    LaunchedEffect(searchText) {
        if (searchText == query) return@LaunchedEffect
        kotlinx.coroutines.delay(SEARCH_DEBOUNCE_MILLIS)
        viewModel.setQuery(searchText)
    }

    LaunchedEffect(page.openRequestId, page.openedIndex, page.isLoading) {
        val openedIndex = page.openedIndex
        if (!page.isLoading && page.openedId != null && openedIndex != null) {
            listState.animateScrollToItem(openedIndex)
        }
    }

    LaunchedEffect(listState, visible.size, page.hasNext, page.isLoading) {
        if (!page.hasNext || page.isLoading || visible.isEmpty()) return@LaunchedEffect
        snapshotFlow {
            isWithinPrefetchBoundary(
                lastVisibleIndex = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1,
                rowCount = visible.size,
            )
        }
            .distinctUntilChanged()
            .filter { it }
            .collect {
                viewModel.loadNextPage()
            }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Copy Note",
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                actions = {
                    IconButton(
                        onClick = {
                            editorError = null
                            editorMode = EditorMode.Add
                        }
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Add entry")
                    }
                    Box {
                        IconButton(onClick = { actionsMenuOpen = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "More actions")
                        }
                        DropdownMenu(
                            expanded = actionsMenuOpen,
                            onDismissRequest = { actionsMenuOpen = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Import") },
                                leadingIcon = {
                                    Icon(Icons.Filled.FileDownload, contentDescription = null)
                                },
                                onClick = {
                                    actionsMenuOpen = false
                                    step = Step.ChooseFormat(Action.IMPORT)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Export") },
                                leadingIcon = {
                                    Icon(Icons.Filled.FileUpload, contentDescription = null)
                                },
                                onClick = {
                                    actionsMenuOpen = false
                                    step = Step.ChooseFormat(Action.EXPORT)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Open release page") },
                                leadingIcon = {
                                    Icon(
                                        Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    actionsMenuOpen = false
                                    try {
                                        context.startActivity(
                                            Intent(
                                                    Intent.ACTION_VIEW,
                                                    Uri.parse(BuildConfig.RELEASE_PAGE_URL),
                                                )
                                                .addCategory(Intent.CATEGORY_BROWSABLE)
                                        )
                                    } catch (_: ActivityNotFoundException) {
                                        snackbarScope.launch {
                                            snackbarHostState.showSnackbar(
                                                "Could not open the release page."
                                            )
                                        }
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(ReportIssue.label) },
                                leadingIcon = {
                                    Icon(
                                        Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = null,
                                    )
                                },
                                onClick = {
                                    actionsMenuOpen = false
                                    try {
                                        context.startActivity(
                                            Intent(
                                                    Intent.ACTION_VIEW,
                                                    Uri.parse(
                                                        ReportIssue.url(
                                                            versionName = BuildConfig.VERSION_NAME,
                                                            device =
                                                                "${Build.MANUFACTURER} ${Build.MODEL}",
                                                            androidVersion =
                                                                "${Build.VERSION.RELEASE} " +
                                                                    "(SDK ${Build.VERSION.SDK_INT})",
                                                        )
                                                    ),
                                                )
                                                .addCategory(Intent.CATEGORY_BROWSABLE)
                                        )
                                    } catch (_: ActivityNotFoundException) {
                                        snackbarScope.launch {
                                            snackbarHostState.showSnackbar(
                                                "Could not open the issue form."
                                            )
                                        }
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(DebugLogExportAction.label) },
                                leadingIcon = {
                                    Icon(Icons.Filled.BugReport, contentDescription = null)
                                },
                                onClick = {
                                    actionsMenuOpen = false
                                    debugLogLauncher.launch(DebugLogExportAction.fileName)
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize().padding(horizontal = 16.dp)) {
            OutlinedTextField(
                value = searchText,
                onValueChange = { searchText = it },
                label = { Text(SearchCopy.searchLabel) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                trailingIcon =
                    if (searchText.isNotEmpty()) {
                        {
                            IconButton(onClick = { searchText = "" }) {
                                Icon(Icons.Filled.Clear, contentDescription = "Clear search")
                            }
                        }
                    } else {
                        null
                    },
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                PinnedEntriesPanel(
                    pinnedEntries = pinnedEntries,
                    currentEntryId = mostRecentId,
                    expanded = pinnedExpanded,
                    onToggle = { pinnedExpanded = !pinnedExpanded },
                    onTogglePin = { viewModel.togglePin(it.id) },
                    onCopyUser = { viewModel.copyUser(it.id, context) },
                    onCopyPass = { viewModel.copyPass(it.id, context) },
                    onJumpToEntry = { viewModel.openEntry(it.id) },
                )
                if (page.isLoading && visible.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else if (visible.isEmpty()) {
                    EmptyEntriesState(
                        hasQuery = query.isNotEmpty(),
                        onAddEntry = {
                            editorError = null
                            editorMode = EditorMode.Add
                        },
                        onClearSearch = { searchText = "" },
                    )
                } else {
                    LazyColumn(modifier = Modifier.weight(1f), state = listState) {
                        items(
                            items = visible,
                            key = { it.id },
                            contentType = { "entry" },
                        ) { entry ->
                            EntryRow(
                                entry = entry,
                                isLastUsed = entry.id == mostRecentId,
                                onTogglePin = { viewModel.togglePin(entry.id) },
                                onCopyUser = { viewModel.copyUser(entry.id, context) },
                                onCopyPass = { viewModel.copyPass(entry.id, context) },
                                onEdit = {
                                    editorError = null
                                    editorMode = EditorMode.Edit(entry)
                                },
                                onDelete = { pendingDelete = entry },
                            )
                        }
                    }
                }
            }
        }
    }

    when (val s = step) {
        is Step.ChooseFormat ->
            FormatDialog(
                onDismiss = { step = Step.None },
                onPick = { format ->
                    pendingFormat = format
                    step =
                        if (s.action == Action.IMPORT) {
                            Step.ChooseMergeMode(format)
                        } else {
                            exportLauncher.launch(
                                if (format == FileFormat.YAML) "entries.yml" else "entries.csv"
                            )
                            Step.None
                        }
                },
            )
        is Step.ChooseMergeMode ->
            MergeModeDialog(
                onDismiss = { step = Step.None },
                onPick = { merge ->
                    pendingMerge = merge
                    step = Step.None
                    importLauncher.launch(arrayOf("*/*"))
                },
            )
        Step.None -> Unit
    }

    importPreview?.let { preview ->
        ImportPreviewDialog(
            state = preview,
            onDismiss = viewModel::cancelImport,
            onConfirm = viewModel::confirmImport,
            replaceConfirmed =
                (preview as? ImportPreviewState.Ready)?.model?.replaceConfirmed == true,
            onReplaceConfirmedChange = viewModel::setReplaceConfirmed,
            onToggleRow = viewModel::toggleImportRow,
            onSelectAll = viewModel::selectAllImportRows,
            onClearSelection = viewModel::clearImportSelection,
        )
    }

    editorMode?.let { mode ->
        val entry = (mode as? EditorMode.Edit)?.entry
        EntryEditorDialog(
            initial = entry,
            errorMessage = editorError,
            onDismiss = {
                editorError = null
                editorMode = null
            },
            onSave = { user, pass ->
                val result =
                    if (entry == null) {
                        viewModel.addEntry(user, pass)
                    } else {
                        viewModel.updateEntry(entry.id, user, pass)
                    }
                when (result) {
                    ValidationResult.Success -> {
                        editorError = null
                        editorMode = null
                    }
                    is ValidationResult.Invalid -> editorError = result.message
                }
            },
        )
    }

    pendingDelete?.let { entry ->
        DeleteConfirmationDialog(
            entry = entry,
            onDismiss = { pendingDelete = null },
            onConfirm = {
                viewModel.deleteEntry(entry.id)
                pendingDelete = null
            },
        )
    }
}

@Composable
private fun PinnedEntriesPanel(
    pinnedEntries: List<Entry>,
    currentEntryId: String?,
    expanded: Boolean,
    onToggle: () -> Unit,
    onTogglePin: (Entry) -> Unit,
    onCopyUser: (Entry) -> Unit,
    onCopyPass: (Entry) -> Unit,
    onJumpToEntry: (Entry) -> Unit,
) {
    val expansionState = if (expanded) "expanded" else "collapsed"
    Surface(
        modifier = Modifier.fillMaxWidth().animateContentSize(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 2.dp,
    ) {
        Column {
            Row(
                modifier =
                    Modifier.fillMaxWidth()
                        .clickable(onClick = onToggle)
                        .semantics {
                            role = Role.Button
                            stateDescription = expansionState
                            contentDescription =
                                "Quick access, ${pinnedEntries.size} pinned accounts, " +
                                    "$expansionState. Double tap to toggle."
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.PushPin, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Quick access (${pinnedEntries.size})",
                    modifier = Modifier.weight(1f),
                    fontWeight = FontWeight.Medium,
                )
                Icon(
                    imageVector =
                        if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = null,
                )
            }
            if (expanded) {
                if (pinnedEntries.isEmpty()) {
                    Text(
                        text = QuickAccessPanel.instructions,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    val panelListState = rememberLazyListState()
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 360.dp).padding(bottom = 8.dp),
                        state = panelListState,
                    ) {
                        items(pinnedEntries, key = { it.id }) { entry ->
                            PinnedEntryRow(
                                entry = entry,
                                isCurrent = entry.id == currentEntryId,
                                onTogglePin = { onTogglePin(entry) },
                                onCopyUser = { onCopyUser(entry) },
                                onCopyPass = { onCopyPass(entry) },
                                onJumpToEntry = { onJumpToEntry(entry) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PinnedEntryRow(
    entry: Entry,
    isCurrent: Boolean,
    onTogglePin: () -> Unit,
    onCopyUser: () -> Unit,
    onCopyPass: () -> Unit,
    onJumpToEntry: () -> Unit,
) {
    Row(
        modifier =
            Modifier.fillMaxWidth()
                .semantics {
                    stateDescription = if (isCurrent) "Current account" else ""
                }
                .padding(horizontal = 8.dp, vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = entry.user,
            color =
                if (isCurrent) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(
            onClick = onCopyUser,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                Icons.Filled.Person,
                contentDescription = "Copy user ${entry.user}",
                modifier = Modifier.size(18.dp),
            )
        }
        IconButton(
            onClick = onCopyPass,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                Icons.Filled.ContentCopy,
                contentDescription = "Copy password for ${entry.user}",
                modifier = Modifier.size(18.dp),
            )
        }
        IconButton(
            onClick = onJumpToEntry,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                Icons.AutoMirrored.Filled.OpenInNew,
                contentDescription = "Open ${entry.user}",
                modifier = Modifier.size(18.dp),
            )
        }
        IconButton(
            onClick = onTogglePin,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(
                Icons.Filled.PushPin,
                contentDescription = "Unpin ${entry.user}",
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun FormatDialog(onDismiss: () -> Unit, onPick: (FileFormat) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose file format") },
        text = { Text("YAML preserves pin state; CSV is spreadsheet-friendly.") },
        confirmButton = { TextButton(onClick = { onPick(FileFormat.YAML) }) { Text("YAML") } },
        dismissButton = { TextButton(onClick = { onPick(FileFormat.CSV) }) { Text("CSV") } },
    )
}

@Composable
private fun MergeModeDialog(onDismiss: () -> Unit, onPick: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import mode") },
        text = { Text("Replace the current list, or merge with it?") },
        confirmButton = { TextButton(onClick = { onPick(false) }) { Text("Replace") } },
        dismissButton = { TextButton(onClick = { onPick(true) }) { Text("Merge") } },
    )
}

@Composable
private fun ImportPreviewDialog(
    state: ImportPreviewState,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    replaceConfirmed: Boolean,
    onReplaceConfirmedChange: (Boolean) -> Unit,
    onToggleRow: (Int) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
) {
    val isApplying = state is ImportPreviewState.Applying
    val ready = state as? ImportPreviewState.Ready
    val canConfirm =
        ready != null && ready.summary.selectedCount > 0 && (ready.model.merge || replaceConfirmed)
    AlertDialog(
        onDismissRequest = { if (!isApplying) onDismiss() },
        title = {
            Text(
                when (state) {
                    is ImportPreviewState.Applying -> "Importing backup"
                    is ImportPreviewState.Error -> "Backup could not be reviewed"
                    else -> "Review backup import"
                }
            )
        },
        text = {
            when (state) {
                ImportPreviewState.Loading -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("Validating the selected backup…")
                    }
                }
                is ImportPreviewState.Ready ->
                    ImportPreviewSummaryText(
                        model = state.model,
                        replaceConfirmed = replaceConfirmed,
                        onReplaceConfirmedChange = onReplaceConfirmedChange,
                        onToggleRow = onToggleRow,
                        onSelectAll = onSelectAll,
                        onClearSelection = onClearSelection,
                    )
                is ImportPreviewState.Applying -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(12.dp))
                        Text("Saving the validated accounts…")
                    }
                }
                is ImportPreviewState.Error -> Text(state.message)
            }
        },
        confirmButton = {
            when (state) {
                is ImportPreviewState.Ready -> {
                    TextButton(onClick = onConfirm, enabled = canConfirm) {
                        Text(if (state.summary.merge) "Merge" else "Replace")
                    }
                }
                is ImportPreviewState.Error -> {
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
                else -> Unit
            }
        },
        dismissButton = {
            if (!isApplying && state !is ImportPreviewState.Error) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

private const val MAX_IMPORT_PREVIEW_ROWS = 200

@Composable
private fun ImportPreviewSummaryText(
    model: ImportPreviewModel,
    replaceConfirmed: Boolean,
    onReplaceConfirmedChange: (Boolean) -> Unit,
    onToggleRow: (Int) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
) {
    val summary = model.summary
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(summary.summary)
        Text("Valid rows: ${summary.importCount}  •  Invalid rows: ${summary.invalidCount}")
        Text("Selected rows: ${summary.selectedCount}")
        Text("Current accounts: ${summary.currentCount}")
        Text("Projected accounts: ${summary.resultCount}")
        Text(
            "CSV columns: user, pass, pinned (optional), lastUsedAt (optional). " +
                "Passwords are never shown in this preview."
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onSelectAll) { Text("Select all valid") }
            TextButton(onClick = onClearSelection) { Text("Clear selection") }
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(
                items = model.rows.take(MAX_IMPORT_PREVIEW_ROWS),
                key = { it.rowNumber },
                contentType = { if (it.isValid) "valid-import-row" else "invalid-import-row" },
            ) { row ->
                ImportPreviewRow(
                    row = row,
                    selected = row.rowNumber in model.selectedRowNumbers,
                    onToggle = { onToggleRow(row.rowNumber) },
                )
            }
        }
        if (model.rows.size > MAX_IMPORT_PREVIEW_ROWS) {
            Text(
                "Showing the first $MAX_IMPORT_PREVIEW_ROWS rows. " +
                    "${model.rows.size - MAX_IMPORT_PREVIEW_ROWS} more rows are included in totals."
            )
        }
        if (!model.merge) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = replaceConfirmed,
                    onCheckedChange = onReplaceConfirmedChange,
                )
                Text(
                    "I understand Replace will delete the current account set before " +
                        "importing selected rows."
                )
            }
        }
    }
}

@Composable
private fun ImportPreviewRow(
    row: com.copynote.app.data.BackupImportRow,
    selected: Boolean,
    onToggle: () -> Unit,
) {
    if (row.isValid) {
        Row(
            modifier =
                Modifier.fillMaxWidth().semantics {
                    contentDescription =
                        "Imported row ${row.rowNumber}, ${row.entry?.user}, " +
                            if (selected) "selected" else "not selected"
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = selected, onCheckedChange = { onToggle() })
            Text(
                text = "Row ${row.rowNumber}: ${row.entry?.user}",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text("Valid", color = MaterialTheme.colorScheme.primary)
        }
    } else {
        val issue = row.issue
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                Icons.Filled.Warning,
                contentDescription = "Invalid imported row",
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 2.dp, end = 8.dp),
            )
            Column {
                Text("Row ${row.rowNumber}: not imported", fontWeight = FontWeight.Medium)
                Text(
                    backupImportIssueText(issue),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

private fun backupImportIssueText(issue: com.copynote.app.data.BackupImportIssue?): String {
    if (issue == null) return "This row is invalid."
    val column = issue.column?.let { " ($it)" }.orEmpty()
    return when (issue.reason) {
        com.copynote.app.data.BackupImportValidationReason.BLANK_REQUIRED_FIELD ->
            "Blank required field$column."
        com.copynote.app.data.BackupImportValidationReason.MALFORMED_ROW -> "Malformed row$column."
        else -> "Invalid backup data$column."
    }
}

@Composable
private fun EntryRow(
    entry: Entry,
    isLastUsed: Boolean,
    onTogglePin: () -> Unit,
    onCopyUser: () -> Unit,
    onCopyPass: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var revealed by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        colors =
            CardDefaults.cardColors(
                containerColor =
                    if (isLastUsed) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    }
            ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        entry.user,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (revealed) entry.pass else PASSWORD_MASK,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (isLastUsed) {
                        Text(
                            text = "Recently used",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                IconButton(onClick = { revealed = !revealed }) {
                    Icon(
                        if (revealed) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (revealed) "Hide password" else "Reveal password",
                    )
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onCopyUser) {
                    Icon(Icons.Filled.Person, contentDescription = "Copy user")
                }
                IconButton(onClick = onCopyPass) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = "Copy pass")
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Filled.Edit, contentDescription = "Edit entry")
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "Delete entry",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
                IconButton(onClick = onTogglePin) {
                    Icon(
                        if (entry.pinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                        contentDescription =
                            if (entry.pinned) "Unpin ${entry.user} from quick access"
                            else "Pin ${entry.user} for quick access",
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyEntriesState(
    hasQuery: Boolean,
    onAddEntry: () -> Unit,
    onClearSearch: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = if (hasQuery) Icons.Filled.SearchOff else Icons.Filled.AccountCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(56.dp),
            )
            Text(
                text = if (hasQuery) "No matching accounts" else "No accounts saved yet",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text =
                    if (hasQuery) {
                        "Try a different search or clear the current filter."
                    } else {
                        "Add an account or import a backup to get started."
                    },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hasQuery) {
                OutlinedButton(onClick = onClearSearch) {
                    Icon(Icons.Filled.Clear, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Clear search")
                }
            } else {
                Button(onClick = onAddEntry) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Add account")
                }
            }
        }
    }
}

@Composable
private fun DeleteConfirmationDialog(entry: Entry, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete entry?") },
        text = { Text("Delete the entry for ${entry.user}? This cannot be undone.") },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors =
                    ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) {
                Text("Delete")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
