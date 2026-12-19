package com.example.data

import androidx.annotation.Keep
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.Color
import com.example.R
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.PaperSurface
import com.example.ui.theme.TintBlushDark
import com.example.ui.theme.TintBlushLight
import com.example.ui.theme.TintMistDark
import com.example.ui.theme.TintMistLight
import com.example.ui.theme.TintSageDark
import com.example.ui.theme.TintSageLight
import com.example.ui.theme.TintSandDark
import com.example.ui.theme.TintSandLight
import com.example.ui.theme.TintSkyDark
import com.example.ui.theme.TintSkyLight
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

object NoteLimits {
    const val MAX_TITLE_LENGTH = 200
    const val MAX_CONTENT_LENGTH = 50000
    const val MAX_ENCRYPTED_CONTENT_LENGTH = 120000
    const val MAX_TAGS = 5
    const val MAX_TAG_LENGTH = 30
}

@Keep
@IgnoreExtraProperties
data class Note(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val content: String = "",
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val locked: Boolean = false,
    val encryptedContent: String = "",
    val colorKey: String = NotePaperTint.DEFAULT.key,
    val tags: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    val paperTint: NotePaperTint
        get() = NotePaperTint.fromKey(colorKey)

    val effectiveTimestamp: Timestamp
        get() = updatedAt ?: createdAt ?: Timestamp(0, 0)
}

enum class NotePaperTint(
    val key: String,
    @StringRes val labelRes: Int,
    val lightColor: Color,
    val darkColor: Color,
) {
    DEFAULT("default", R.string.tint_default, PaperSurface, ObsidianSurface),
    SAND("sand", R.string.tint_sand, TintSandLight, TintSandDark),
    SAGE("sage", R.string.tint_sage, TintSageLight, TintSageDark),
    SKY("sky", R.string.tint_sky, TintSkyLight, TintSkyDark),
    BLUSH("blush", R.string.tint_blush, TintBlushLight, TintBlushDark),
    MIST("mist", R.string.tint_mist, TintMistLight, TintMistDark);

    fun colorForTheme(darkTheme: Boolean): Color = if (darkTheme) darkColor else lightColor

    companion object {
        fun fromKey(raw: String?): NotePaperTint =
            entries.firstOrNull { it.key == raw } ?: DEFAULT
    }
}

enum class SyncStatus {
    SYNCED,
    SYNCING,
    OFFLINE,
}

data class NotesSnapshotData(
    val notes: List<Note>,
    val hasPendingWrites: Boolean,
    val isFromCache: Boolean,
) {
    val syncStatus: SyncStatus
        get() = when {
            hasPendingWrites -> SyncStatus.SYNCING
            isFromCache -> SyncStatus.OFFLINE
            else -> SyncStatus.SYNCED
        }
}
