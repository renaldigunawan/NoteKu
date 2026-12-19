package com.example.ui

import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.Note
import com.example.data.NoteLimits
import com.example.data.NotePaperTint
import com.example.data.NotesRepository
import com.example.data.NotesSnapshotData
import com.example.data.SyncStatus
import com.example.i18n.UiText
import com.example.security.LocalizedLockException
import com.example.security.LockAuthMethod
import com.example.security.LockConfigRecord
import com.example.security.LockSecurityState
import com.example.security.NoteLockCrypto
import com.example.security.NoteLockRepository
import com.example.settings.AutoLockTimeout
import com.example.settings.BackupNoteRecord
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface NotesFeedUiState {
    data object Loading : NotesFeedUiState
    data class Success(val data: NotesSnapshotData) : NotesFeedUiState
    data class Error(val message: UiText) : NotesFeedUiState
}

enum class NotesFilter {
    ALL,
    PINNED,
    ARCHIVED,
}

enum class EditorSaveState {
    IDLE,
    SAVING,
    SAVED,
    ERROR,
}

data class NoteEditorDraft(
    val noteId: String? = null,
    val title: String = "",
    val content: String = "",
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val locked: Boolean = false,
    val colorKey: String = NotePaperTint.DEFAULT.key,
    val tags: List<String> = emptyList(),
    val saveState: EditorSaveState = EditorSaveState.IDLE,
    val isDirty: Boolean = false,
)

data class NotesBrowserState(
    val searchQuery: String = "",
    val selectedFilter: NotesFilter = NotesFilter.ALL,
    val selectedTag: String? = null,
    val isGridView: Boolean = false,
)

sealed interface PendingLockAction {
    data class OpenLockedNote(val note: Note) : PendingLockAction
    data class LockNote(val note: Note) : PendingLockAction
    data class UnlockNote(val note: Note) : PendingLockAction
    data class DeleteLockedNote(val note: Note) : PendingLockAction
    data class UpdateSecurityPreferences(
        val authMethod: LockAuthMethod,
        val biometricEnabled: Boolean,
    ) : PendingLockAction
}

sealed interface LockDialogFlow {
    data class SetupPin(
        val pendingAction: PendingLockAction? = null,
        val isBusy: Boolean = false,
        val errorMessage: UiText? = null,
    ) : LockDialogFlow

    data class Authenticate(
        val action: PendingLockAction,
        val title: UiText,
        val subtitle: UiText,
        val requirePinOnly: Boolean = false,
        val isBusy: Boolean = false,
        val errorMessage: UiText? = null,
    ) : LockDialogFlow

    data class ChangePin(
        val isBusy: Boolean = false,
        val errorMessage: UiText? = null,
    ) : LockDialogFlow
}

