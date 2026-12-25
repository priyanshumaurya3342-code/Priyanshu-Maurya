package com.example.data

import android.content.Context
import com.example.R
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

private const val MAX_TITLE_LENGTH = 120
private const val MAX_PREVIEW_LENGTH = 200
private const val MAX_MESSAGE_LENGTH = 20000
private const val MAX_DELETE_BATCH_SIZE = 400

class ChatRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing chat history.")

    private fun conversationsRef(userId: String) =
        db.collection("users").document(userId).collection("conversations")

    private fun messagesRef(userId: String, conversationId: String) =
        conversationsRef(userId).document(conversationId).collection("messages")

    fun observeConversations(userId: String): Flow<List<Conversation>> = flow {
        val path = "users/$userId/conversations"
        emitAll(
            conversationsRef(userId)
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Conversation::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeMessages(userId: String, conversationId: String): Flow<List<ChatMessage>> = flow {
        val path = "users/$userId/conversations/$conversationId/messages"
        emitAll(
            messagesRef(userId, conversationId)
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ChatMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val toLog = firestoreError ?: (error as? Exception)
                    if (toLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(toLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    /**
     * Atomically creates a new conversation document and its initial user message
     * so `existsAfter()` in security rules is guaranteed to succeed.
     */
    suspend fun createConversationWithFirstMessage(
        userId: String,
        text: String,
        inputSource: InputSource,
        language: ReplyLanguage,
    ): Result<String> {
        val convRef = conversationsRef(userId).document()
        val msgRef = convRef.collection("messages").document()
        val path = convRef.path
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing write." }
            val trimmed = text.trim()
            require(trimmed.isNotEmpty()) { "Message cannot be empty." }
            val boundedText = trimmed.take(MAX_MESSAGE_LENGTH)
            val title = deriveConversationTitle(boundedText).take(MAX_TITLE_LENGTH)
            val preview = deriveMessagePreview(boundedText).take(MAX_PREVIEW_LENGTH)

            val convPayload = mapOf(
                "userId" to uid,
                "title" to title,
                "lastMessagePreview" to preview,
                "languagePreference" to language.code,
                "messageCount" to 1L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            val msgPayload = mapOf(
                "userId" to uid,
                "role" to ChatRole.USER.code,
                "text" to boundedText,
                "inputSource" to inputSource.code,
                "createdAt" to FieldValue.serverTimestamp(),
            )

            val batch = db.batch()
            batch.set(convRef, convPayload)
            batch.set(msgRef, msgPayload)
            batch.commit().await()
            Result.success(convRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    /**
     * Appends a user or assistant message and updates conversation metadata atomically.
     */
    suspend fun appendMessage(
        userId: String,
        conversationId: String,
        role: ChatRole,
        text: String,
        inputSource: InputSource,
        language: ReplyLanguage,
        nextMessageCount: Long,
    ): Result<String> {
        val convRef = conversationsRef(userId).document(conversationId)
        val msgRef = convRef.collection("messages").document()
        val path = msgRef.path
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing write." }
            require(conversationId.isNotBlank()) { "Conversation ID cannot be blank." }
            val trimmed = text.trim()
            require(trimmed.isNotEmpty()) { "Message cannot be empty." }
            val boundedText = trimmed.take(MAX_MESSAGE_LENGTH)
            val preview = deriveMessagePreview(boundedText).take(MAX_PREVIEW_LENGTH)
            val safeCount = nextMessageCount.coerceIn(1L, 2000L)

            val msgPayload = mapOf(
                "userId" to uid,
                "role" to role.code,
                "text" to boundedText,
                "inputSource" to inputSource.code,
                "createdAt" to FieldValue.serverTimestamp(),
            )
            val convUpdate = mapOf(
                "lastMessagePreview" to preview,
                "languagePreference" to language.code,
                "messageCount" to safeCount,
                "updatedAt" to FieldValue.serverTimestamp(),
            )

            val batch = db.batch()
            batch.set(msgRef, msgPayload)
            batch.update(convRef, convUpdate)
            batch.commit().await()
            Result.success(msgRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    suspend fun updateConversationLanguage(
        userId: String,
        conversationId: String,
        language: ReplyLanguage,
    ): Result<Unit> {
        val path = "users/$userId/conversations/$conversationId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing write." }
            require(conversationId.isNotBlank()) { "Conversation ID cannot be blank." }
            conversationsRef(userId).document(conversationId)
                .update(
                    mapOf(
                        "languagePreference" to language.code,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteConversation(
        userId: String,
        conversationId: String,
    ): Result<Unit> {
        val path = "users/$userId/conversations/$conversationId"
        return try {
            val uid = requireUserId()
            check(uid == userId) { "Signed-in user changed; refusing delete." }
            require(conversationId.isNotBlank()) { "Conversation ID cannot be blank." }

            val msgsSnapshot = messagesRef(userId, conversationId).get().await()
            val msgDocs = msgsSnapshot.documents
            for (chunk in msgDocs.chunked(MAX_DELETE_BATCH_SIZE)) {
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            conversationsRef(userId).document(conversationId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }
}
