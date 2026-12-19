package com.example.ui.settings

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.DownloadForOffline
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Pin
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.data.Note
import com.example.data.NotePaperTint
import com.example.data.SyncStatus
import com.example.i18n.UiText
import com.example.security.BiometricAvailability
import com.example.security.LockAuthMethod
import com.example.security.LockSecurityState
import com.example.settings.AppLanguage
import com.example.settings.AppSettings
import com.example.settings.AppThemeMode
import com.example.settings.AutoLockTimeout
import com.example.settings.NoteSortOrder
import com.example.ui.components.CloudSyncPill
import com.example.ui.theme.LocalIsDarkTheme
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(
    user: FirebaseUser,
    appSettings: AppSettings,
    securityState: LockSecurityState,
    syncStatus: SyncStatus,
    lastSyncError: UiText?,
    notes: List<Note>,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onSelectThemeMode: (AppThemeMode) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onCreatePin: () -> Unit,
    onChangePin: () -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onSelectAuthMethod: (LockAuthMethod) -> Unit,
    onSelectAutoLockTimeout: (AutoLockTimeout) -> Unit,
    onSelectSortOrder: (NoteSortOrder) -> Unit,
    onToggleConfirmDelete: (Boolean) -> Unit,
    onSelectDefaultGridView: (Boolean) -> Unit,
    onSelectDefaultPaperTint: (NotePaperTint) -> Unit,
    onToggleAutoSync: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onExportBackupUri: (Uri) -> Unit,
    onImportBackupUri: (Uri) -> Unit,
) {
    BackHandler(enabled = true) {
        onBack()
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val isDarkTheme = LocalIsDarkTheme.current

    var activeSheet by remember { mutableStateOf<ActiveSettingsSheet?>(null) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var highlightedSection by remember { mutableStateOf<SettingsSectionId?>(null) }

    val storageMetrics = remember(notes) { calculateNotesStorageMetrics(notes) }
    val searchResults = remember(searchQuery, appSettings.language) {
        filterSettingsEntries(context, searchQuery)
    }

    val activeThemeLabel = when (appSettings.themeMode) {
        AppThemeMode.DARK -> stringResource(R.string.settings_theme_dark)
        AppThemeMode.LIGHT -> stringResource(R.string.settings_theme_light)
        AppThemeMode.SYSTEM -> stringResource(R.string.settings_theme_system)
    }

    val activeLanguageLabel = when (appSettings.language) {
        AppLanguage.INDONESIAN -> stringResource(R.string.settings_language_id)
        AppLanguage.ENGLISH -> stringResource(R.string.settings_language_en)
    }

    val activeAutoLockLabel = when (appSettings.autoLockTimeout) {
        AutoLockTimeout.IMMEDIATE -> stringResource(R.string.security_auto_lock_immediate)
        AutoLockTimeout.ONE_MINUTE -> stringResource(R.string.security_auto_lock_1m)
        AutoLockTimeout.FIVE_MINUTES -> stringResource(R.string.security_auto_lock_5m)
        AutoLockTimeout.FIFTEEN_MINUTES -> stringResource(R.string.security_auto_lock_15m)
    }

    val activeSortLabel = when (appSettings.sortOrder) {
        NoteSortOrder.UPDATED_DESC -> stringResource(R.string.settings_sort_updated_desc)
        NoteSortOrder.CREATED_DESC -> stringResource(R.string.settings_sort_created_desc)
        NoteSortOrder.TITLE_ASC -> stringResource(R.string.settings_sort_title_asc)
    }

    val activeLayoutLabel = stringResource(
        if (appSettings.defaultGridView) {
            R.string.settings_default_layout_grid
        } else {
            R.string.settings_default_layout_list
        }
    )

    val activePaperTint = remember(appSettings.defaultPaperTintKey) {
        NotePaperTint.fromKey(appSettings.defaultPaperTintKey)
    }

    val biometricSupported = securityState.biometricAvailability == BiometricAvailability.AVAILABLE
    val bioSubtitle = when (securityState.biometricAvailability) {
        BiometricAvailability.AVAILABLE -> stringResource(R.string.security_biometric_desc_available)
        BiometricAvailability.NONE_ENROLLED -> stringResource(R.string.security_biometric_desc_none_enrolled)
        BiometricAvailability.UNAVAILABLE -> stringResource(R.string.security_biometric_desc_unavailable)
    }
    val activeAuthMethodLabel = if (
        securityState.authMethod == LockAuthMethod.BIOMETRIC_AND_PIN && biometricSupported
    ) {
        stringResource(R.string.security_method_biometric_pin)
    } else {
        stringResource(R.string.security_method_pin_only)
    }

    LaunchedEffect(highlightedSection) {
        if (highlightedSection != null) {
            delay(1600L)
            highlightedSection = null
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            onExportBackupUri(uri)
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            onImportBackupUri(uri)
        }
    }

    fun jumpToSection(sectionId: SettingsSectionId) {
        searchQuery = ""
        highlightedSection = sectionId
        val index = SettingsSectionId.entries.indexOf(sectionId)
        if (index >= 0) {
            scope.launch {
                listState.animateScrollToItem(index)
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("settings_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.settings_back_cd),
                            tint = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.settings_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }

                // Minimalist Settings Search Bar
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.settings_search_placeholder),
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
                            if (searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { searchQuery = "" },
                                    modifier = Modifier.testTag("settings_clear_search_button"),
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
                            .widthIn(max = 600.dp)
                            .fillMaxWidth()
                            .testTag("settings_search_input"),
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            if (searchQuery.isNotBlank()) {
                SettingsSearchResultsList(
                    results = searchResults,
                    onSelectResult = { jumpToSection(it.sectionId) },
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth(),
                )
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth(),
                ) {
                    // 0. A. Tampilan / Appearance (Compact Menu -> Bottom Sheet)
                    item(key = SettingsSectionId.APPEARANCE.name) {
                        SettingsSectionCard(
                            title = stringResource(R.string.settings_section_appearance),
                            icon = Icons.Outlined.Palette,
                            highlighted = highlightedSection == SettingsSectionId.APPEARANCE,
                        ) {
                            SettingsPickerRow(
                                title = stringResource(R.string.settings_theme_title),
                                description = stringResource(R.string.settings_theme_subtitle),
                                activeValue = activeThemeLabel,
                                onClick = { activeSheet = ActiveSettingsSheet.THEME },
                                testTag = "settings_theme_row",
                            )
                        }
                    }

                    // 1. Bahasa / Language (Compact Menu -> Bottom Sheet, ID & EN only)
                    item(key = SettingsSectionId.LANGUAGE.name) {
                        SettingsSectionCard(
                            title = stringResource(R.string.settings_section_language),
                            icon = Icons.Outlined.Translate,
                            highlighted = highlightedSection == SettingsSectionId.LANGUAGE,
                        ) {
                            SettingsPickerRow(
                                title = stringResource(R.string.settings_language_title),
                                description = stringResource(R.string.settings_language_subtitle),
                                activeValue = activeLanguageLabel,
                                onClick = { activeSheet = ActiveSettingsSheet.LANGUAGE },
                                testTag = "settings_language_row",
                            )
                        }
                    }

                    // 2. B. Keamanan / Security (Preserved PIN/Biometric + Compact Pickers)
                    item(key = SettingsSectionId.SECURITY.name) {
                        SecuritySectionCard(
                            securityState = securityState,
                            biometricSupported = biometricSupported,
                            bioSubtitle = bioSubtitle,
                            activeAuthMethodLabel = activeAuthMethodLabel,
                            activeAutoLockLabel = activeAutoLockLabel,
                            highlighted = highlightedSection == SettingsSectionId.SECURITY,
                            onCreatePin = onCreatePin,
                            onChangePin = onChangePin,
                            onToggleBiometric = onToggleBiometric,
                            onOpenAuthMethodSheet = { activeSheet = ActiveSettingsSheet.AUTH_METHOD },
                            onOpenAutoLockSheet = { activeSheet = ActiveSettingsSheet.AUTO_LOCK },
                        )
                    }

                    // 3. C. Pengaturan Catatan / Note Settings (Compact Menus + Toggle)
                    item(key = SettingsSectionId.NOTES.name) {
                        SettingsSectionCard(
                            title = stringResource(R.string.settings_section_notes),
                            icon = Icons.Outlined.Description,
                            highlighted = highlightedSection == SettingsSectionId.NOTES,
                        ) {
                            SettingsPickerRow(
                                title = stringResource(R.string.settings_sort_order_title),
                                description = stringResource(R.string.settings_sort_order_desc),
                                activeValue = activeSortLabel,
                                onClick = { activeSheet = ActiveSettingsSheet.SORT_ORDER },
                                testTag = "settings_sort_order_row",
                            )

                            CompactSectionDivider()

                            SettingsPickerRow(
                                title = stringResource(R.string.settings_default_layout_title),
                                description = stringResource(R.string.settings_default_layout_desc),
                                activeValue = activeLayoutLabel,
                                onClick = { activeSheet = ActiveSettingsSheet.NOTE_LAYOUT },
                                testTag = "settings_note_layout_row",
                            )

                            CompactSectionDivider()

                            SettingsPickerRow(
                                title = stringResource(R.string.settings_default_tint_title),
                                description = stringResource(R.string.settings_default_tint_desc),
                                trailingIndicator = {
                                    PaperColorDot(
                                        color = activePaperTint.colorForTheme(isDarkTheme),
                                        selected = false,
                                        size = 20.dp,
                                    )
                                },
                                onClick = { activeSheet = ActiveSettingsSheet.PAPER_TINT },
                                testTag = "settings_paper_tint_row",
                            )

                            CompactSectionDivider()

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(role = Role.Switch) {
                                        onToggleConfirmDelete(!appSettings.confirmBeforeDelete)
                                    }
                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.settings_confirm_delete_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Text(
                                        text = stringResource(R.string.settings_confirm_delete_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Switch(
                                    checked = appSettings.confirmBeforeDelete,
                                    onCheckedChange = onToggleConfirmDelete,
                                    modifier = Modifier.testTag("settings_confirm_delete_switch"),
                                )
                            }
                        }
                    }

                    // 4. D. Sinkronisasi & Data (Real Last Sync + Auto-Sync + Real Last Backup)
                    item(key = SettingsSectionId.SYNC.name) {
                        SyncAndBackupSectionCard(
                            user = user,
                            appSettings = appSettings,
                            syncStatus = syncStatus,
                            lastSyncError = lastSyncError,
                            totalNotesCount = storageMetrics.totalNotes,
                            highlighted = highlightedSection == SettingsSectionId.SYNC,
                            onToggleAutoSync = onToggleAutoSync,
                            onSyncNow = onSyncNow,
                            onBackupClick = {
                                val dateStamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                exportBackupLauncher.launch("NoteKu_Backup_$dateStamp.json")
                            },
                            onRestoreClick = {
                                importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                            },
                        )
                    }

                    // 5. Informasi Penyimpanan / Storage Info
                    item(key = SettingsSectionId.STORAGE.name) {
                        StorageInfoSectionCard(
                            metrics = storageMetrics,
                            highlighted = highlightedSection == SettingsSectionId.STORAGE,
                        )
                    }

                    // 6. E. Tentang NoteKu / About NoteKu
                    item(key = SettingsSectionId.ABOUT.name) {
                        SettingsSectionCard(
                            title = stringResource(R.string.settings_section_about),
                            icon = Icons.Outlined.Info,
                            highlighted = highlightedSection == SettingsSectionId.ABOUT,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.settings_about_version_title),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = stringResource(
                                        R.string.settings_about_version_value,
                                        BuildConfig.VERSION_NAME,
                                        BuildConfig.VERSION_CODE,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            SectionInnerDivider()

                            Text(
                                text = stringResource(R.string.settings_about_info_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.settings_about_info_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            SectionInnerDivider()

                            SettingsActionRow(
                                icon = Icons.Outlined.PrivacyTip,
                                title = stringResource(R.string.settings_privacy_title),
                                subtitle = stringResource(R.string.settings_privacy_desc),
                                onClick = { showPrivacyDialog = true },
                                testTag = "settings_privacy_row",
                            )
                        }
                    }

                    item(key = "bottom_spacer") {
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }

    // Active Option Bottom Sheets
    when (activeSheet) {
        ActiveSettingsSheet.THEME -> {
            SettingsOptionBottomSheet(
                title = stringResource(R.string.settings_theme_sheet_title),
                subtitle = stringResource(R.string.settings_theme_subtitle),
                options = listOf(
                    SettingsSheetOption(
                        title = stringResource(R.string.settings_theme_dark),
                        description = stringResource(R.string.settings_theme_dark_desc),
                        icon = Icons.Outlined.DarkMode,
                        selected = appSettings.themeMode == AppThemeMode.DARK,
                        testTag = "settings_theme_dark",
                        onClick = { onSelectThemeMode(AppThemeMode.DARK) },
                    ),
                    SettingsSheetOption(
                        title = stringResource(R.string.settings_theme_light),
                        description = stringResource(R.string.settings_theme_light_desc),
                        icon = Icons.Outlined.LightMode,
                        selected = appSettings.themeMode == AppThemeMode.LIGHT,
                        testTag = "settings_theme_light",
                        onClick = { onSelectThemeMode(AppThemeMode.LIGHT) },
                    ),
                    SettingsSheetOption(
                        title = stringResource(R.string.settings_theme_system),
                        description = stringResource(R.string.settings_theme_system_desc),
                        icon = Icons.Outlined.BrightnessAuto,
                        selected = appSettings.themeMode == AppThemeMode.SYSTEM,
                        testTag = "settings_theme_system",
                        onClick = { onSelectThemeMode(AppThemeMode.SYSTEM) },
                    ),
                ),
                onDismiss = { activeSheet = null },
            )
        }

        ActiveSettingsSheet.LANGUAGE -> {
            SettingsOptionBottomSheet(
                title = stringResource(R.string.settings_language_sheet_title),
                subtitle = stringResource(R.string.settings_language_subtitle),
                options = listOf(
                    SettingsSheetOption(
                        title = stringResource(R.string.settings_language_id),
                        description = stringResource(R.string.settings_language_id_desc),
                        selected = appSettings.language == AppLanguage.INDONESIAN,
                        testTag = "settings_language_id",
                        onClick = { onSelectLanguage(AppLanguage.INDONESIAN) },
                    ),
                    SettingsSheetOption(
                        title = stringResource(R.string.settings_language_en),
                        description = stringResource(R.string.settings_language_en_desc),
                        selected = appSettings.language == AppLanguage.ENGLISH,
                        testTag = "settings_language_en",
                        onClick = { onSelectLanguage(AppLanguage.ENGLISH) },
                    ),
                ),
                onDismiss = { activeSheet = null },
            )
        }

        ActiveSettingsSheet.AUTH_METHOD -> {
            SettingsOptionBottomSheet(
                title = stringResource(R.string.security_auth_method_title),
                subtitle = stringResource(R.string.security_auth_method_desc),
                options = listOf(
                    SettingsSheetOption(
                        title = stringResource(R.string.security_method_pin_only),
                        description = stringResource(R.string.security_method_pin_only_desc),
                        icon = Icons.Outlined.Pin,
                        selected = securityState.authMethod == LockAuthMethod.PIN_ONLY,
                        enabled = true,
                        testTag = "auth_method_pin_only",
                        onClick = { onSelectAuthMethod(LockAuthMethod.PIN_ONLY) },
                    ),
                    SettingsSheetOption(
                        title = stringResource(R.string.security_method_biometric_pin),
                        description = if (biometricSupported) {
                            stringResource(R.string.security_method_biometric_pin_desc)
                        } else {
                            bioSubtitle
                        },
                        icon = Icons.Outlined.Fingerprint,
                        selected = securityState.authMethod == LockAuthMethod.BIOMETRIC_AND_PIN && biometricSupported,
                        enabled = biometricSupported,
                        testTag = "auth_method_biometric_pin",
                        onClick = { onSelectAuthMethod(LockAuthMethod.BIOMETRIC_AND_PIN) },
                    ),
                ),
                onDismiss = { activeSheet = null },
            )
        }

        ActiveSettingsSheet.AUTO_LOCK -> {
            SettingsOptionBottomSheet(
                title = stringResource(R.string.security_auto_lock_title),
                subtitle = stringResource(R.string.security_auto_lock_desc),
                options = listOf(
                    SettingsSheetOption(
                        title = stringResource(R.string.security_auto_lock_immediate),
                        selected = appSettings.autoLockTimeout == AutoLockTimeout.IMMEDIATE,
                        testTag = "settings_autolock_immediate",
                        onClick = { onSelectAutoLockTimeout(AutoLockTimeout.IMMEDIATE) },
                    ),
                    SettingsSheetOption(
                        title = stringResource(R.string.security_auto_lock_1m),
                        selected = appSettings.autoLockTimeout == AutoLockTimeout.ONE_MINUTE,
                        testTag = "settings_autolock_1m",
                        onClick = { onSelectAutoLockTimeout(AutoLockTimeout.ONE_MINUTE) },
                    ),
                    SettingsSheetOption(
                        title = stringResource(R.string.security_auto_lock_5m),
                        selected = appSettings.autoLockTimeout == AutoLockTimeout.FIVE_MINUTES,
                        testTag = "settings_autolock_5m",
                        onClick = { onSelectAutoLockTimeout(AutoLockTimeout.FIVE_MINUTES) },
                    ),
                    SettingsSheetOption(
                        title = stringResource(R.string.security_auto_lock_15m),
                        selected = appSettings.autoLockTimeout == AutoLockTimeout.FIFTEEN_MINUTES,
                        testTag = "settings_autolock_15m",
                        onClick = { onSelectAutoLockTimeout(AutoLockTimeout.FIFTEEN_MINUTES) },
                    ),
                ),
                onDismiss = { activeSheet = null },
            )
        }

        ActiveSettingsSheet.SORT_ORDER -> {
            SettingsOptionBottomSheet(
                title = stringResource(R.string.settings_sort_order_title),
                subtitle = stringResource(R.string.settings_sort_order_desc),
                options = listOf(
                    SettingsSheetOption(
                        title = stringResource(R.string.settings_sort_updated_desc),
                        selected = appSettings.sortOrder == NoteSortOrder.UPDATED_DESC,
                        testTag = "settings_sort_updated",
                        onClick = { onSelectSortOrder(NoteSortOrder.UPDATED_DESC) },
                    ),
                    SettingsSheetOption(
                        title = stringResource(R.string.settings_sort_created_desc),
                        selected = appSettings.sortOrder == NoteSortOrder.CREATED_DESC,
                        testTag = "settings_sort_created",
                        onClick = { onSelectSortOrder(NoteSortOrder.CREATED_DESC) },
                    ),
                    SettingsSheetOption(
                        title = stringResource(R.string.settings_sort_title_asc),
                        selected = appSettings.sortOrder == NoteSortOrder.TITLE_ASC,
                        testTag = "settings_sort_title",
                        onClick = { onSelectSortOrder(NoteSortOrder.TITLE_ASC) },
                    ),
                ),
                onDismiss = { activeSheet = null },
            )
        }

        ActiveSettingsSheet.NOTE_LAYOUT -> {
            SettingsOptionBottomSheet(
                title = stringResource(R.string.settings_default_layout_title),
                subtitle = stringResource(R.string.settings_default_layout_desc),
                options = listOf(
                    SettingsSheetOption(
                        title = stringResource(R.string.settings_default_layout_list),
                        icon = Icons.Outlined.ViewAgenda,
                        selected = !appSettings.defaultGridView,
                        testTag = "settings_layout_list",
                        onClick = { onSelectDefaultGridView(false) },
                    ),
                    SettingsSheetOption(
                        title = stringResource(R.string.settings_default_layout_grid),
                        icon = Icons.Outlined.GridView,
                        selected = appSettings.defaultGridView,
                        testTag = "settings_layout_grid",
                        onClick = { onSelectDefaultGridView(true) },
                    ),
                ),
                onDismiss = { activeSheet = null },
            )
        }

        ActiveSettingsSheet.PAPER_TINT -> {
            PaperTintBottomSheet(
                selectedKey = appSettings.defaultPaperTintKey,
                onSelect = onSelectDefaultPaperTint,
                onDismiss = { activeSheet = null },
            )
        }

        null -> Unit
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text(stringResource(R.string.settings_privacy_title)) },
            text = {
                Text(
                    text = stringResource(R.string.settings_privacy_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            },
        )
    }
}

@Composable
private fun SettingsSearchResultsList(
    results: List<SettingsSearchEntry>,
    onSelectResult: (SettingsSearchEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (results.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(32.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Text(
                text = stringResource(R.string.settings_search_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        items(results.size, key = { results[it].id }) { idx ->
            val item = results[idx]
            Surface(
                onClick = { onSelectResult(item) },
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_search_result_${item.id}"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(item.titleRes),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(item.categoryRes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SecuritySectionCard(
    securityState: LockSecurityState,
    biometricSupported: Boolean,
    bioSubtitle: String,
    activeAuthMethodLabel: String,
    activeAutoLockLabel: String,
    highlighted: Boolean,
    onCreatePin: () -> Unit,
    onChangePin: () -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onOpenAuthMethodSheet: () -> Unit,
    onOpenAutoLockSheet: () -> Unit,
) {
    val biometricToggleEnabled = securityState.isPinConfigured && biometricSupported

    SettingsSectionCard(
        title = stringResource(R.string.settings_section_security),
        icon = Icons.Outlined.Shield,
        highlighted = highlighted,
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Lock,
                    contentDescription = null,
                    tint = if (securityState.isPinConfigured) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(
                        if (securityState.isPinConfigured) {
                            R.string.security_pin_status_ready
                        } else {
                            R.string.security_pin_status_unset
                        }
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (securityState.isPinConfigured) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        SettingsActionRow(
            icon = if (securityState.isPinConfigured) Icons.Outlined.Key else Icons.Outlined.Pin,
            title = stringResource(
                if (securityState.isPinConfigured) R.string.security_pin_change else R.string.security_pin_create
            ),
            subtitle = stringResource(
                if (securityState.isPinConfigured) R.string.security_pin_change_desc else R.string.security_pin_create_desc
            ),
            onClick = {
                if (securityState.isPinConfigured) onChangePin() else onCreatePin()
            },
            testTag = "security_pin_action_row",
        )

        Spacer(modifier = Modifier.height(10.dp))

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.55f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Fingerprint,
                    contentDescription = null,
                    tint = if (biometricToggleEnabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    },
                    modifier = Modifier.size(22.dp),
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.security_biometric_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = bioSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Switch(
                    checked = securityState.biometricEnabled && biometricSupported,
                    onCheckedChange = onToggleBiometric,
                    enabled = biometricToggleEnabled,
                    modifier = Modifier.testTag("security_biometric_switch"),
                )
            }
        }

        if (securityState.isPinConfigured) {
            CompactSectionDivider()

            SettingsPickerRow(
                title = stringResource(R.string.security_auth_method_title),
                description = stringResource(R.string.security_auth_method_desc),
                activeValue = activeAuthMethodLabel,
                onClick = onOpenAuthMethodSheet,
                testTag = "security_auth_method_row",
            )
        }

        CompactSectionDivider()

        SettingsPickerRow(
            title = stringResource(R.string.security_auto_lock_title),
            description = stringResource(R.string.security_auto_lock_desc),
            activeValue = activeAutoLockLabel,
            leadingIcon = Icons.Outlined.Timer,
            onClick = onOpenAutoLockSheet,
            testTag = "settings_autolock_row",
        )
    }
}

@Composable
private fun SyncAndBackupSectionCard(
    user: FirebaseUser,
    appSettings: AppSettings,
    syncStatus: SyncStatus,
    lastSyncError: UiText?,
    totalNotesCount: Int,
    highlighted: Boolean,
    onToggleAutoSync: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onBackupClick: () -> Unit,
    onRestoreClick: () -> Unit,
) {
    val effectiveSyncStatus = if (appSettings.autoSyncEnabled) syncStatus else SyncStatus.OFFLINE

    SettingsSectionCard(
        title = stringResource(R.string.settings_section_sync),
        icon = Icons.Outlined.CloudSync,
        highlighted = highlighted,
    ) {
        // Real Sync Telemetry Card
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.settings_sync_status_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    CloudSyncPill(syncStatus = effectiveSyncStatus)
                }

                if (effectiveSyncStatus == SyncStatus.SYNCING) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = stringResource(R.string.settings_sync_in_progress),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                if (!user.email.isNullOrBlank()) {
                    Text(
                        text = user.email.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                KeyValueInfoRow(
                    label = stringResource(R.string.settings_sync_last_time_label),
                    value = if (appSettings.lastSuccessfulSyncMillis > 0L) {
                        formatSettingsDateTime(appSettings.lastSuccessfulSyncMillis)
                    } else {
                        stringResource(R.string.settings_sync_never)
                    },
                )
                KeyValueInfoRow(
                    label = stringResource(R.string.settings_sync_count_label),
                    value = stringResource(R.string.settings_sync_count_value, totalNotesCount),
                )

                if (lastSyncError != null) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(
                                    R.string.settings_sync_error_prefix,
                                    lastSyncError.asComposableString(),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = onSyncNow,
                        enabled = appSettings.autoSyncEnabled,
                        modifier = Modifier.testTag("settings_sync_now_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(text = stringResource(R.string.settings_sync_now))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Switch) {
                    onToggleAutoSync(!appSettings.autoSyncEnabled)
                }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.settings_auto_sync_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(
                        if (appSettings.autoSyncEnabled) {
                            R.string.settings_auto_sync_desc
                        } else {
                            R.string.settings_auto_sync_paused
                        }
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Switch(
                checked = appSettings.autoSyncEnabled,
                onCheckedChange = onToggleAutoSync,
                modifier = Modifier.testTag("settings_auto_sync_switch"),
            )
        }

        SectionInnerDivider()

        // Last Backup Metadata Card (real data only)
        val backup = appSettings.backupMetadata
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.settings_backup_info_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (backup.hasBackup) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = if (backup.lastBackupSuccess) {
                                    Icons.Outlined.CheckCircle
                                } else {
                                    Icons.Outlined.ErrorOutline
                                },
                                contentDescription = null,
                                tint = if (backup.lastBackupSuccess) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = stringResource(
                                    if (backup.lastBackupSuccess) {
                                        R.string.settings_backup_status_success
                                    } else {
                                        R.string.settings_backup_status_failed
                                    }
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (backup.lastBackupSuccess) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                            )
                        }
                    }
                }

                if (!backup.hasBackup) {
                    Text(
                        text = stringResource(R.string.settings_backup_none),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    KeyValueInfoRow(
                        label = stringResource(R.string.settings_backup_time_label),
                        value = formatSettingsDateTime(backup.lastBackupAtMillis),
                    )
                    if (backup.lastBackupSuccess) {
                        KeyValueInfoRow(
                            label = stringResource(R.string.settings_backup_size_label),
                            value = formatByteSize(backup.lastBackupSizeBytes),
                        )
                    }
                    if (backup.lastBackupLocation.isNotBlank()) {
                        KeyValueInfoRow(
                            label = stringResource(R.string.settings_backup_location_label),
                            value = backup.lastBackupLocation,
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        SettingsActionRow(
            icon = Icons.Outlined.UploadFile,
            title = stringResource(R.string.settings_backup_title),
            subtitle = stringResource(R.string.settings_backup_desc),
            onClick = onBackupClick,
            testTag = "settings_backup_row",
        )

        Spacer(modifier = Modifier.height(8.dp))

        SettingsActionRow(
            icon = Icons.Outlined.DownloadForOffline,
            title = stringResource(R.string.settings_restore_title),
            subtitle = stringResource(R.string.settings_restore_desc),
            onClick = onRestoreClick,
            testTag = "settings_restore_row",
        )
    }
}

@Composable
private fun StorageInfoSectionCard(
    metrics: NotesStorageMetrics,
    highlighted: Boolean,
) {
    SettingsSectionCard(
        title = stringResource(R.string.settings_section_storage),
        icon = Icons.Outlined.Storage,
        highlighted = highlighted,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            KeyValueInfoRow(
                label = stringResource(R.string.settings_storage_total_notes),
                value = metrics.totalNotes.toString(),
            )
            KeyValueInfoRow(
                label = stringResource(R.string.settings_storage_locked_notes),
                value = metrics.lockedNotes.toString(),
            )
            KeyValueInfoRow(
                label = stringResource(R.string.settings_storage_pinned_notes),
                value = metrics.pinnedNotes.toString(),
            )
            KeyValueInfoRow(
                label = stringResource(R.string.settings_storage_archived_notes),
                value = metrics.archivedNotes.toString(),
            )
            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                modifier = Modifier.padding(vertical = 4.dp),
            )
            KeyValueInfoRow(
                label = stringResource(R.string.settings_storage_total_size),
                value = formatByteSize(metrics.totalBytes),
                emphasizeValue = true,
            )
        }
    }
}

@Composable
private fun KeyValueInfoRow(
    label: String,
    value: String,
    emphasizeValue: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp),
        )
        Text(
            text = value,
            style = if (emphasizeValue) {
                MaterialTheme.typography.titleSmall
            } else {
                MaterialTheme.typography.bodySmall
            },
            color = if (emphasizeValue) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    icon: ImageVector,
    highlighted: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = title.uppercase(Locale.getDefault()),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(
                width = if (highlighted) 2.dp else 1.dp,
                color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun CompactSectionDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
        modifier = Modifier.padding(vertical = 6.dp),
    )
}

@Composable
private fun SectionInnerDivider() {
    Spacer(modifier = Modifier.height(14.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
    Spacer(modifier = Modifier.height(14.dp))
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(21.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Outlined.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
