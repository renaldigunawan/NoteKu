package com.example.settings

import com.example.data.Note
import com.example.data.NoteLimits
import com.example.data.NotePaperTint
import org.json.JSONArray
import org.json.JSONObject

data class BackupNoteRecord(
    val title: String,
    val content: String,
    val pinned: Boolean,
    val archived: Boolean,
    val locked: Boolean,
    val encryptedContent: String,
    val colorKey: String,
    val tags: List<String>,
)

/**
 * Serializes and parses NoteKu JSON backups while strictly preserving encryption for locked notes.
 * Locked notes are always exported with empty plaintext content and their AES-256-GCM ciphertext.
 */
object NotesBackupManager {
    private const val BACKUP_FORMAT_VERSION = 1
    private const val MAX_RESTORE_NOTES = 1000

    fun exportToJson(notes: List<Note>): String {
        val root = JSONObject()
        root.put("app", "NoteKu")
        root.put("version", BACKUP_FORMAT_VERSION)
        root.put("exportedAtMillis", System.currentTimeMillis())

        val notesArray = JSONArray()
        notes.forEach { note ->
            val obj = JSONObject()
            obj.put("title", note.title.take(NoteLimits.MAX_TITLE_LENGTH))
            // Never export plaintext content for locked notes
            if (note.locked) {
                obj.put("content", "")
                obj.put("locked", true)
                obj.put("encryptedContent", note.encryptedContent.take(NoteLimits.MAX_ENCRYPTED_CONTENT_LENGTH))
            } else {
                obj.put("content", note.content.take(NoteLimits.MAX_CONTENT_LENGTH))
                obj.put("locked", false)
                obj.put("encryptedContent", "")
            }
            obj.put("pinned", note.pinned)
            obj.put("archived", note.archived)
            obj.put("colorKey", NotePaperTint.fromKey(note.colorKey).key)

            val tagsArray = JSONArray()
            note.tags.take(NoteLimits.MAX_TAGS).forEach { tag ->
                tagsArray.put(tag.take(NoteLimits.MAX_TAG_LENGTH))
            }
            obj.put("tags", tagsArray)
            notesArray.put(obj)
        }
        root.put("notes", notesArray)
        return root.toString(2)
    }

    fun parseFromJson(jsonText: String): Result<List<BackupNoteRecord>> = runCatching {
        val trimmed = jsonText.trim()
        require(trimmed.isNotEmpty()) { "File cadangan kosong." }
        val root = JSONObject(trimmed)
        require(root.has("notes")) { "Format file cadangan NoteKu tidak valid." }

        val notesArray = root.getJSONArray("notes")
        val count = minOf(notesArray.length(), MAX_RESTORE_NOTES)
        val result = ArrayList<BackupNoteRecord>(count)
        for (i in 0 until count) {
            val item = notesArray.optJSONObject(i) ?: continue
            val locked = item.optBoolean("locked", false)
            val encrypted = if (locked) {
                item.optString("encryptedContent", "").take(NoteLimits.MAX_ENCRYPTED_CONTENT_LENGTH)
            } else {
                ""
            }
            val plain = if (locked) {
                ""
            } else {
                item.optString("content", "").take(NoteLimits.MAX_CONTENT_LENGTH)
            }
            val tagsList = buildList<String> {
                val arr = item.optJSONArray("tags")
                if (arr != null) {
                    for (t in 0 until minOf(arr.length(), NoteLimits.MAX_TAGS)) {
                        val tag = arr.optString(t, "").trim().take(NoteLimits.MAX_TAG_LENGTH)
                        if (tag.isNotEmpty() && none { it.equals(tag, ignoreCase = true) }) {
                            add(tag)
                        }
                    }
                }
            }
            val title = item.optString("title", "").trim().take(NoteLimits.MAX_TITLE_LENGTH)
            if (title.isNotEmpty() || plain.isNotEmpty() || encrypted.isNotEmpty()) {
                result.add(
                    BackupNoteRecord(
                        title = title,
                        content = plain,
                        pinned = item.optBoolean("pinned", false),
                        archived = item.optBoolean("archived", false),
                        locked = locked,
                        encryptedContent = encrypted,
                        colorKey = NotePaperTint.fromKey(item.optString("colorKey", null)).key,
                        tags = tagsList,
                    )
                )
            }
        }
        result
    }
}
