package com.example.ui.notes

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.auth.signOut
import com.example.data.Note
import com.example.data.NotesRepository
import com.example.data.SyncStatus
import com.example.i18n.UiText
import com.example.security.LockAuthMethod
import com.example.security.NoteLockRepository
import com.example.settings.AppSettings
import com.example.settings.AppSettingsRepository
import com.example.settings.NoteSortOrder
import com.example.settings.NotesBackupManager
import com.example.ui.NoteEditorDraft
import com.example.ui.NotesBrowserState
import com.example.ui.NotesFeedUiState
import com.example.ui.NotesFilter
import com.example.ui.NotesViewModel
import com.example.ui.components.AccountSyncBottomSheet
import com.example.ui.components.CloudSyncPill
import com.example.ui.components.NoteCard
import com.example.ui.components.UserAvatarButton
import com.example.ui.security.LockFlowOverlay
import com.example.ui.settings.SettingsScreen
import com.example.ui.settings.resolveBackupLocationLabel
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun NotesWorkspaceScreen(
    user: FirebaseUser,
    appSettings: AppSettings,
    settingsRepository: AppSettingsRepository,
) {
    val currentUserId = user.uid
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val notesViewModel: NotesViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                NotesViewModel(
                    repository = NotesRepository(db),
                    lockRepository = NoteLockRepository(app, db),
                    currentUserId = currentUserId,
                )
            }
        },
    )

    val feedState by notesViewModel.feedState.collectAsStateWithLifecycle()
    val browserState by notesViewModel.browserState.collectAsStateWithLifecycle()
    val editorDraft by notesViewModel.editorDraft.collectAsStateWithLifecycle()
    val lockSecurityState by notesViewModel.lockSecurityState.collectAsStateWithLifecycle()
    val lockDialogFlow by notesViewModel.lockDialogFlow.collectAsStateWithLifecycle()
    val lastSyncError by notesViewModel.lastSyncError.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var showAccountSheet by remember { mutableStateOf(false) }
    var showSettingsScreen by remember { mutableStateOf(false) }
    var notePendingDelete by remember { mutableStateOf<Note?>(null) }

    val currentAutoLockTimeout by rememberUpdatedState(appSettings.autoLockTimeout)
    val currentContext by rememberUpdatedState(context)

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, notesViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> notesViewModel.onAppBackgrounded(currentAutoLockTimeout)
                Lifecycle.Event.ON_START -> notesViewModel.onAppForegrounded(currentAutoLockTimeout)
                Lifecycle.Event.ON_RESUME -> notesViewModel.refreshSecurityCapabilities()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(appSettings.autoSyncEnabled) {
        notesViewModel.setNetworkSyncEnabled(appSettings.autoSyncEnabled, notifyUser = false)
    }

    // Record real sync completion timestamp only when Firestore confirms live server sync
    LaunchedEffect(feedState, appSettings.autoSyncEnabled) {
        val success = feedState as? NotesFeedUiState.Success ?: return@LaunchedEffect
        val data = success.data
        if (appSettings.autoSyncEnabled && !data.hasPendingWrites && !data.isFromCache) {
            settingsRepository.recordSuccessfulSync(System.currentTimeMillis())
        }
    }

    LaunchedEffect(notesViewModel) {
        notesViewModel.events.collect { uiText ->
            snackbarHostState.showSnackbar(uiText.asString(currentContext))
        }
    }

    val allNotes = (feedState as? NotesFeedUiState.Success)?.data?.notes.orEmpty()
    val syncStatus = (feedState as? NotesFeedUiState.Success)?.data?.syncStatus ?: SyncStatus.SYNCING

    val handleToggleLock: (Note) -> Unit = remember(notesViewModel) {
        { note ->
            if (note.locked) {
                notesViewModel.requestUnlockNote(note)
            } else {
                notesViewModel.requestLockNote(note)
            }
        }
    }

    val handleDeleteFromList: (Note) -> Unit = remember(notesViewModel, appSettings.confirmBeforeDelete) {
        { note ->
            if (note.locked) {
                notesViewModel.requestDeleteNote(note)
            } else if (appSettings.confirmBeforeDelete) {
                notePendingDelete = note
            } else {
                notesViewModel.requestDeleteNote(note)
            }
        }
    }

    val handleToggleLayoutMode: () -> Unit = remember(scope, settingsRepository, appSettings.defaultGridView) {
        {
            scope.launch {
                settingsRepository.setDefaultGridView(!appSettings.defaultGridView)
            }
        }
    }

    val handleOpenNewNote: () -> Unit = remember(notesViewModel, appSettings.defaultPaperTintKey) {
        { notesViewModel.openNewNote(defaultColorKey = appSettings.defaultPaperTintKey) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (showSettingsScreen) {
            SettingsScreen(
                user = user,
                appSettings = appSettings,
                securityState = lockSecurityState,
                syncStatus = syncStatus,
                lastSyncError = lastSyncError,
                notes = allNotes,
                snackbarHostState = snackbarHostState,
                onBack = { showSettingsScreen = false },
                onSelectThemeMode = { mode ->
                    scope.launch { settingsRepository.setThemeMode(mode) }
                },
                onSelectLanguage = { language ->
                    scope.launch { settingsRepository.setLanguage(language) }
                },
                onCreatePin = notesViewModel::openSetupPinFlow,
                onChangePin = notesViewModel::openChangePinFlow,
                onToggleBiometric = { enabled ->
                    notesViewModel.requestUpdateAuthPreferences(
                        authMethod = if (enabled) LockAuthMethod.BIOMETRIC_AND_PIN else LockAuthMethod.PIN_ONLY,
                        biometricEnabled = enabled,
                    )
                },
                onSelectAuthMethod = { method ->
                    notesViewModel.requestUpdateAuthPreferences(
                        authMethod = method,
                        biometricEnabled = method == LockAuthMethod.BIOMETRIC_AND_PIN,
                    )
                },
                onSelectAutoLockTimeout = { timeout ->
                    scope.launch { settingsRepository.setAutoLockTimeout(timeout) }
                },
                onSelectSortOrder = { order ->
                    scope.launch { settingsRepository.setSortOrder(order) }
                },
                onToggleConfirmDelete = { enabled ->
                    scope.launch { settingsRepository.setConfirmBeforeDelete(enabled) }
                },
                onSelectDefaultGridView = { isGrid ->
                    scope.launch { settingsRepository.setDefaultGridView(isGrid) }
                },
                onSelectDefaultPaperTint = { tint ->
                    scope.launch { settingsRepository.setDefaultPaperTint(tint) }
                },
                onToggleAutoSync = { enabled ->
                    scope.launch { settingsRepository.setAutoSyncEnabled(enabled) }
                    notesViewModel.setNetworkSyncEnabled(enabled, notifyUser = true)
                },
                onSyncNow = {
                    notesViewModel.retryObservation()
                    notesViewModel.emitMessage(UiText.Resource(R.string.msg_syncing_cloud))
                },
                onExportBackupUri = { uri ->
                    scope.launch {
                        val locationLabel = withContext(Dispatchers.IO) {
                            resolveBackupLocationLabel(currentContext, uri)
                        }
                        val exportResult = withContext(Dispatchers.IO) {
                            runCatching {
                                val bytes = NotesBackupManager.exportToJson(allNotes)
                                    .toByteArray(Charsets.UTF_8)
                                currentContext.contentResolver.openOutputStream(uri)?.use { stream ->
                                    stream.write(bytes)
                                    stream.flush()
                                } ?: error("Unable to write to target URI")
                                bytes.size.toLong()
                            }
                        }
                        val now = System.currentTimeMillis()
                        exportResult.onSuccess { byteSize ->
                            settingsRepository.recordBackupResult(
                                timestampMillis = now,
                                success = true,
                                sizeBytes = byteSize,
                                location = locationLabel,
                            )
                            notesViewModel.emitMessage(
                                UiText.Resource(R.string.msg_backup_saved, listOf(allNotes.size))
                            )
                        }.onFailure {
                            settingsRepository.recordBackupResult(
                                timestampMillis = now,
                                success = false,
                                sizeBytes = 0L,
                                location = locationLabel,
                            )
                            notesViewModel.emitMessage(UiText.Resource(R.string.msg_backup_failed))
                        }
                    }
                },
                onImportBackupUri = { uri ->
                    scope.launch {
                        val parseResult = withContext(Dispatchers.IO) {
                            runCatching {
                                val text = currentContext.contentResolver.openInputStream(uri)?.use { stream ->
                                    stream.bufferedReader(Charsets.UTF_8).readText()
                                } ?: error("Unable to read backup URI")
                                NotesBackupManager.parseFromJson(text).getOrThrow()
                            }
                        }
                        parseResult.onSuccess { records ->
                            notesViewModel.restoreNotesFromBackup(records)
                        }.onFailure {
                            notesViewModel.emitMessage(UiText.Resource(R.string.msg_restore_invalid))
                        }
                    }
                },
            )
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isExpandedLayout = maxWidth >= 840.dp

                if (isExpandedLayout) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background),
                    ) {
                        Box(
                            modifier = Modifier
                                .width(380.dp)
                                .fillMaxHeight(),
                        ) {
                            NotesListPane(
                                user = user,
                                feedState = feedState,
                                browserState = browserState,
                                isGridView = appSettings.defaultGridView,
                                sortOrder = appSettings.sortOrder,
                                autoSyncEnabled = appSettings.autoSyncEnabled,
                                selectedNoteId = editorDraft?.noteId,
                                snackbarHostState = snackbarHostState,
                                onSearchQueryChanged = notesViewModel::onSearchQueryChanged,
                                onFilterSelected = notesViewModel::onFilterSelected,
                                onTagSelected = notesViewModel::onTagSelected,
                                onToggleLayoutMode = handleToggleLayoutMode,
                                onOpenSettings = { showSettingsScreen = true },
                                onAccountClick = { showAccountSheet = true },
                                onNewNoteClick = handleOpenNewNote,
                                onNoteClick = notesViewModel::requestOpenNote,
                                onTogglePin = notesViewModel::toggleNotePinned,
                                onToggleArchive = notesViewModel::toggleNoteArchived,
                                onToggleLock = handleToggleLock,
                                onDeleteNote = handleDeleteFromList,
                                onRetry = notesViewModel::retryObservation,
                            )
                        }

                        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        ) {
                            val activeDraft = editorDraft
                            if (activeDraft != null) {
                                val matchingNote = activeDraft.noteId?.let { id ->
                                    allNotes.firstOrNull { it.id == id }
                                }
                                NoteEditorScreen(
                                    draft = activeDraft,
                                    showBackButton = false,
                                    onBack = notesViewModel::closeEditor,
                                    onTitleChange = notesViewModel::updateDraftTitle,
                                    onContentChange = notesViewModel::updateDraftContent,
                                    onTogglePin = notesViewModel::toggleDraftPinned,
                                    onToggleArchive = notesViewModel::toggleDraftArchived,
                                    onColorSelected = notesViewModel::updateDraftColor,
                                    onAddTag = notesViewModel::addDraftTag,
                                    onRemoveTag = notesViewModel::removeDraftTag,
                                    onDeleteConfirmed = notesViewModel::deleteActiveDraft,
                                    onToggleLock = matchingNote?.let { note -> { handleToggleLock(note) } },
                                    confirmBeforeDelete = appSettings.confirmBeforeDelete,
                                )
                            } else {
                                ExpandedEditorPlaceholder(onNewNoteClick = handleOpenNewNote)
                            }
                        }
                    }
                } else {
                    val activeDraft = editorDraft
                    if (activeDraft != null) {
                        val matchingNote = activeDraft.noteId?.let { id ->
                            allNotes.firstOrNull { it.id == id }
                        }
                        NoteEditorScreen(
                            draft = activeDraft,
                            showBackButton = true,
                            onBack = notesViewModel::closeEditor,
                            onTitleChange = notesViewModel::updateDraftTitle,
                            onContentChange = notesViewModel::updateDraftContent,
                            onTogglePin = notesViewModel::toggleDraftPinned,
                            onToggleArchive = notesViewModel::toggleDraftArchived,
                            onColorSelected = notesViewModel::updateDraftColor,
                            onAddTag = notesViewModel::addDraftTag,
                            onRemoveTag = notesViewModel::removeDraftTag,
                            onDeleteConfirmed = notesViewModel::deleteActiveDraft,
                            onToggleLock = matchingNote?.let { note -> { handleToggleLock(note) } },
                            confirmBeforeDelete = appSettings.confirmBeforeDelete,
                        )
                    } else {
                        NotesListPane(
                            user = user,
                            feedState = feedState,
                            browserState = browserState,
                            isGridView = appSettings.defaultGridView,
                            sortOrder = appSettings.sortOrder,
                            autoSyncEnabled = appSettings.autoSyncEnabled,
                            selectedNoteId = null,
                            snackbarHostState = snackbarHostState,
                            onSearchQueryChanged = notesViewModel::onSearchQueryChanged,
                            onFilterSelected = notesViewModel::onFilterSelected,
                            onTagSelected = notesViewModel::onTagSelected,
                            onToggleLayoutMode = handleToggleLayoutMode,
                            onOpenSettings = { showSettingsScreen = true },
                            onAccountClick = { showAccountSheet = true },
                            onNewNoteClick = handleOpenNewNote,
                            onNoteClick = notesViewModel::requestOpenNote,
                            onTogglePin = notesViewModel::toggleNotePinned,
                            onToggleArchive = notesViewModel::toggleNoteArchived,
                            onToggleLock = handleToggleLock,
                            onDeleteNote = handleDeleteFromList,
                            onRetry = notesViewModel::retryObservation,
                        )
                    }
                }
            }
        }

        val activeLockFlow = lockDialogFlow
        if (activeLockFlow != null) {
            LockFlowOverlay(
                flow = activeLockFlow,
                securityState = lockSecurityState,
                onDismiss = notesViewModel::dismissLockDialog,
                onSubmitNewPin = notesViewModel::submitNewPin,
                onSubmitPinAuth = notesViewModel::submitPinForAuthentication,
                onBiometricSuccess = notesViewModel::onBiometricAuthSucceeded,
                onBiometricError = notesViewModel::onBiometricAuthError,
                onSubmitChangePin = notesViewModel::submitChangePin,
            )
        }
    }

    val pendingDelete = notePendingDelete
    if (pendingDelete != null) {
        AlertDialog(
            onDismissRequest = { notePendingDelete = null },
            title = { Text(stringResource(R.string.editor_delete_dialog_title)) },
            text = { Text(stringResource(R.string.editor_delete_dialog_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        notePendingDelete = null
                        notesViewModel.requestDeleteNote(pendingDelete)
                    },
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { notePendingDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showAccountSheet) {
        AccountSyncBottomSheet(
            user = user,
            syncStatus = if (appSettings.autoSyncEnabled) syncStatus else SyncStatus.OFFLINE,
            totalNotes = allNotes.size,
            onDismiss = { showAccountSheet = false },
            onOpenSettings = {
                showAccountSheet = false
                showSettingsScreen = true
            },
            onSignOutClick = {
                showAccountSheet = false
                notesViewModel.closeEditor()
                notesViewModel.expireLockSession()
                signOut(credentialManager = credentialManager, scope = scope)
            },
        )
    }
}

@Composable
private fun NotesListPane(
    user: FirebaseUser,
    feedState: NotesFeedUiState,
    browserState: NotesBrowserState,
    isGridView: Boolean,
    sortOrder: NoteSortOrder,
    autoSyncEnabled: Boolean,
    selectedNoteId: String?,
    snackbarHostState: SnackbarHostState,
    onSearchQueryChanged: (String) -> Unit,
    onFilterSelected: (NotesFilter) -> Unit,
    onTagSelected: (String?) -> Unit,
    onToggleLayoutMode: () -> Unit,
    onOpenSettings: () -> Unit,
    onAccountClick: () -> Unit,
    onNewNoteClick: () -> Unit,
    onNoteClick: (Note) -> Unit,
    onTogglePin: (Note) -> Unit,
    onToggleArchive: (Note) -> Unit,
    onToggleLock: (Note) -> Unit,
    onDeleteNote: (Note) -> Unit,
    onRetry: () -> Unit,
) {
    val allNotes = (feedState as? NotesFeedUiState.Success)?.data?.notes.orEmpty()
    val rawSyncStatus = (feedState as? NotesFeedUiState.Success)?.data?.syncStatus ?: SyncStatus.SYNCING
    val syncStatus = if (autoSyncEnabled) rawSyncStatus else SyncStatus.OFFLINE

    val availableTags by remember(allNotes) {
        derivedStateOf {
            allNotes.asSequence()
                .filter { !it.archived }
                .flatMap { it.tags.asSequence() }
                .distinct()
                .sorted()
                .toList()
        }
    }

    val filteredNotes by remember(allNotes, browserState, sortOrder) {
        derivedStateOf {
            val query = browserState.searchQuery.trim()
            val comparator: Comparator<Note> = when (sortOrder) {
                NoteSortOrder.UPDATED_DESC -> compareByDescending<Note> { it.pinned }
                    .thenByDescending { it.effectiveTimestamp }
                NoteSortOrder.CREATED_DESC -> compareByDescending<Note> { it.pinned }
                    .thenByDescending { it.createdAt ?: it.updatedAt }
                NoteSortOrder.TITLE_ASC -> compareByDescending<Note> { it.pinned }
                    .thenBy { it.title.isBlank() }
                    .thenBy { it.title.lowercase() }
                    .thenByDescending { it.effectiveTimestamp }
            }
            allNotes.filter { note ->
                val matchesTab = when (browserState.selectedFilter) {
                    NotesFilter.ALL -> !note.archived
                    NotesFilter.PINNED -> !note.archived && note.pinned
                    NotesFilter.ARCHIVED -> note.archived
                }
                val matchesTag = browserState.selectedTag == null ||
                    note.tags.any { it.equals(browserState.selectedTag, ignoreCase = true) }
                val matchesQuery = query.isEmpty() ||
                    note.title.contains(query, ignoreCase = true) ||
                    (!note.locked && note.content.contains(query, ignoreCase = true)) ||
                    note.tags.any { it.contains(query, ignoreCase = true) }
                matchesTab && matchesTag && matchesQuery
            }.sortedWith(comparator)
        }
    }

    val pinnedNotes = remember(filteredNotes, browserState.selectedFilter) {
        if (browserState.selectedFilter == NotesFilter.ALL) {
            filteredNotes.filter { it.pinned }
        } else {
            emptyList()
        }
    }

    val otherNotes = remember(filteredNotes, browserState.selectedFilter) {
        if (browserState.selectedFilter == NotesFilter.ALL) {
            filteredNotes.filterNot { it.pinned }
        } else {
            filteredNotes
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNewNoteClick,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(18.dp),
                icon = {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = null,
                    )
                },
                text = {
                    Text(
                        text = stringResource(R.string.new_note_fab),
                        style = MaterialTheme.typography.labelLarge,
                    )
                },
                modifier = Modifier.testTag("new_note_fab"),
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Editorial Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    CloudSyncPill(syncStatus = syncStatus)
                }

                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("settings_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Settings,
                        contentDescription = stringResource(R.string.settings_cd),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                IconButton(
                    onClick = onToggleLayoutMode,
                    modifier = Modifier.testTag("layout_toggle_button"),
                ) {
                    Icon(
                        imageVector = if (isGridView) Icons.Outlined.ViewAgenda else Icons.Outlined.GridView,
                        contentDescription = stringResource(
                            if (isGridView) R.string.toggle_layout_list_cd else R.string.toggle_layout_grid_cd
                        ),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                UserAvatarButton(
                    user = user,
                    onClick = onAccountClick,
                )
            }

            // Minimalist Search Input
            OutlinedTextField(
                value = browserState.searchQuery,
                onValueChange = onSearchQueryChanged,
                placeholder = {
                    Text(
                        text = stringResource(R.string.search_notes_placeholder),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                },
                trailingIcon = {
                    if (browserState.searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchQueryChanged("") },
                            modifier = Modifier.testTag("clear_search_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.clear_search_cd),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp)
                    .testTag("search_notes_input"),
            )

            // Filter Chips Row
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    MinimalFilterChip(
                        label = stringResource(R.string.filter_all),
                        selected = browserState.selectedFilter == NotesFilter.ALL && browserState.selectedTag == null,
                        onClick = {
                            onFilterSelected(NotesFilter.ALL)
                            if (browserState.selectedTag != null) onTagSelected(null)
                        },
                        testTag = "filter_chip_all",
                    )
                }
                item {
                    MinimalFilterChip(
                        label = stringResource(R.string.filter_pinned),
                        selected = browserState.selectedFilter == NotesFilter.PINNED,
                        onClick = { onFilterSelected(NotesFilter.PINNED) },
                        testTag = "filter_chip_pinned",
                    )
                }
                item {
                    MinimalFilterChip(
                        label = stringResource(R.string.filter_archived),
                        selected = browserState.selectedFilter == NotesFilter.ARCHIVED,
                        onClick = { onFilterSelected(NotesFilter.ARCHIVED) },
                        testTag = "filter_chip_archived",
                    )
                }
                items(availableTags, key = { "tag_$it" }) { tag ->
                    MinimalFilterChip(
                        label = "#$tag",
                        selected = browserState.selectedTag == tag,
                        onClick = {
                            if (browserState.selectedFilter == NotesFilter.ARCHIVED) {
                                onFilterSelected(NotesFilter.ALL)
                            }
                            onTagSelected(tag)
                        },
                        testTag = "filter_tag_$tag",
                    )
                }
            }

            // Content Area
            when (feedState) {
                is NotesFeedUiState.Loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 2.5.dp,
                        )
                    }
                }

                is NotesFeedUiState.Error -> {
                    ErrorFeedState(
                        message = feedState.message.asComposableString(),
                        onRetry = onRetry,
                    )
                }

                is NotesFeedUiState.Success -> {
                    if (filteredNotes.isEmpty()) {
                        EmptyNotesState(
                            filter = browserState.selectedFilter,
                            hasQuery = browserState.searchQuery.isNotBlank() || browserState.selectedTag != null,
                        )
                    } else if (isGridView) {
                        LazyVerticalStaggeredGrid(
                            columns = StaggeredGridCells.Fixed(2),
                            contentPadding = PaddingValues(
                                start = 16.dp,
                                end = 16.dp,
                                top = 8.dp,
                                bottom = 96.dp,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalItemSpacing = 10.dp,
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            if (pinnedNotes.isNotEmpty()) {
                                item(span = StaggeredGridItemSpan.FullLine) {
                                    SectionLabel(stringResource(R.string.section_pinned))
                                }
                                items(pinnedNotes, key = { it.id }) { note ->
                                    NoteCard(
                                        note = note,
                                        isSelected = note.id == selectedNoteId,
                                        isCompactGrid = true,
                                        onClick = { onNoteClick(note) },
                                        onTogglePin = { onTogglePin(note) },
                                        onToggleArchive = { onToggleArchive(note) },
                                        onToggleLock = { onToggleLock(note) },
                                        onDelete = { onDeleteNote(note) },
                                    )
                                }
                                if (otherNotes.isNotEmpty()) {
                                    item(span = StaggeredGridItemSpan.FullLine) {
                                        SectionLabel(
                                            text = stringResource(R.string.section_other),
                                            modifier = Modifier.padding(top = 8.dp),
                                        )
                                    }
                                }
                            }
                            items(otherNotes, key = { it.id }) { note ->
                                NoteCard(
                                    note = note,
                                    isSelected = note.id == selectedNoteId,
                                    isCompactGrid = true,
                                    onClick = { onNoteClick(note) },
                                    onTogglePin = { onTogglePin(note) },
                                    onToggleArchive = { onToggleArchive(note) },
                                    onToggleLock = { onToggleLock(note) },
                                    onDelete = { onDeleteNote(note) },
                                )
                            }
                        }
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(
                                start = 20.dp,
                                end = 20.dp,
                                top = 8.dp,
                                bottom = 96.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            if (pinnedNotes.isNotEmpty()) {
                                item(key = "header_pinned") {
                                    SectionLabel(stringResource(R.string.section_pinned))
                                }
                                items(pinnedNotes, key = { it.id }) { note ->
                                    NoteCard(
                                        note = note,
                                        isSelected = note.id == selectedNoteId,
                                        isCompactGrid = false,
                                        onClick = { onNoteClick(note) },
                                        onTogglePin = { onTogglePin(note) },
                                        onToggleArchive = { onToggleArchive(note) },
                                        onToggleLock = { onToggleLock(note) },
                                        onDelete = { onDeleteNote(note) },
                                    )
                                }
                                if (otherNotes.isNotEmpty()) {
                                    item(key = "header_other") {
                                        SectionLabel(
                                            text = stringResource(R.string.section_other),
                                            modifier = Modifier.padding(top = 8.dp),
                                        )
                                    }
                                }
                            } else if (browserState.selectedFilter == NotesFilter.ARCHIVED) {
                                item(key = "header_archived") {
                                    SectionLabel(stringResource(R.string.section_archived))
                                }
                            }

                            items(otherNotes, key = { it.id }) { note ->
                                NoteCard(
                                    note = note,
                                    isSelected = note.id == selectedNoteId,
                                    isCompactGrid = false,
                                    onClick = { onNoteClick(note) },
                                    onTogglePin = { onTogglePin(note) },
                                    onToggleArchive = { onToggleArchive(note) },
                                    onToggleLock = { onToggleLock(note) },
                                    onDelete = { onDeleteNote(note) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MinimalFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
            )
        },
        shape = RoundedCornerShape(10.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
            containerColor = MaterialTheme.colorScheme.surface,
            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = MaterialTheme.colorScheme.outlineVariant,
            selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
        ),
        modifier = Modifier.testTag(testTag),
    )
}

@Composable
private fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 2.dp, bottom = 2.dp),
    )
}

@Composable
private fun EmptyNotesState(
    filter: NotesFilter,
    hasQuery: Boolean,
) {
    val (titleRes, subtitleRes) = when {
        hasQuery -> R.string.empty_search_title to R.string.empty_search_subtitle
        filter == NotesFilter.PINNED -> R.string.empty_pinned_title to R.string.empty_pinned_subtitle
        filter == NotesFilter.ARCHIVED -> R.string.empty_archived_title to R.string.empty_archived_subtitle
        else -> R.string.empty_notes_title to R.string.empty_notes_subtitle
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 320.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth(0.78f)
                    .aspectRatio(4f / 3f),
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(R.drawable.img_kertas_empty_1797505931101)
                        .crossfade(true)
                        .build(),
                    contentDescription = stringResource(R.string.empty_illustration_cd),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(subtitleRes),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(64.dp))
        }
    }
}

@Composable
private fun ErrorFeedState(
    message: String,
    onRetry: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.CloudOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(36.dp),
            )
            Text(
                text = stringResource(R.string.error_loading_notes),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Button(
                onClick = onRetry,
                modifier = Modifier.testTag("retry_notes_button"),
            ) {
                Text(stringResource(R.string.retry_action))
            }
        }
    }
}

@Composable
private fun ExpandedEditorPlaceholder(
    onNewNoteClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(40.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.widthIn(max = 340.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth(0.75f)
                    .aspectRatio(4f / 3f),
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(R.drawable.img_kertas_empty_1797505931101)
                        .crossfade(true)
                        .build(),
                    contentDescription = stringResource(R.string.empty_illustration_cd),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(modifier = Modifier.height(20.dp))
            Text(
                text = stringResource(R.string.editor_select_note_prompt),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = onNewNoteClick,
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.new_note_fab))
            }
        }
    }
}
