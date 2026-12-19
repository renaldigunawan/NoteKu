package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class NotesRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(expectedUserId: String? = null): String {
        val uid = auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Pengguna harus masuk dengan Google terlebih dahulu.")
        if (expectedUserId != null) {
            check(uid == expectedUserId) { "Sesi pengguna berubah; operasi dibatalkan." }
        }
        return uid
    }

    private fun notesCollection(userId: String) =
        db.collection("users").document(userId).collection("notes")

    private fun sanitizeTitle(title: String): String =
        title.trim().take(NoteLimits.MAX_TITLE_LENGTH)

    private fun sanitizeContent(content: String): String =
        content.take(NoteLimits.MAX_CONTENT_LENGTH)

    private fun sanitizeTags(tags: List<String>): List<String> =
        tags.asSequence()
            .map { it.trim().take(NoteLimits.MAX_TAG_LENGTH) }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(NoteLimits.MAX_TAGS)
            .toList()

    private fun sanitizeColorKey(colorKey: String): String =
        NotePaperTint.fromKey(colorKey).key

    fun observeNotes(userId: String): Flow<NotesSnapshotData> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/notes"
        emitAll(
            notesCollection(uid)
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    val notes = snapshot.toObjects(
                        Note::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
                    NotesSnapshotData(
                        notes = notes,
                        hasPendingWrites = snapshot.metadata.hasPendingWrites(),
                        isFromCache = snapshot.metadata.isFromCache(),
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun createNote(
        userId: String,
        title: String,
        content: String,
        pinned: Boolean = false,
        archived: Boolean = false,
        locked: Boolean = false,
        encryptedContent: String = "",
        colorKey: String = NotePaperTint.DEFAULT.key,
        tags: List<String> = emptyList(),
    ): Result<String> {
        var docPath = "users/$userId/notes"
        return try {
            val uid = requireUserId(userId)
            val docRef = notesCollection(uid).document()
            docPath = docRef.path
            val safePlainContent = if (locked) "" else sanitizeContent(content)
            val safeEncryptedContent = if (locked) encryptedContent else ""
            require(safeEncryptedContent.length <= NoteLimits.MAX_ENCRYPTED_CONTENT_LENGTH) {
                "Ukuran catatan terenkripsi melebihi batas."
            }
            val payload = mapOf(
                "userId" to uid,
                "title" to sanitizeTitle(title),
                "content" to safePlainContent,
                "pinned" to pinned,
                "archived" to archived,
                "locked" to locked,
                "encryptedContent" to safeEncryptedContent,
                "colorKey" to sanitizeColorKey(colorKey),
                "tags" to sanitizeTags(tags),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateNote(
        userId: String,
        noteId: String,
        title: String,
        content: String,
        pinned: Boolean,
        archived: Boolean,
        locked: Boolean = false,
        encryptedContent: String = "",
        colorKey: String,
        tags: List<String>,
    ): Result<Unit> {
        var docPath = "users/$userId/notes/$noteId"
        return try {
            val uid = requireUserId(userId)
            require(noteId.isNotBlank()) { "ID catatan tidak boleh kosong." }
            val safePlainContent = if (locked) "" else sanitizeContent(content)
            val safeEncryptedContent = if (locked) encryptedContent else ""
            require(safeEncryptedContent.length <= NoteLimits.MAX_ENCRYPTED_CONTENT_LENGTH) {
                "Ukuran catatan terenkripsi melebihi batas."
            }
            val docRef = notesCollection(uid).document(noteId)
            docPath = docRef.path
            val payload = mapOf(
                "title" to sanitizeTitle(title),
                "content" to safePlainContent,
                "pinned" to pinned,
                "archived" to archived,
                "locked" to locked,
                "encryptedContent" to safeEncryptedContent,
                "colorKey" to sanitizeColorKey(colorKey),
                "tags" to sanitizeTags(tags),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.update(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun lockNote(
        userId: String,
        noteId: String,
        encryptedContent: String,
    ): Result<Unit> {
        var docPath = "users/$userId/notes/$noteId"
        return try {
            val uid = requireUserId(userId)
            require(noteId.isNotBlank()) { "ID catatan tidak boleh kosong." }
            require(encryptedContent.length <= NoteLimits.MAX_ENCRYPTED_CONTENT_LENGTH) {
                "Ukuran catatan terenkripsi melebihi batas."
            }
            val docRef = notesCollection(uid).document(noteId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "locked" to true,
                    "content" to "",
                    "encryptedContent" to encryptedContent,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun unlockNote(
        userId: String,
        noteId: String,
        decryptedContent: String,
    ): Result<Unit> {
        var docPath = "users/$userId/notes/$noteId"
        return try {
            val uid = requireUserId(userId)
            require(noteId.isNotBlank()) { "ID catatan tidak boleh kosong." }
            val docRef = notesCollection(uid).document(noteId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "locked" to false,
                    "content" to sanitizeContent(decryptedContent),
                    "encryptedContent" to "",
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun togglePinned(
        userId: String,
        noteId: String,
        pinned: Boolean,
    ): Result<Unit> {
        var docPath = "users/$userId/notes/$noteId"
        return try {
            val uid = requireUserId(userId)
            require(noteId.isNotBlank()) { "ID catatan tidak boleh kosong." }
            val docRef = notesCollection(uid).document(noteId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "pinned" to pinned,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun toggleArchived(
        userId: String,
        noteId: String,
        archived: Boolean,
        currentPinned: Boolean,
    ): Result<Unit> {
        var docPath = "users/$userId/notes/$noteId"
        return try {
            val uid = requireUserId(userId)
            require(noteId.isNotBlank()) { "ID catatan tidak boleh kosong." }
            val docRef = notesCollection(uid).document(noteId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "archived" to archived,
                    "pinned" to if (archived) false else currentPinned,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteNote(
        userId: String,
        noteId: String,
    ): Result<Unit> {
        var docPath = "users/$userId/notes/$noteId"
        return try {
            val uid = requireUserId(userId)
            require(noteId.isNotBlank()) { "ID catatan tidak boleh kosong." }
            val docRef = notesCollection(uid).document(noteId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun setNetworkSyncEnabled(enabled: Boolean): Result<Unit> {
        return try {
            if (enabled) {
                db.enableNetwork().await()
            } else {
                db.disableNetwork().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
