package com.example.ui.settings

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudSync
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R
import com.example.data.Note
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class SettingsSectionId {
    APPEARANCE,
    LANGUAGE,
    SECURITY,
    NOTES,
    SYNC,
    STORAGE,
    ABOUT,
}

data class SettingsSearchEntry(
    val id: String,
    val sectionId: SettingsSectionId,
    @StringRes val titleRes: Int,
    @StringRes val categoryRes: Int,
    val icon: ImageVector,
    val keywords: List<String>,
)

data class NotesStorageMetrics(
    val totalNotes: Int,
    val lockedNotes: Int,
    val pinnedNotes: Int,
    val archivedNotes: Int,
    val totalBytes: Long,
)

fun calculateNotesStorageMetrics(notes: List<Note>): NotesStorageMetrics {
    var totalBytes = 0L
    var lockedCount = 0
    var pinnedCount = 0
    var archivedCount = 0

    for (note in notes) {
        if (note.locked) lockedCount++
        if (note.pinned && !note.archived) pinnedCount++
        if (note.archived) archivedCount++

        totalBytes += note.id.toByteArray(StandardCharsets.UTF_8).size
        totalBytes += note.title.toByteArray(StandardCharsets.UTF_8).size
        totalBytes += if (note.locked) {
            note.encryptedContent.toByteArray(StandardCharsets.UTF_8).size
        } else {
            note.content.toByteArray(StandardCharsets.UTF_8).size
        }
        totalBytes += note.colorKey.toByteArray(StandardCharsets.UTF_8).size
        for (tag in note.tags) {
            totalBytes += tag.toByteArray(StandardCharsets.UTF_8).size
        }
        // Account for per-document metadata fields (timestamps, booleans, owner ID)
        totalBytes += 64L
    }

    return NotesStorageMetrics(
        totalNotes = notes.size,
        lockedNotes = lockedCount,
        pinnedNotes = pinnedCount,
        archivedNotes = archivedCount,
        totalBytes = totalBytes,
    )
}

fun formatByteSize(bytes: Long): String {
    val safeBytes = bytes.coerceAtLeast(0L)
    return when {
        safeBytes < 1024L -> "$safeBytes B"
        safeBytes < 1024L * 1024L -> String.format(Locale.getDefault(), "%.1f KB", safeBytes / 1024.0)
        else -> String.format(Locale.getDefault(), "%.2f MB", safeBytes / (1024.0 * 1024.0))
    }
}

fun formatSettingsDateTime(timestampMillis: Long): String {
    val formatter = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
    return formatter.format(Date(timestampMillis))
}

fun resolveBackupLocationLabel(context: Context, uri: Uri): String {
    var displayName: String? = null
    runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    displayName = cursor.getString(idx)
                }
            }
        }
    }
    val fileName = displayName?.takeIf { it.isNotBlank() }
        ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        ?: "NoteKu_Backup.json"

    val authority = uri.authority.orEmpty().lowercase(Locale.ROOT)
    val providerLabel = when {
        authority.contains("docs.storage") || authority.contains("drive") ->
            context.getString(R.string.settings_backup_location_drive)
        authority.contains("downloads") ->
            context.getString(R.string.settings_backup_location_downloads)
        else ->
            context.getString(R.string.settings_backup_location_device)
    }
    return "$providerLabel / $fileName"
}