@OptIn(ExperimentalCoroutinesApi::class)
class NotesViewModel(
    private val repository: NotesRepository,
    private val lockRepository: NoteLockRepository,
    private val currentUserId: String,
) : ViewModel() {

    private val retryTrigger = MutableStateFlow(0)

    private val _lastSyncError = MutableStateFlow<UiText?>(null)
    val lastSyncError: StateFlow<UiText?> = _lastSyncError.asStateFlow()

    val feedState: StateFlow<NotesFeedUiState> = retryTrigger
        .flatMapLatest {
            repository.observeNotes(currentUserId)
                .onEach { snapshot ->
                    if (!snapshot.hasPendingWrites && !snapshot.isFromCache) {
                        _lastSyncError.value = null
                    }
                }
                .map<NotesSnapshotData, NotesFeedUiState> { NotesFeedUiState.Success(it) }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val rootError = firestoreError ?: error
                    Log.w(TAG, "Error observing notes", rootError)
                    val uiErr = rootError.localizedMessage
                        ?.takeIf { it.isNotBlank() }
                        ?.let { UiText.Dynamic(it) }
                        ?: UiText.Resource(R.string.err_sync_cloud)
                    _lastSyncError.value = uiErr
                    emit(NotesFeedUiState.Error(uiErr))
                }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = NotesFeedUiState.Loading,
        )

    private val _lockConfigRecord = MutableStateFlow<LockConfigRecord?>(null)
    private val _lockSecurityState = MutableStateFlow(
        LockSecurityState(
            biometricAvailability = lockRepository.checkBiometricAvailability(),
            hasLocalBiometricKey = lockRepository.hasLocalBiometricVaultKey(currentUserId),
            failedAttempts = lockRepository.getFailedAttempts(currentUserId),
            lockoutUntilMillis = lockRepository.getLockoutUntilMillis(currentUserId),
        )
    )
    val lockSecurityState: StateFlow<LockSecurityState> = _lockSecurityState.asStateFlow()

    private val _lockDialogFlow = MutableStateFlow<LockDialogFlow?>(null)
    val lockDialogFlow: StateFlow<LockDialogFlow?> = _lockDialogFlow.asStateFlow()

    private val _browserState = MutableStateFlow(NotesBrowserState())
    val browserState: StateFlow<NotesBrowserState> = _browserState.asStateFlow()

    private val _editorDraft = MutableStateFlow<NoteEditorDraft?>(null)
    val editorDraft: StateFlow<NoteEditorDraft?> = _editorDraft.asStateFlow()

    private val _events = MutableSharedFlow<UiText>(extraBufferCapacity = 8)
    val events: SharedFlow<UiText> = _events.asSharedFlow()

    private var autoSaveJob: Job? = null

    // Held in memory strictly while an authenticated locked note is open in the editor.
    private var activeLockedNoteVaultKey: ByteArray? = null

    // Held in memory only during an active foreground session (or until AutoLockTimeout elapses
    // in background) so the user is not prompted repeatedly while actively working with notes.
    private var sessionUnlockedVaultKey: ByteArray? = null

    // Monotonic elapsedRealtime captured on ON_STOP when AutoLockTimeout > 0.
    private var backgroundedAtElapsedMs: Long? = null

    init {
        observeLockSecurity()
    }

    private fun observeLockSecurity() {
        viewModelScope.launch {
            lockRepository.observeLockConfig(currentUserId).collect { record ->
                _lockConfigRecord.value = record
                refreshSecurityState(record)
            }
        }
    }

    fun refreshSecurityCapabilities() {
        refreshSecurityState(_lockConfigRecord.value)
    }

    private fun refreshSecurityState(record: LockConfigRecord?) {
        val availability = lockRepository.checkBiometricAvailability()
        _lockSecurityState.value = LockSecurityState(
            isLoaded = true,
            isPinConfigured = record?.isValid == true,
            biometricEnabled = record?.biometricEnabled == true,
            authMethod = record?.method ?: LockAuthMethod.PIN_ONLY,
            biometricAvailability = availability,
            hasLocalBiometricKey = lockRepository.hasLocalBiometricVaultKey(currentUserId),
            failedAttempts = lockRepository.getFailedAttempts(currentUserId),
            lockoutUntilMillis = lockRepository.getLockoutUntilMillis(currentUserId),
        )
    }

    fun retryObservation() {
        _lastSyncError.value = null
        retryTrigger.update { it + 1 }
    }

    fun onSearchQueryChanged(query: String) {
        _browserState.update { it.copy(searchQuery = query) }
    }

    fun onFilterSelected(filter: NotesFilter) {
        _browserState.update { it.copy(selectedFilter = filter) }
    }

    fun onTagSelected(tag: String?) {
        _browserState.update { current ->
            val nextTag = if (current.selectedTag == tag) null else tag
            current.copy(selectedTag = nextTag)
        }
    }

    fun toggleLayoutMode() {
        _browserState.update { it.copy(isGridView = !it.isGridView) }
    }

    fun openNewNote(defaultColorKey: String = NotePaperTint.DEFAULT.key) {
        flushPendingSaveIfNeeded()
        clearActiveLockedKey()
        _editorDraft.value = NoteEditorDraft(
            noteId = null,
            title = "",
            content = "",
            pinned = _browserState.value.selectedFilter == NotesFilter.PINNED,
            archived = false,
            locked = false,
            colorKey = NotePaperTint.fromKey(defaultColorKey).key,
            tags = _browserState.value.selectedTag?.let { listOf(it) } ?: emptyList(),
            saveState = EditorSaveState.IDLE,
            isDirty = false,
        )
    }

    fun requestOpenNote(note: Note) {
        if (_editorDraft.value?.noteId == note.id) return
        if (note.locked) {
            val activeSessionKey = sessionUnlockedVaultKey
            if (activeSessionKey != null) {
                val keyCopy = activeSessionKey.copyOf()
                viewModelScope.launch {
                    openDecryptedLockedNote(note, keyCopy)
                }
                return
            }
            if (!_lockSecurityState.value.isPinConfigured) {
                _lockDialogFlow.value = LockDialogFlow.SetupPin(
                    pendingAction = PendingLockAction.OpenLockedNote(note),
                )
            } else {
                _lockDialogFlow.value = LockDialogFlow.Authenticate(
                    action = PendingLockAction.OpenLockedNote(note),
                    title = UiText.Resource(R.string.lock_dialog_open_title),
                    subtitle = if (note.title.isNotBlank()) {
                        UiText.Dynamic(note.title)
                    } else {
                        UiText.Resource(R.string.lock_dialog_open_subtitle)
                    },
                )
            }
            return
        }
        flushPendingSaveIfNeeded()
        clearActiveLockedKey()
        _editorDraft.value = NoteEditorDraft(
            noteId = note.id,
            title = note.title,
            content = note.content,
            pinned = note.pinned,
            archived = note.archived,
            locked = false,
            colorKey = note.paperTint.key,
            tags = note.tags,
            saveState = EditorSaveState.SAVED,
            isDirty = false,
        )
    }

    fun requestLockNote(note: Note) {
        if (note.id.isBlank() || note.locked) return
        val action = PendingLockAction.LockNote(note)
        if (!_lockSecurityState.value.isPinConfigured) {
            _lockDialogFlow.value = LockDialogFlow.SetupPin(pendingAction = action)
        } else {
            _lockDialogFlow.value = LockDialogFlow.Authenticate(
                action = action,
                title = UiText.Resource(R.string.lock_dialog_lock_title),
                subtitle = UiText.Resource(R.string.lock_dialog_lock_subtitle),
            )
        }
    }

    fun requestUnlockNote(note: Note) {
        if (note.id.isBlank() || !note.locked) return
        val action = PendingLockAction.UnlockNote(note)
        _lockDialogFlow.value = LockDialogFlow.Authenticate(
            action = action,
            title = UiText.Resource(R.string.lock_dialog_unlock_title),
            subtitle = UiText.Resource(R.string.lock_dialog_unlock_subtitle),
        )
    }

    fun requestDeleteNote(note: Note) {
        if (note.id.isBlank()) return
        if (note.locked) {
            _lockDialogFlow.value = LockDialogFlow.Authenticate(
                action = PendingLockAction.DeleteLockedNote(note),
                title = UiText.Resource(R.string.lock_dialog_delete_title),
                subtitle = UiText.Resource(R.string.lock_dialog_delete_subtitle),
            )
        } else {
            deleteNoteById(note.id)
        }
    }

    fun openSetupPinFlow() {
        _lockDialogFlow.value = LockDialogFlow.SetupPin(pendingAction = null)
    }

    fun openChangePinFlow() {
        if (!_lockSecurityState.value.isPinConfigured) {
            openSetupPinFlow()
        } else {
            _lockDialogFlow.value = LockDialogFlow.ChangePin()
        }
    }

    fun requestUpdateAuthPreferences(
        authMethod: LockAuthMethod,
        biometricEnabled: Boolean,
    ) {
        if (!_lockSecurityState.value.isPinConfigured) {
            openSetupPinFlow()
            return
        }
        val state = _lockSecurityState.value
        val needsBiometricKeyProvisioning =
            biometricEnabled &&
                authMethod == LockAuthMethod.BIOMETRIC_AND_PIN &&
                !state.hasLocalBiometricKey

        _lockDialogFlow.value = LockDialogFlow.Authenticate(
            action = PendingLockAction.UpdateSecurityPreferences(
                authMethod = authMethod,
                biometricEnabled = biometricEnabled,
            ),
            title = UiText.Resource(R.string.lock_dialog_verify_title),
            subtitle = UiText.Resource(
                if (needsBiometricKeyProvisioning) {
                    R.string.lock_dialog_verify_bio_provision
                } else {
                    R.string.lock_dialog_verify_method
                }
            ),
            requirePinOnly = needsBiometricKeyProvisioning,
        )
    }

    fun dismissLockDialog() {
        _lockDialogFlow.value = null
    }

    fun submitNewPin(pin: String, enableBiometric: Boolean) {
        val currentFlow = _lockDialogFlow.value as? LockDialogFlow.SetupPin ?: return
        if (currentFlow.isBusy) return
        _lockDialogFlow.value = currentFlow.copy(isBusy = true, errorMessage = null)

        viewModelScope.launch {
            val result = lockRepository.setupPin(
                userId = currentUserId,
                pin = pin,
                enableBiometric = enableBiometric,
            )
            result.onSuccess { vaultKey ->
                refreshSecurityState(_lockConfigRecord.value)
                _lockDialogFlow.value = null
                val pending = currentFlow.pendingAction
                if (pending != null) {
                    executeAuthenticatedAction(pending, vaultKey)
                } else {
                    vaultKey.fill(0)
                    _events.tryEmit(UiText.Resource(R.string.msg_pin_created))
                }
            }.onFailure { err ->
                _lockDialogFlow.value = currentFlow.copy(
                    isBusy = false,
                    errorMessage = resolveLockError(err, R.string.err_save_pin),
                )
            }
        }
    }

    fun submitPinForAuthentication(pin: String) {
        val currentFlow = _lockDialogFlow.value as? LockDialogFlow.Authenticate ?: return
        if (currentFlow.isBusy) return
        _lockDialogFlow.value = currentFlow.copy(isBusy = true, errorMessage = null)

        viewModelScope.launch {
            val result = lockRepository.verifyPinAndUnwrapVaultKey(
                userId = currentUserId,
                pin = pin,
                activeConfig = _lockConfigRecord.value,
            )
            refreshSecurityState(_lockConfigRecord.value)
            result.onSuccess { vaultKey ->
                _lockDialogFlow.value = null
                executeAuthenticatedAction(currentFlow.action, vaultKey)
            }.onFailure { err ->
                _lockDialogFlow.value = currentFlow.copy(
                    isBusy = false,
                    errorMessage = resolveLockError(err, R.string.err_pin_incorrect),
                )
            }
        }
    }

    fun onBiometricAuthSucceeded() {
        val currentFlow = _lockDialogFlow.value as? LockDialogFlow.Authenticate ?: return
        if (currentFlow.isBusy || currentFlow.requirePinOnly) return
        _lockDialogFlow.value = currentFlow.copy(isBusy = true, errorMessage = null)

        viewModelScope.launch {
            val result = lockRepository.unwrapVaultKeyAfterBiometric(currentUserId)
            refreshSecurityState(_lockConfigRecord.value)
            result.onSuccess { vaultKey ->
                _lockDialogFlow.value = null
                executeAuthenticatedAction(currentFlow.action, vaultKey)
            }.onFailure { err ->
                _lockDialogFlow.value = currentFlow.copy(
                    isBusy = false,
                    errorMessage = resolveLockError(err, R.string.err_use_pin_fallback),
                )
            }
        }
    }

    fun onBiometricAuthError(message: String) {
        val currentFlow = _lockDialogFlow.value as? LockDialogFlow.Authenticate ?: return
        _lockDialogFlow.value = currentFlow.copy(
            isBusy = false,
            errorMessage = UiText.Dynamic(message),
        )
    }

    fun submitChangePin(currentPin: String, newPin: String) {
        val currentFlow = _lockDialogFlow.value as? LockDialogFlow.ChangePin ?: return
        if (currentFlow.isBusy) return
        _lockDialogFlow.value = currentFlow.copy(isBusy = true, errorMessage = null)

        viewModelScope.launch {
            val result = lockRepository.changePin(
                userId = currentUserId,
                currentPin = currentPin,
                newPin = newPin,
                activeConfig = _lockConfigRecord.value,
            )
            refreshSecurityState(_lockConfigRecord.value)
            result.onSuccess {
                _lockDialogFlow.value = null
                _events.tryEmit(UiText.Resource(R.string.msg_pin_updated))
            }.onFailure { err ->
                _lockDialogFlow.value = currentFlow.copy(
                    isBusy = false,
                    errorMessage = resolveLockError(err, R.string.err_change_pin),
                )
            }
        }
    }

    private fun resolveLockError(err: Throwable, fallbackRes: Int): UiText {
        return (err as? LocalizedLockException)?.uiText
            ?: err.localizedMessage?.takeIf { it.isNotBlank() }?.let { UiText.Dynamic(it) }
            ?: UiText.Resource(fallbackRes)
    }

    private suspend fun openDecryptedLockedNote(note: Note, vaultKey: ByteArray) {
        val decryptedResult = withContext(Dispatchers.Default) {
            runCatching {
                if (note.encryptedContent.isNotBlank()) {
                    NoteLockCrypto.decryptNoteContent(note.encryptedContent, vaultKey)
                } else {
                    note.content
                }
            }
        }
        decryptedResult.onSuccess { plainText ->
            flushPendingSaveIfNeeded()
            clearActiveLockedKey()
            activeLockedNoteVaultKey = vaultKey
            sessionUnlockedVaultKey?.fill(0)
            sessionUnlockedVaultKey = vaultKey.copyOf()
            backgroundedAtElapsedMs = null
            _editorDraft.value = NoteEditorDraft(
                noteId = note.id,
                title = note.title,
                content = plainText,
                pinned = note.pinned,
                archived = note.archived,
                locked = true,
                colorKey = note.paperTint.key,
                tags = note.tags,
                saveState = EditorSaveState.SAVED,
                isDirty = false,
            )
        }.onFailure {
            vaultKey.fill(0)
            _events.tryEmit(UiText.Resource(R.string.err_decrypt_open))
        }
    }

    private suspend fun executeAuthenticatedAction(action: PendingLockAction, vaultKey: ByteArray) {
        when (action) {
            is PendingLockAction.OpenLockedNote -> {
                openDecryptedLockedNote(action.note, vaultKey)
            }

            is PendingLockAction.LockNote -> {
                val note = action.note
                try {
                    val plainContent = if (_editorDraft.value?.noteId == note.id) {
                        _editorDraft.value?.content ?: note.content
                    } else {
                        note.content
                    }
                    val encrypted = withContext(Dispatchers.Default) {
                        NoteLockCrypto.encryptNoteContent(plainContent, vaultKey)
                    }
                    val result = repository.lockNote(
                        userId = currentUserId,
                        noteId = note.id,
                        encryptedContent = encrypted,
                    )
                    result.onSuccess {
                        if (_editorDraft.value?.noteId == note.id) {
                            autoSaveJob?.cancel()
                            clearActiveLockedKey()
                            _editorDraft.value = null
                        }
                        // Ensure freshly locked note requires authentication on next open
                        clearSessionUnlockedKey()
                        _events.tryEmit(UiText.Resource(R.string.msg_note_locked))
                    }.onFailure {
                        _events.tryEmit(UiText.Resource(R.string.err_lock_note))
                    }
                } finally {
                    vaultKey.fill(0)
                }
            }

            is PendingLockAction.UnlockNote -> {
                val note = action.note
                try {
                    val plainContent = withContext(Dispatchers.Default) {
                        if (note.encryptedContent.isNotBlank()) {
                            NoteLockCrypto.decryptNoteContent(note.encryptedContent, vaultKey)
                        } else {
                            note.content
                        }
                    }
                    val result = repository.unlockNote(
                        userId = currentUserId,
                        noteId = note.id,
                        decryptedContent = plainContent,
                    )
                    result.onSuccess {
                        if (_editorDraft.value?.noteId == note.id) {
                            clearActiveLockedKey()
                            _editorDraft.update { it?.copy(locked = false, content = plainContent) }
                        }
                        _events.tryEmit(UiText.Resource(R.string.msg_note_unlocked))
                    }.onFailure {
                        _events.tryEmit(UiText.Resource(R.string.err_unlock_note))
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to decrypt note during unlock", e)
                    _events.tryEmit(UiText.Resource(R.string.err_decrypt_unlock))
                } finally {
                    vaultKey.fill(0)
                }
            }

            is PendingLockAction.DeleteLockedNote -> {
                vaultKey.fill(0)
                deleteNoteById(action.note.id)
            }

            is PendingLockAction.UpdateSecurityPreferences -> {
                try {
                    val result = lockRepository.updateAuthSettings(
                        userId = currentUserId,
                        authMethod = action.authMethod,
                        biometricEnabled = action.biometricEnabled,
                        verifiedVaultKey = vaultKey,
                        activeConfig = _lockConfigRecord.value,
                    )
                    refreshSecurityState(_lockConfigRecord.value)
                    result.onSuccess {
                        _events.tryEmit(UiText.Resource(R.string.msg_security_updated))
                    }.onFailure {
                        _events.tryEmit(UiText.Resource(R.string.err_update_security))
                    }
                } finally {
                    vaultKey.fill(0)
                }
            }
        }
    }

    fun updateDraftTitle(title: String) {
        val clipped = title.take(NoteLimits.MAX_TITLE_LENGTH)
        _editorDraft.update { it?.copy(title = clipped, isDirty = true) }
        scheduleAutoSave()
    }

    fun updateDraftContent(content: String) {
        val clipped = content.take(NoteLimits.MAX_CONTENT_LENGTH)
        _editorDraft.update { it?.copy(content = clipped, isDirty = true) }
        scheduleAutoSave()
    }

    fun updateDraftColor(tint: NotePaperTint) {
        _editorDraft.update { it?.copy(colorKey = tint.key, isDirty = true) }
        scheduleAutoSave(immediate = true)
    }

    fun toggleDraftPinned() {
        _editorDraft.update { draft ->
            draft?.copy(
                pinned = !draft.pinned,
                archived = if (!draft.pinned) false else draft.archived,
                isDirty = true,
            )
        }
        scheduleAutoSave(immediate = true)
    }

    fun toggleDraftArchived() {
        _editorDraft.update { draft ->
            if (draft == null) return@update null
            val nextArchived = !draft.archived
            draft.copy(
                archived = nextArchived,
                pinned = if (nextArchived) false else draft.pinned,
                isDirty = true,
            )
        }
        scheduleAutoSave(immediate = true)
    }

    fun addDraftTag(rawTag: String) {
        val clean = rawTag.trim().take(NoteLimits.MAX_TAG_LENGTH)
        if (clean.isEmpty()) return
        _editorDraft.update { draft ->
            if (draft == null) return@update null
            if (draft.tags.size >= NoteLimits.MAX_TAGS || draft.tags.any { it.equals(clean, ignoreCase = true) }) {
                draft
            } else {
                draft.copy(tags = draft.tags + clean, isDirty = true)
            }
        }
        scheduleAutoSave(immediate = true)
    }

    fun removeDraftTag(tag: String) {
        _editorDraft.update { draft ->
            draft?.copy(tags = draft.tags.filterNot { it == tag }, isDirty = true)
        }
        scheduleAutoSave(immediate = true)
    }

    fun closeEditor() {
        val draft = _editorDraft.value
        val keySnapshot = activeLockedNoteVaultKey?.copyOf()
        autoSaveJob?.cancel()
        clearActiveLockedKey()
        if (draft != null && draft.isDirty && (draft.title.isNotBlank() || draft.content.isNotBlank())) {
            viewModelScope.launch {
                try {
                    persistDraft(draft, vaultKey = keySnapshot, updateDraftState = false)
                } finally {
                    keySnapshot?.fill(0)
                }
            }
        } else {
            keySnapshot?.fill(0)
        }
        _editorDraft.value = null
    }

    /**
     * Enforces Auto Lock policy when the app enters the background.
     * Uses monotonic SystemClock.elapsedRealtime() so wall-clock changes cannot bypass timeout.
     */
    fun onAppBackgrounded(autoLockTimeout: AutoLockTimeout) {
        if (autoLockTimeout == AutoLockTimeout.IMMEDIATE) {
            expireLockSession()
        } else if (_editorDraft.value?.locked == true || sessionUnlockedVaultKey != null) {
            if (backgroundedAtElapsedMs == null) {
                backgroundedAtElapsedMs = SystemClock.elapsedRealtime()
            }
        }
    }

    /**
     * Checks whether Auto Lock timeout elapsed while in background when returning to foreground.
     */
    fun onAppForegrounded(autoLockTimeout: AutoLockTimeout) {
        refreshSecurityCapabilities()
        val bgTime = backgroundedAtElapsedMs ?: return
        backgroundedAtElapsedMs = null
        val elapsed = (SystemClock.elapsedRealtime() - bgTime).coerceAtLeast(0L)
        if (elapsed >= autoLockTimeout.durationMillis) {
            expireLockSession()
        }
    }

    fun expireLockSession() {
        backgroundedAtElapsedMs = null
        clearSessionUnlockedKey()
        if (_editorDraft.value?.locked == true) {
            closeEditor()
        }
    }

    fun deleteActiveDraft() {
        val draft = _editorDraft.value ?: return
        autoSaveJob?.cancel()
        clearActiveLockedKey()
        _editorDraft.value = null
        val id = draft.noteId ?: return
        deleteNoteById(id)
    }

    fun toggleNotePinned(note: Note) {
        if (note.id.isBlank()) return
        val targetPinned = !note.pinned
        viewModelScope.launch {
            val result = repository.togglePinned(currentUserId, note.id, targetPinned)
            result.onFailure {
                _events.tryEmit(UiText.Resource(R.string.err_update_pin_status))
            }
        }
    }

    fun toggleNoteArchived(note: Note) {
        if (note.id.isBlank()) return
        val targetArchived = !note.archived
        viewModelScope.launch {
            val result = repository.toggleArchived(
                userId = currentUserId,
                noteId = note.id,
                archived = targetArchived,
                currentPinned = note.pinned,
            )
            result.onSuccess {
                if (_editorDraft.value?.noteId == note.id) {
                    _editorDraft.update {
                        it?.copy(
                            archived = targetArchived,
                            pinned = if (targetArchived) false else it.pinned,
                        )
                    }
                }
                _events.tryEmit(
                    UiText.Resource(
                        if (targetArchived) R.string.snackbar_note_archived
                        else R.string.snackbar_note_unarchived
                    )
                )
            }.onFailure {
                _events.tryEmit(UiText.Resource(R.string.err_update_archive))
            }
        }
    }

    fun deleteNoteById(noteId: String) {
        if (noteId.isBlank()) return
        if (_editorDraft.value?.noteId == noteId) {
            autoSaveJob?.cancel()
            clearActiveLockedKey()
            _editorDraft.value = null
        }
        viewModelScope.launch {
            val result = repository.deleteNote(currentUserId, noteId)
            result.onSuccess {
                _events.tryEmit(UiText.Resource(R.string.snackbar_note_deleted))
            }.onFailure {
                _events.tryEmit(UiText.Resource(R.string.err_delete_note))
            }
        }
    }

    private fun flushPendingSaveIfNeeded() {
        val current = _editorDraft.value ?: return
        val keySnapshot = activeLockedNoteVaultKey?.copyOf()
        autoSaveJob?.cancel()
        if (current.isDirty && (current.title.isNotBlank() || current.content.isNotBlank())) {
            viewModelScope.launch {
                try {
                    persistDraft(current, vaultKey = keySnapshot, updateDraftState = false)
                } finally {
                    keySnapshot?.fill(0)
                }
            }
        } else {
            keySnapshot?.fill(0)
        }
    }

    private fun scheduleAutoSave(immediate: Boolean = false) {
        autoSaveJob?.cancel()
        autoSaveJob = viewModelScope.launch {
            if (!immediate) {
                delay(AUTO_SAVE_DEBOUNCE_MS)
            }
            val current = _editorDraft.value ?: return@launch
            if (current.title.isBlank() && current.content.isBlank()) {
                return@launch
            }
            val keySnapshot = activeLockedNoteVaultKey?.copyOf()
            try {
                persistDraft(current, vaultKey = keySnapshot, updateDraftState = true)
            } finally {
                keySnapshot?.fill(0)
            }
        }
    }

    private suspend fun persistDraft(
        draft: NoteEditorDraft,
        vaultKey: ByteArray?,
        updateDraftState: Boolean,
    ) {
        if (updateDraftState) {
            _editorDraft.update { it?.copy(saveState = EditorSaveState.SAVING) }
        }

        val encryptedContent = if (draft.locked) {
            val key = vaultKey ?: run {
                if (updateDraftState) {
                    _editorDraft.update { it?.copy(saveState = EditorSaveState.ERROR) }
                }
                _events.tryEmit(UiText.Resource(R.string.err_locked_key_inactive))
                return
            }
            withContext(Dispatchers.Default) {
                NoteLockCrypto.encryptNoteContent(draft.content, key)
            }
        } else {
            ""
        }

        val existingId = draft.noteId
        if (existingId == null) {
            val result = repository.createNote(
                userId = currentUserId,
                title = draft.title,
                content = if (draft.locked) "" else draft.content,
                pinned = draft.pinned,
                archived = draft.archived,
                locked = draft.locked,
                encryptedContent = encryptedContent,
                colorKey = draft.colorKey,
                tags = draft.tags,
            )
            result.onSuccess { createdId ->
                if (updateDraftState) {
                    _editorDraft.update { latest ->
                        if (latest == null) null
                        else latest.copy(
                            noteId = createdId,
                            saveState = EditorSaveState.SAVED,
                            isDirty = latest.title != draft.title || latest.content != draft.content,
                        )
                    }
                }
            }.onFailure { err ->
                if (updateDraftState) {
                    _editorDraft.update { it?.copy(saveState = EditorSaveState.ERROR) }
                }
                _lastSyncError.value = err.localizedMessage
                    ?.takeIf { it.isNotBlank() }
                    ?.let { UiText.Dynamic(it) }
                    ?: UiText.Resource(R.string.err_save_cloud)
                _events.tryEmit(UiText.Resource(R.string.err_save_cloud))
            }
        } else {
            val result = repository.updateNote(
                userId = currentUserId,
                noteId = existingId,
                title = draft.title,
                content = if (draft.locked) "" else draft.content,
                pinned = draft.pinned,
                archived = draft.archived,
                locked = draft.locked,
                encryptedContent = encryptedContent,
                colorKey = draft.colorKey,
                tags = draft.tags,
            )
            result.onSuccess {
                if (updateDraftState) {
                    _editorDraft.update { latest ->
                        if (latest == null) null
                        else latest.copy(
                            saveState = EditorSaveState.SAVED,
                            isDirty = latest.title != draft.title || latest.content != draft.content,
                        )
                    }
                }
            }.onFailure { err ->
                if (updateDraftState) {
                    _editorDraft.update { it?.copy(saveState = EditorSaveState.ERROR) }
                }
                _lastSyncError.value = err.localizedMessage
                    ?.takeIf { it.isNotBlank() }
                    ?.let { UiText.Dynamic(it) }
                    ?: UiText.Resource(R.string.err_sync_changes)
                _events.tryEmit(UiText.Resource(R.string.err_sync_changes))
            }
        }
    }

    private fun clearActiveLockedKey() {
        activeLockedNoteVaultKey?.fill(0)
        activeLockedNoteVaultKey = null
    }

    private fun clearSessionUnlockedKey() {
        sessionUnlockedVaultKey?.fill(0)
        sessionUnlockedVaultKey = null
    }

    override fun onCleared() {
        super.onCleared()
        clearActiveLockedKey()
        clearSessionUnlockedKey()
    }

    fun emitMessage(message: UiText) {
        _events.tryEmit(message)
    }

    fun setNetworkSyncEnabled(enabled: Boolean, notifyUser: Boolean = false) {
        viewModelScope.launch {
            val result = repository.setNetworkSyncEnabled(enabled)
            if (notifyUser) {
                result.onSuccess {
                    _events.tryEmit(
                        UiText.Resource(
                            if (enabled) R.string.msg_auto_sync_enabled
                            else R.string.msg_auto_sync_paused
                        )
                    )
                }.onFailure { err ->
                    _lastSyncError.value = err.localizedMessage
                        ?.takeIf { it.isNotBlank() }
                        ?.let { UiText.Dynamic(it) }
                        ?: UiText.Resource(R.string.err_update_sync)
                    _events.tryEmit(UiText.Resource(R.string.err_update_sync))
                }
            }
        }
    }

    fun restoreNotesFromBackup(records: List<BackupNoteRecord>) {
        if (records.isEmpty()) {
            _events.tryEmit(UiText.Resource(R.string.msg_restore_empty))
            return
        }
        viewModelScope.launch {
            var restoredCount = 0
            records.forEach { rec ->
                val result = repository.createNote(
                    userId = currentUserId,
                    title = rec.title,
                    content = if (rec.locked) "" else rec.content,
                    pinned = rec.pinned,
                    archived = rec.archived,
                    locked = rec.locked,
                    encryptedContent = if (rec.locked) rec.encryptedContent else "",
                    colorKey = rec.colorKey,
                    tags = rec.tags,
                )
                if (result.isSuccess) {
                    restoredCount++
                }
            }
            if (restoredCount > 0) {
                _events.tryEmit(UiText.Resource(R.string.msg_restore_success, listOf(restoredCount)))
            } else {
                _events.tryEmit(UiText.Resource(R.string.msg_restore_failed))
            }
        }
    }

    fun currentSyncStatus(): SyncStatus {
        val state = feedState.value
        return if (state is NotesFeedUiState.Success) state.data.syncStatus else SyncStatus.SYNCING
    }

    private companion object {
        const val TAG = "NotesViewModel"
        const val STOP_TIMEOUT_MILLIS = 5000L
        const val AUTO_SAVE_DEBOUNCE_MS = 650L
    }
}
