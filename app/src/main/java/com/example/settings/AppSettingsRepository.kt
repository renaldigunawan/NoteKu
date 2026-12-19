package com.example.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.NotePaperTint
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.noteKuSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "noteku_app_settings"
)

enum class AppThemeMode(val key: String) {
    SYSTEM("system"),
    DARK("dark"),
    LIGHT("light");

    companion object {
        fun fromKey(raw: String?): AppThemeMode =
            entries.firstOrNull { it.key == raw } ?: SYSTEM
    }
}

enum class AppLanguage(val tag: String) {
    INDONESIAN("id"),
    ENGLISH("en");

    companion object {
        fun fromTag(raw: String?): AppLanguage =
            entries.firstOrNull { it.tag == raw } ?: INDONESIAN
    }
}

enum class AutoLockTimeout(val key: String, val durationMillis: Long) {
    IMMEDIATE("immediate", 0L),
    ONE_MINUTE("1m", 60_000L),
    FIVE_MINUTES("5m", 300_000L),
    FIFTEEN_MINUTES("15m", 900_000L);

    companion object {
        fun fromKey(raw: String?): AutoLockTimeout =
            entries.firstOrNull { it.key == raw } ?: IMMEDIATE
    }
}

enum class NoteSortOrder(val key: String) {
    UPDATED_DESC("updated_desc"),
    CREATED_DESC("created_desc"),
    TITLE_ASC("title_asc");

    companion object {
        fun fromKey(raw: String?): NoteSortOrder =
            entries.firstOrNull { it.key == raw } ?: UPDATED_DESC
    }
}

data class BackupMetadata(
    val hasBackup: Boolean = false,
    val lastBackupAtMillis: Long = 0L,
    val lastBackupSuccess: Boolean = false,
    val lastBackupSizeBytes: Long = 0L,
    val lastBackupLocation: String = "",
)

data class AppSettings(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val language: AppLanguage = AppLanguage.INDONESIAN,
    val autoLockTimeout: AutoLockTimeout = AutoLockTimeout.IMMEDIATE,
    val sortOrder: NoteSortOrder = NoteSortOrder.UPDATED_DESC,
    val confirmBeforeDelete: Boolean = true,
    val defaultGridView: Boolean = false,
    val defaultPaperTintKey: String = NotePaperTint.DEFAULT.key,
    val autoSyncEnabled: Boolean = true,
    val lastSuccessfulSyncMillis: Long = 0L,
    val backupMetadata: BackupMetadata = BackupMetadata(),
)

class AppSettingsRepository(context: Context) {
    private val dataStore = context.applicationContext.noteKuSettingsDataStore

    val settingsFlow: Flow<AppSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val backupTime = prefs[KEY_LAST_BACKUP_TIME] ?: 0L
            AppSettings(
                themeMode = AppThemeMode.fromKey(prefs[KEY_THEME_MODE]),
                language = AppLanguage.fromTag(prefs[KEY_LANGUAGE]),
                autoLockTimeout = AutoLockTimeout.fromKey(prefs[KEY_AUTO_LOCK_TIMEOUT]),
                sortOrder = NoteSortOrder.fromKey(prefs[KEY_SORT_ORDER]),
                confirmBeforeDelete = prefs[KEY_CONFIRM_DELETE] ?: true,
                defaultGridView = prefs[KEY_DEFAULT_GRID_VIEW] ?: false,
                defaultPaperTintKey = NotePaperTint.fromKey(prefs[KEY_DEFAULT_PAPER_TINT]).key,
                autoSyncEnabled = prefs[KEY_AUTO_SYNC] ?: true,
                lastSuccessfulSyncMillis = prefs[KEY_LAST_SYNC_TIME] ?: 0L,
                backupMetadata = BackupMetadata(
                    hasBackup = backupTime > 0L,
                    lastBackupAtMillis = backupTime,
                    lastBackupSuccess = prefs[KEY_LAST_BACKUP_SUCCESS] ?: false,
                    lastBackupSizeBytes = prefs[KEY_LAST_BACKUP_SIZE] ?: 0L,
                    lastBackupLocation = prefs[KEY_LAST_BACKUP_LOCATION].orEmpty(),
                ),
            )
        }

    suspend fun setThemeMode(mode: AppThemeMode) {
        dataStore.edit { it[KEY_THEME_MODE] = mode.key }
    }

    suspend fun setLanguage(language: AppLanguage) {
        dataStore.edit { it[KEY_LANGUAGE] = language.tag }
    }

    suspend fun setAutoLockTimeout(timeout: AutoLockTimeout) {
        dataStore.edit { it[KEY_AUTO_LOCK_TIMEOUT] = timeout.key }
    }

    suspend fun setSortOrder(order: NoteSortOrder) {
        dataStore.edit { it[KEY_SORT_ORDER] = order.key }
    }

    suspend fun setConfirmBeforeDelete(enabled: Boolean) {
        dataStore.edit { it[KEY_CONFIRM_DELETE] = enabled }
    }

    suspend fun setDefaultGridView(isGrid: Boolean) {
        dataStore.edit { it[KEY_DEFAULT_GRID_VIEW] = isGrid }
    }

    suspend fun setDefaultPaperTint(tint: NotePaperTint) {
        dataStore.edit { it[KEY_DEFAULT_PAPER_TINT] = tint.key }
    }

    suspend fun setAutoSyncEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_AUTO_SYNC] = enabled }
    }

    suspend fun recordSuccessfulSync(timestampMillis: Long) {
        dataStore.edit { it[KEY_LAST_SYNC_TIME] = timestampMillis }
    }

    suspend fun recordBackupResult(
        timestampMillis: Long,
        success: Boolean,
        sizeBytes: Long,
        location: String,
    ) {
        dataStore.edit {
            it[KEY_LAST_BACKUP_TIME] = timestampMillis
            it[KEY_LAST_BACKUP_SUCCESS] = success
            it[KEY_LAST_BACKUP_SIZE] = sizeBytes.coerceAtLeast(0L)
            it[KEY_LAST_BACKUP_LOCATION] = location
        }
    }

    private companion object {
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_LANGUAGE = stringPreferencesKey("app_language")
        val KEY_AUTO_LOCK_TIMEOUT = stringPreferencesKey("auto_lock_timeout")
        val KEY_SORT_ORDER = stringPreferencesKey("note_sort_order")
        val KEY_CONFIRM_DELETE = booleanPreferencesKey("confirm_before_delete")
        val KEY_DEFAULT_GRID_VIEW = booleanPreferencesKey("default_grid_view")
        val KEY_DEFAULT_PAPER_TINT = stringPreferencesKey("default_paper_tint")
        val KEY_AUTO_SYNC = booleanPreferencesKey("auto_sync_enabled")
        val KEY_LAST_SYNC_TIME = longPreferencesKey("last_sync_success_millis")
        val KEY_LAST_BACKUP_TIME = longPreferencesKey("last_backup_time_millis")
        val KEY_LAST_BACKUP_SUCCESS = booleanPreferencesKey("last_backup_success")
        val KEY_LAST_BACKUP_SIZE = longPreferencesKey("last_backup_size_bytes")
        val KEY_LAST_BACKUP_LOCATION = stringPreferencesKey("last_backup_location")
    }
}