val SETTINGS_SEARCH_CATALOG: List<SettingsSearchEntry> = listOf(
    SettingsSearchEntry(
        id = "theme",
        sectionId = SettingsSectionId.APPEARANCE,
        titleRes = R.string.settings_theme_title,
        categoryRes = R.string.settings_section_appearance,
        icon = Icons.Outlined.Palette,
        keywords = listOf(
            "tema", "tampilan", "mode gelap", "mode terang", "gelap", "terang", "sistem",
            "theme", "appearance", "dark mode", "light mode", "dark", "light", "follow system", "color"
        ),
    ),
    SettingsSearchEntry(
        id = "language",
        sectionId = SettingsSectionId.LANGUAGE,
        titleRes = R.string.settings_language_title,
        categoryRes = R.string.settings_section_language,
        icon = Icons.Outlined.Translate,
        keywords = listOf(
            "bahasa", "indonesia", "inggris", "terjemahan",
            "language", "english", "indonesian", "locale", "i18n"
        ),
    ),
    SettingsSearchEntry(
        id = "pin",
        sectionId = SettingsSectionId.SECURITY,
        titleRes = R.string.security_pin_change,
        categoryRes = R.string.settings_section_security,
        icon = Icons.Outlined.Shield,
        keywords = listOf(
            "pin", "keamanan", "kunci", "buat pin", "ganti pin", "sandi", "enkripsi",
            "security", "lock", "create pin", "change pin", "password", "encryption"
        ),
    ),
    SettingsSearchEntry(
        id = "biometric",
        sectionId = SettingsSectionId.SECURITY,
        titleRes = R.string.security_biometric_title,
        categoryRes = R.string.settings_section_security,
        icon = Icons.Outlined.Shield,
        keywords = listOf(
            "biometrik", "sidik jari", "wajah", "metode autentikasi", "autentikasi",
            "biometric", "fingerprint", "face", "authentication", "method"
        ),
    ),
    SettingsSearchEntry(
        id = "auto_lock",
        sectionId = SettingsSectionId.SECURITY,
        titleRes = R.string.security_auto_lock_title,
        categoryRes = R.string.settings_section_security,
        icon = Icons.Outlined.Shield,
        keywords = listOf(
            "penguncian otomatis", "kunci otomatis", "otomatis", "langsung", "menit", "waktu kunci",
            "auto lock", "autolock", "timeout", "immediately", "minute", "minutes", "background"
        ),
    ),
    SettingsSearchEntry(
        id = "sort_order",
        sectionId = SettingsSectionId.NOTES,
        titleRes = R.string.settings_sort_order_title,
        categoryRes = R.string.settings_section_notes,
        icon = Icons.Outlined.Description,
        keywords = listOf(
            "urutan", "urutkan", "terbaru", "judul", "pengaturan catatan",
            "sort", "order", "updated", "created", "title", "note settings"
        ),
    ),
    SettingsSearchEntry(
        id = "confirm_delete",
        sectionId = SettingsSectionId.NOTES,
        titleRes = R.string.settings_confirm_delete_title,
        categoryRes = R.string.settings_section_notes,
        icon = Icons.Outlined.Description,
        keywords = listOf(
            "konfirmasi", "hapus", "menghapus", "dialog",
            "confirm", "delete", "confirmation", "remove"
        ),
    ),
    SettingsSearchEntry(
        id = "note_layout",
        sectionId = SettingsSectionId.NOTES,
        titleRes = R.string.settings_default_layout_title,
        categoryRes = R.string.settings_section_notes,
        icon = Icons.Outlined.Description,
        keywords = listOf(
            "tampilan daftar catatan", "tata letak", "tampilan default", "daftar", "kisi",
            "note list layout", "default layout", "layout", "list", "grid"
        ),
    ),
    SettingsSearchEntry(
        id = "paper_tint",
        sectionId = SettingsSectionId.NOTES,
        titleRes = R.string.settings_default_tint_title,
        categoryRes = R.string.settings_section_notes,
        icon = Icons.Outlined.Description,
        keywords = listOf(
            "warna kertas", "warna kertas default", "kertas", "pasir", "daun", "langit", "senja", "kabut",
            "paper color", "default paper color", "tint", "color", "sand", "sage", "sky", "blush", "mist"
        ),
    ),
    SettingsSearchEntry(
        id = "sync",
        sectionId = SettingsSectionId.SYNC,
        titleRes = R.string.settings_sync_status_title,
        categoryRes = R.string.settings_section_sync,
        icon = Icons.Outlined.CloudSync,
        keywords = listOf(
            "sinkronisasi", "cloud", "otomatis", "status sinkronisasi", "firestore", "sinkron",
            "sync", "auto-sync", "cloud sync", "last synced", "offline"
        ),
    ),
    SettingsSearchEntry(
        id = "backup_restore",
        sectionId = SettingsSectionId.SYNC,
        titleRes = R.string.settings_backup_title,
        categoryRes = R.string.settings_section_sync,
        icon = Icons.Outlined.CloudSync,
        keywords = listOf(
            "backup", "cadangkan", "cadangan", "restore", "pulihkan", "ekspor", "impor", "json",
            "back up", "export", "import", "last backup"
        ),
    ),
    SettingsSearchEntry(
        id = "storage",
        sectionId = SettingsSectionId.STORAGE,
        titleRes = R.string.settings_section_storage,
        categoryRes = R.string.settings_section_storage,
        icon = Icons.Outlined.Storage,
        keywords = listOf(
            "penyimpanan", "ukuran", "jumlah catatan", "total catatan", "disematkan", "arsip", "terkunci",
            "storage", "size", "space", "total notes", "pinned", "archived", "locked", "data"
        ),
    ),
    SettingsSearchEntry(
        id = "about",
        sectionId = SettingsSectionId.ABOUT,
        titleRes = R.string.settings_about_version_title,
        categoryRes = R.string.settings_section_about,
        icon = Icons.Outlined.Info,
        keywords = listOf(
            "tentang", "versi", "informasi", "kebijakan privasi", "privasi",
            "about", "version", "info", "privacy policy", "privacy", "noteku"
        ),
    ),
)

fun filterSettingsEntries(
    context: Context,
    query: String,
): List<SettingsSearchEntry> {
    val clean = query.trim().lowercase(Locale.ROOT)
    if (clean.isEmpty()) return emptyList()
    return SETTINGS_SEARCH_CATALOG.filter { entry ->
        val title = context.getString(entry.titleRes).lowercase(Locale.ROOT)
        val category = context.getString(entry.categoryRes).lowercase(Locale.ROOT)
        title.contains(clean) ||
            category.contains(clean) ||
            entry.keywords.any { it.contains(clean) }
    }
}
