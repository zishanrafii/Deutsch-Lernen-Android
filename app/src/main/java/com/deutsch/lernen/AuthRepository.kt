package com.deutsch.lernen

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

data class SessionUser(
    val uid: String,
    val displayName: String,
    val email: String?,
    val photoUrl: String?,
    val xp: Long = 0,
    val streak: Long = 0,
    val masteredWords: Long = 0,
    val sessions: Long = 0
)

class AuthRepository(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance()
) {
    val currentUser get() = auth.currentUser

    suspend fun signIn(email: String, password: String): SessionUser {
        val result = auth.signInWithEmailAndPassword(email.trim(), password).await()
        val user = requireNotNull(result.user)
        ensureUserDocument(user.uid, user.displayName ?: "Lerner", user.email.orEmpty(), user.photoUrl?.toString().orEmpty())
        return loadSession(user.uid)
    }

    suspend fun register(name: String, email: String, password: String): SessionUser {
        val result = auth.createUserWithEmailAndPassword(email.trim(), password).await()
        val user = requireNotNull(result.user)
        val profile = com.google.firebase.auth.UserProfileChangeRequest.Builder()
            .setDisplayName(name.trim()).build()
        user.updateProfile(profile).await()
        ensureUserDocument(user.uid, name.trim(), user.email.orEmpty(), user.photoUrl?.toString().orEmpty())
        return loadSession(user.uid)
    }

    suspend fun signInWithGoogleIdToken(idToken: String): SessionUser {
        val credential = GoogleAuthProvider.getCredential(idToken, null)
        val result = auth.signInWithCredential(credential).await()
        val user = requireNotNull(result.user)
        ensureUserDocument(user.uid, user.displayName ?: "Lerner", user.email.orEmpty(), user.photoUrl?.toString().orEmpty())
        return loadSession(user.uid)
    }

    suspend fun sendPasswordReset(email: String) {
        auth.sendPasswordResetEmail(email.trim()).await()
    }

    suspend fun signOut() = auth.signOut()

    private suspend fun ensureUserDocument(uid: String, name: String, email: String, photo: String) {
        val ref = db.collection("users").document(uid)
        val snap = ref.get().await()
        if (!snap.exists()) {
            // Create only user-editable fields; privileged role/plan/banned values remain server-controlled.
            ref.set(mapOf(
                "displayName" to name,
                "email" to email,
                "photoURL" to photo,
                "xp" to 0,
                "createdAt" to FieldValue.serverTimestamp()
            )).await()
        } else {
            ref.update("lastLogin", FieldValue.serverTimestamp())
        }
        // Only the four fields explicitly allowed by publicProfiles rules.
        val profile = ref.get().await().data ?: emptyMap<String, Any>()
        db.collection("publicProfiles").document(uid).set(mapOf(
            "displayName" to (profile["displayName"] as? String ?: name),
            "photoURL" to (profile["photoURL"] as? String ?: photo),
            "xp" to (profile["xp"] as? Number ?: 0),
            "createdAt" to (profile["createdAt"] ?: FieldValue.serverTimestamp())
        )).await()
    }


    suspend fun loadProfileData(uid: String): Map<String, Any?> {
        return db.collection("users").document(uid).get().await().data ?: emptyMap()
    }

    suspend fun saveProfile(uid: String, fields: Map<String, Any?>) {
        val ref = db.collection("users").document(uid)
        ref.update(fields.filterValues { it != null }).await()
        val snap = ref.get().await()
        val data = snap.data ?: emptyMap()
        db.collection("publicProfiles").document(uid).set(mapOf(
            "displayName" to (data["displayName"] as? String ?: "Lerner"),
            "photoURL" to (data["photoURL"] as? String ?: ""),
            "xp" to (data["xp"] as? Number ?: 0),
            "createdAt" to (data["createdAt"] ?: FieldValue.serverTimestamp())
        )).await()
        val current = auth.currentUser
        val newName = fields["displayName"] as? String
        if (current != null && newName != null && newName != current.displayName) {
            current.updateProfile(
                com.google.firebase.auth.UserProfileChangeRequest.Builder()
                    .setDisplayName(newName).build()
            ).await()
        }
    }

    suspend fun loadMasteredIds(uid: String): Set<String> {
        val data = db.collection("users").document(uid).get().await().data ?: return emptySet()
        return (data["masteredVocabIds"] as? List<*>)?.filterIsInstance<String>()?.toSet() ?: emptySet()
    }

    /**
     * Same write as the website's woerterbuch pages: arrayUnion on `masteredVocabIds` + 5 XP.
     * Compatible with firestore.rules (XP delta <= 300, array never shrinks).
     */
    suspend fun markVocabMastered(uid: String, wordId: String) {
        db.collection("users").document(uid).update(
            mapOf(
                "masteredVocabIds" to FieldValue.arrayUnion(wordId),
                "xp" to FieldValue.increment(5)
            )
        ).await()
    }

    data class QuizSubState(val bestScore: Int, val attempts: Int, val completed: Boolean)

    /** users/{uid}/quizStats/{level}/sublevels/{n} — same layout the website's quiz pages read. */
    suspend fun loadQuizProgress(uid: String, level: String): Map<Int, QuizSubState> {
        val snap = db.collection("users").document(uid).collection("quizStats").document(level)
            .collection("sublevels").get().await()
        return snap.documents.mapNotNull { d ->
            val n = d.id.toIntOrNull() ?: return@mapNotNull null
            n to QuizSubState(
                (d.getLong("bestScore") ?: 0L).toInt(),
                (d.getLong("attempts") ?: 0L).toInt(),
                d.getBoolean("completed") ?: false
            )
        }.toMap()
    }

    /**
     * Awards XP on the user doc first (allowed by rules: delta <= 300, max quiz award is 250),
     * then saves sub-level progress. The sub-level write needs the quizStats rule (see NATIVE_PORT_STATUS.md);
     * if it is denied we report it instead of hiding it.
     * @return null on full success, otherwise a message about the part that failed.
     */
    suspend fun saveQuizResult(
        uid: String, level: String, sub: Int, totalSubs: Int, pct: Int, passed: Boolean,
        correct: Int, asked: Int, xp: Int, prev: QuizSubState?
    ): String? {
        db.collection("users").document(uid).update(
            mapOf(
                "xp" to FieldValue.increment(xp.toLong()),
                "totalCorrect" to FieldValue.increment(correct.toLong()),
                "sessions" to FieldValue.increment(1)
            )
        ).await()
        return try {
            val levelRef = db.collection("users").document(uid).collection("quizStats").document(level)
            levelRef.collection("sublevels").document(sub.toString()).set(
                mapOf(
                    "unlocked" to true,
                    "bestScore" to maxOf(prev?.bestScore ?: 0, pct),
                    "attempts" to (prev?.attempts ?: 0) + 1,
                    "completed" to (passed || prev?.completed == true)
                )
            ).await()
            levelRef.set(
                mapOf(
                    "totalCorrect" to FieldValue.increment(correct.toLong()),
                    "totalQuestions" to FieldValue.increment(asked.toLong()),
                    "totalXp" to FieldValue.increment(xp.toLong()),
                    "sessions" to FieldValue.increment(1)
                ),
                com.google.firebase.firestore.SetOptions.merge()
            ).await()
            null
        } catch (e: Exception) {
            "XP সংরক্ষিত হয়েছে, কিন্তু Stufe progress লেখা যায়নি (${e.message})"
        }
    }

    data class LeaderEntry(val uid: String, val name: String, val photo: String, val xp: Long)

    /** publicProfiles is the rules-approved public mirror (users/{uid} is private). */
    suspend fun loadLeaderboard(limit: Long = 50): List<LeaderEntry> {
        val snap = db.collection("publicProfiles")
            .orderBy("xp", com.google.firebase.firestore.Query.Direction.DESCENDING)
            .limit(limit).get().await()
        return snap.documents.map { d ->
            LeaderEntry(d.id, d.getString("displayName") ?: "Lerner", d.getString("photoURL") ?: "", d.getLong("xp") ?: 0L)
        }
    }

    // ── Generic learning-progress writes (same field names as the website) ──

    /** Grammar / Hören: xp + arrayUnion on completedTopics. */
    suspend fun completeTopic(uid: String, topicId: String, xp: Int) {
        db.collection("users").document(uid).update(
            mapOf("xp" to FieldValue.increment(xp.toLong()), "completedTopics" to FieldValue.arrayUnion(topicId))
        ).await()
    }

    suspend fun completeReading(uid: String, slug: String, xp: Int, correct: Int) {
        db.collection("users").document(uid).update(
            mapOf(
                "xp" to FieldValue.increment(xp.toLong()),
                "sessions" to FieldValue.increment(1),
                "totalCorrect" to FieldValue.increment(correct.toLong()),
                "completedReadings" to FieldValue.arrayUnion(slug)
            )
        ).await()
    }

    suspend fun completeShadowing(uid: String, setId: String, xp: Int) {
        db.collection("users").document(uid).update(
            mapOf(
                "shadowingDone" to FieldValue.arrayUnion(setId),
                "xp" to FieldValue.increment(xp.toLong()),
                "sessions" to FieldValue.increment(1)
            )
        ).await()
    }

    /** Daily speaking tasks: list resets when the date changes (same as sprechen.html). */
    suspend fun saveSpeakingTasks(uid: String, done: List<String>, date: String, xp: Int) {
        val fields = mutableMapOf<String, Any>(
            "speakingTasksDone" to done, "speakingTasksDate" to date, "sessions" to FieldValue.increment(1)
        )
        if (xp > 0) fields["xp"] = FieldValue.increment(xp.toLong())
        db.collection("users").document(uid).update(fields).await()
    }

    data class WritingFeedback(val corrected: String, val errors: List<Triple<String, String, String>>, val overall: String, val score: Int)

    /** Calls the same Cloud Function as schreiben.html. The Claude API key stays on the server. */
    suspend fun requestWritingFeedback(text: String, level: String): WritingFeedback =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val conn = java.net.URL("https://us-central1-deutsch-lernen-bd.cloudfunctions.net/writingFeedback")
                .openConnection() as java.net.HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.connectTimeout = 15000; conn.readTimeout = 60000
                conn.setRequestProperty("Content-Type", "application/json")
                // writingFeedback now requires a Firebase ID token (see functions/index.js)
                val token = auth.currentUser?.getIdToken(false)?.await()?.token
                    ?: throw IllegalStateException("Sign in required")
                conn.setRequestProperty("Authorization", "Bearer $token")
                conn.doOutput = true
                conn.outputStream.use { it.write(org.json.JSONObject().put("text", text).put("level", level).toString().toByteArray(Charsets.UTF_8)) }
                val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
                val body = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val json = org.json.JSONObject(body)
                if (conn.responseCode !in 200..299) throw IllegalStateException(json.optString("error", "Feedback পাওয়া যায়নি"))
                val errs = json.optJSONArray("errors")
                WritingFeedback(
                    json.optString("corrected_text"),
                    List(errs?.length() ?: 0) { i ->
                        val e = errs!!.getJSONObject(i)
                        Triple(e.optString("original"), e.optString("correction"), e.optString("explanation_bn"))
                    },
                    json.optString("overall_feedback_bn"),
                    json.optInt("score", 0)
                )
            } finally { conn.disconnect() }
        }

    suspend fun saveWriting(uid: String, level: String, text: String, fb: WritingFeedback, xp: Int) {
        db.collection("writings").add(
            mapOf(
                "uid" to uid, "level" to level, "text" to text, "correctedText" to fb.corrected,
                "score" to fb.score,
                "errors" to fb.errors.map { mapOf("original" to it.first, "correction" to it.second, "explanation_bn" to it.third) },
                "overallFeedback" to fb.overall, "xpAwarded" to xp, "createdAt" to FieldValue.serverTimestamp()
            )
        ).await()
        db.collection("users").document(uid).update("xp", FieldValue.increment(xp.toLong())).await()
    }

    /** Same gate as prufung.html: admin, or subscriptions/{uid}.active with a future expiryDate. */
    suspend fun hasProAccess(uid: String): Boolean {
        val user = db.collection("users").document(uid).get().await().data
        if (user?.get("role") == "admin") return true
        val sub = db.collection("subscriptions").document(uid).get().await()
        if (!sub.exists() || sub.getBoolean("active") != true) return false
        val expiry = sub.get("expiryDate")
        return when (expiry) {
            is com.google.firebase.Timestamp -> expiry.toDate().after(java.util.Date())
            else -> false
        }
    }

    suspend fun saveExamAttempt(
        uid: String, level: String, lesenPct: Int, hoerenPct: Int, schreibenScore: Int, overall: Int, passed: Boolean, writing: String
    ) {
        db.collection("exam_attempts").add(
            mapOf(
                "uid" to uid, "level" to level, "lesenScore" to lesenPct, "hoerenScore" to hoerenPct,
                "schreibenScore" to schreibenScore, "overallScore" to overall, "passed" to passed,
                "writingText" to writing, "createdAt" to FieldValue.serverTimestamp()
            )
        ).await()
        if (passed) db.collection("users").document(uid).update("xp", FieldValue.increment(150)).await()
    }

    // ───────────── Freunde & Chat (same collections/rules as freunde.html + chat.html) ─────────────

    data class FriendRequest(val id: String, val from: String, val to: String, val status: String)
    data class PublicProfile(val uid: String, val name: String, val photo: String, val xp: Long)
    data class ChatMessage(
        val id: String, val senderId: String, val text: String, val deleted: Boolean, val millis: Long,
        val type: String = "text", val mediaUrl: String = "", val fileName: String = "",
        val reactions: Map<String, String> = emptyMap(), val replyName: String = "", val replyText: String = "",
        val seenBy: List<String> = emptyList(), val edited: Boolean = false
    )
    data class Presence(val online: Boolean, val lastMillis: Long)
    data class Conversation(val id: String, val type: String, val participants: List<String>, val title: String, val lastText: String, val lastMillis: Long, val unread: Long, val names: Map<String, String> = emptyMap(), val isGroup: Boolean = false,
        val admin: String = "", val pinnedId: String = "", val pinnedText: String = "")

    suspend fun loadFriendRequests(uid: String): List<FriendRequest> {
        val sent = db.collection("friendRequests").whereEqualTo("from", uid).get().await()
        val received = db.collection("friendRequests").whereEqualTo("to", uid).get().await()
        return (sent.documents + received.documents).distinctBy { it.id }.map {
            FriendRequest(it.id, it.getString("from") ?: "", it.getString("to") ?: "", it.getString("status") ?: "pending")
        }
    }

    suspend fun loadPublicProfile(uid: String): PublicProfile {
        val d = db.collection("publicProfiles").document(uid).get().await()
        return PublicProfile(uid, d.getString("displayName") ?: "ব্যবহারকারী", d.getString("photoURL") ?: "", d.getLong("xp") ?: 0L)
    }

    /** Prefix search on publicProfiles.displayName (case-sensitive, like Firestore range queries). */
    suspend fun searchProfiles(prefix: String, limit: Long = 20): List<PublicProfile> {
        val snap = db.collection("publicProfiles").orderBy("displayName")
            .startAt(prefix).endAt(prefix + "\uf8ff").limit(limit).get().await()
        return snap.documents.map { PublicProfile(it.id, it.getString("displayName") ?: "?", it.getString("photoURL") ?: "", it.getLong("xp") ?: 0L) }
    }

    suspend fun sendFriendRequest(from: String, to: String) {
        db.collection("friendRequests").add(
            mapOf("from" to from, "to" to to, "status" to "pending", "createdAt" to FieldValue.serverTimestamp())
        ).await()
    }

    suspend fun acceptFriendRequest(requestId: String) {
        db.collection("friendRequests").document(requestId).update("status", "accepted").await()
    }

    /** Cancel (sender), decline or unfriend (either side). */
    suspend fun deleteFriendRequest(requestId: String) {
        db.collection("friendRequests").document(requestId).delete().await()
    }

    suspend fun findOrCreateDm(me: SessionUser, other: PublicProfile): String {
        val mine = db.collection("conversations").whereArrayContains("participants", me.uid).get().await()
        mine.documents.firstOrNull { it.getString("type") == "dm" && (it.get("participants") as? List<*>)?.contains(other.uid) == true }
            ?.let { return it.id }
        val ref = db.collection("conversations").add(
            mapOf(
                "type" to "dm",
                "participants" to listOf(me.uid, other.uid),
                "participantInfo" to mapOf(
                    me.uid to mapOf("name" to me.displayName, "photo" to (me.photoUrl ?: "")),
                    other.uid to mapOf("name" to other.name, "photo" to other.photo)
                ),
                "unreadCount" to mapOf(me.uid to 0, other.uid to 0),
                "lastMessage" to null,
                "createdAt" to FieldValue.serverTimestamp()
            )
        ).await()
        return ref.id
    }

    fun listenConversations(uid: String, onChange: (List<Conversation>) -> Unit, onError: (String) -> Unit): com.google.firebase.firestore.ListenerRegistration =
        db.collection("conversations").whereArrayContains("participants", uid).addSnapshotListener { snap, e ->
            if (e != null) { onError(e.message ?: "error"); return@addSnapshotListener }
            val list = snap?.documents?.map { d ->
                val parts = (d.get("participants") as? List<*>)?.filterIsInstance<String>() ?: emptyList()
                val info = d.get("participantInfo") as? Map<*, *>
                val otherName = parts.firstOrNull { it != uid }?.let { (info?.get(it) as? Map<*, *>)?.get("name") as? String }
                val last = d.get("lastMessage") as? Map<*, *>
                val ts = last?.get("createdAt") as? com.google.firebase.Timestamp
                val unread = ((d.get("unreadCount") as? Map<*, *>)?.get(uid) as? Number)?.toLong() ?: 0L
                val names = parts.associateWith { id -> ((info?.get(id) as? Map<*, *>)?.get("name") as? String) ?: "?" }
                val group = d.getString("type") == "group"
                val lastType = last?.get("type") as? String
                Conversation(
                    d.id, d.getString("type") ?: "dm", parts,
                    if (group) (d.getString("groupName") ?: "Gruppe") else (otherName ?: "Chat"),
                    ((last?.get("text") as? String)?.takeIf { it.isNotBlank() }) ?: when (lastType) {
                        "image" -> "📷 Foto"; "audio" -> "🎤 Sprachnachricht"; "video" -> "🎬 Video"; "file" -> "📎 Datei"; else -> ""
                    },
                    ts?.toDate()?.time ?: 0L, unread, names, group,
                    d.getString("groupAdmin") ?: "",
                    ((d.get("pinned") as? Map<*, *>)?.get("id") as? String) ?: "", ((d.get("pinned") as? Map<*, *>)?.get("text") as? String) ?: ""
                )
            }.orEmpty().sortedByDescending { it.lastMillis }
            onChange(list)
        }

    fun listenMessages(convId: String, onChange: (List<ChatMessage>) -> Unit, onError: (String) -> Unit): com.google.firebase.firestore.ListenerRegistration =
        db.collection("conversations").document(convId).collection("messages")
            .orderBy("createdAt", com.google.firebase.firestore.Query.Direction.ASCENDING).limit(200)
            .addSnapshotListener { snap, e ->
                if (e != null) { onError(e.message ?: "error"); return@addSnapshotListener }
                onChange(snap?.documents?.map { d ->
                    val reply = d.get("replyTo") as? Map<*, *>
                    ChatMessage(
                        d.id, d.getString("senderId") ?: "", d.getString("text") ?: "",
                        d.getBoolean("deleted") ?: false, d.getTimestamp("createdAt")?.toDate()?.time ?: Long.MAX_VALUE,
                        d.getString("type") ?: "text", d.getString("mediaUrl") ?: "", d.getString("fileName") ?: "",
                        (d.get("reactions") as? Map<*, *>)?.entries?.mapNotNull { (k, v) -> (k as? String)?.let { a -> (v as? String)?.let { b -> a to b } } }?.toMap() ?: emptyMap(),
                        (reply?.get("senderName") as? String) ?: "", (reply?.get("text") as? String) ?: "",
                        (d.get("seenBy") as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
                        d.getBoolean("edited") ?: false
                    )
                }.orEmpty())
            }

    suspend fun sendChatMessage(
        convId: String, me: String, others: List<String>, text: String,
        type: String = "text", mediaUrl: String = "", fileName: String = "", replyName: String = "", replyText: String = ""
    ) {
        val conv = db.collection("conversations").document(convId)
        val msg = mutableMapOf<String, Any>(
            "senderId" to me, "createdAt" to FieldValue.serverTimestamp(), "seenBy" to listOf(me),
            "reactions" to emptyMap<String, Any>(), "deleted" to false, "type" to type, "text" to text
        )
        if (mediaUrl.isNotBlank()) { msg["mediaUrl"] = mediaUrl; msg["fileName"] = fileName }
        if (replyName.isNotBlank() || replyText.isNotBlank()) msg["replyTo"] = mapOf("senderName" to replyName, "text" to replyText)
        conv.collection("messages").add(msg).await()
        val updates = mutableMapOf<String, Any>(
            "lastMessage" to mapOf("text" to text, "type" to type, "senderId" to me, "createdAt" to FieldValue.serverTimestamp())
        )
        others.forEach { updates["unreadCount.$it"] = FieldValue.increment(1) }
        conv.update(updates).await()
    }

    /** Emoji reaction; pass null to remove yours (rules allow updating only `reactions`). */
    suspend fun reactToMessage(convId: String, msgId: String, uid: String, emoji: String?) {
        db.collection("conversations").document(convId).collection("messages").document(msgId)
            .update("reactions.$uid", emoji ?: FieldValue.delete()).await()
    }

    /** Soft delete of your own message (rules: only `deleted` + `text` may change). */
    suspend fun editOwnMessage(convId: String, msgId: String, newText: String) {
        db.collection("conversations").document(convId).collection("messages").document(msgId)
            .update(mapOf("text" to newText.trim().take(2000), "edited" to true)).await()
    }

    suspend fun deleteOwnMessage(convId: String, msgId: String) {
        db.collection("conversations").document(convId).collection("messages").document(msgId)
            .update(mapOf("deleted" to true, "text" to "")).await()
    }

    suspend fun markSeen(convId: String, msgId: String, uid: String) {
        db.collection("conversations").document(convId).collection("messages").document(msgId)
            .update("seenBy", FieldValue.arrayUnion(uid)).await()
    }

    suspend fun setTyping(convId: String, uid: String, typing: Boolean) {
        db.collection("conversations").document(convId).collection("typing").document(uid)
            .set(mapOf("isTyping" to typing, "updatedAt" to FieldValue.serverTimestamp())).await()
    }

    fun listenTyping(convId: String, me: String, onChange: (Set<String>) -> Unit): com.google.firebase.firestore.ListenerRegistration =
        db.collection("conversations").document(convId).collection("typing").addSnapshotListener { snap, e ->
            if (e != null) return@addSnapshotListener
            val now = System.currentTimeMillis()
            onChange(snap?.documents?.filter {
                it.id != me && it.getBoolean("isTyping") == true &&
                    now - (it.getTimestamp("updatedAt")?.toDate()?.time ?: now) < 8000
            }?.map { it.id }?.toSet().orEmpty())
        }

    /** Same heartbeat as chat.html: presence/{uid} {online, lastSeen}. */
    suspend fun setPresence(uid: String, online: Boolean) {
        db.collection("presence").document(uid)
            .set(
                if (online) mapOf("online" to true, "lastSeen" to FieldValue.serverTimestamp()) else mapOf("online" to false, "lastSeen" to FieldValue.serverTimestamp()),
                com.google.firebase.firestore.SetOptions.merge()
            ).await()
    }

    fun listenPresence(uid: String, onChange: (Presence) -> Unit): com.google.firebase.firestore.ListenerRegistration =
        db.collection("presence").document(uid).addSnapshotListener { d, _ ->
            val last = d?.getTimestamp("lastSeen")?.toDate()?.time ?: 0L
            onChange(Presence(d?.getBoolean("online") == true && System.currentTimeMillis() - last < 60000, last))
        }

    suspend fun createGroup(me: SessionUser, name: String, members: List<PublicProfile>): String {
        val all = listOf(me.uid) + members.map { it.uid }
        val info = mutableMapOf<String, Any>(me.uid to mapOf("name" to me.displayName, "photo" to (me.photoUrl ?: "")))
        members.forEach { info[it.uid] = mapOf("name" to it.name, "photo" to it.photo) }
        val ref = db.collection("conversations").add(
            mapOf(
                "type" to "group", "groupName" to name, "groupAdmin" to me.uid,
                "participants" to all, "participantInfo" to info,
                "unreadCount" to all.associateWith { 0 }, "lastMessage" to null,
                "createdAt" to FieldValue.serverTimestamp()
            )
        ).await()
        return ref.id
    }

    /** Uploads to the website's unsigned Cloudinary preset (cloud name + preset are public by design). */
    suspend fun uploadAttachment(context: android.content.Context, uri: android.net.Uri): Triple<String, String, String> =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val resolver = context.contentResolver
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
            val mime = resolver.getType(uri)
                ?: android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
                ?: "application/octet-stream"
            val (resource, type) = when {
                mime.startsWith("image/") -> "image" to "image"
                mime.startsWith("audio/") -> "video" to "audio"
                mime.startsWith("video/") -> "video" to "video"
                else -> "raw" to "file"
            }
            val boundary = "----dl" + System.currentTimeMillis()
            val conn = java.net.URL("https://api.cloudinary.com/v1_1/dumg7ln6v/$resource/upload").openConnection() as java.net.HttpURLConnection
            try {
                conn.requestMethod = "POST"; conn.doOutput = true
                conn.connectTimeout = 15000; conn.readTimeout = 120000
                conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                conn.setChunkedStreamingMode(64 * 1024)
                conn.outputStream.use { out ->
                    out.write("--$boundary\r\nContent-Disposition: form-data; name=\"upload_preset\"\r\n\r\ndeutsch_lernen_unsigned\r\n".toByteArray())
                    out.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$name\"\r\nContent-Type: $mime\r\n\r\n".toByteArray())
                    resolver.openInputStream(uri)?.use { it.copyTo(out) } ?: throw IllegalStateException("File পড়া যায়নি")
                    out.write("\r\n--$boundary--\r\n".toByteArray())
                }
                val ok = conn.responseCode in 200..299
                val body = (if (ok) conn.inputStream else conn.errorStream).bufferedReader().use { it.readText() }
                if (!ok) throw IllegalStateException("Upload ব্যর্থ (${conn.responseCode})")
                Triple(org.json.JSONObject(body).getString("secure_url"), type, name)
            } finally { conn.disconnect() }
        }

    suspend fun renameGroup(convId: String, name: String) {
        db.collection("conversations").document(convId).update("groupName", name).await()
    }

    suspend fun addGroupMembers(convId: String, members: List<PublicProfile>) {
        if (members.isEmpty()) return
        val updates = mutableMapOf<String, Any>("participants" to FieldValue.arrayUnion(*members.map { it.uid }.toTypedArray()))
        members.forEach {
            updates["participantInfo.${it.uid}"] = mapOf("name" to it.name, "photo" to it.photo)
            updates["unreadCount.${it.uid}"] = 0
        }
        db.collection("conversations").document(convId).update(updates).await()
    }

    /** Remove a member (admin) or leave the group yourself. */
    suspend fun removeFromGroup(convId: String, uid: String) {
        db.collection("conversations").document(convId).update("participants", FieldValue.arrayRemove(uid)).await()
    }

    /** Pin a message (id + text preview) or clear the pin with null. */
    suspend fun pinMessage(convId: String, msgId: String?, text: String = "") {
        db.collection("conversations").document(convId)
            .update("pinned", if (msgId == null) FieldValue.delete() else mapOf("id" to msgId, "text" to text.take(120))).await()
    }

    suspend fun markConversationRead(convId: String, uid: String) {
        db.collection("conversations").document(convId).update("unreadCount.$uid", 0).await()
    }

    data class WritingEntry(val level: String, val text: String, val corrected: String, val score: Int, val millis: Long)

    /** Own writings; sorted on the device so no composite Firestore index is needed. */
    suspend fun loadWritings(uid: String, limit: Int = 20): List<WritingEntry> =
        db.collection("writings").whereEqualTo("uid", uid).get().await().documents.map {
            WritingEntry(
                it.getString("level") ?: "", it.getString("text") ?: "", it.getString("correctedText") ?: "",
                (it.getLong("score") ?: 0L).toInt(), it.getTimestamp("createdAt")?.toDate()?.time ?: 0L
            )
        }.sortedByDescending { it.millis }.take(limit)

    suspend fun completeSpeakingTopic(uid: String, topicId: String, xp: Int) {
        db.collection("users").document(uid).update(
            mapOf(
                "completedTopics" to FieldValue.arrayUnion(topicId),
                "xp" to FieldValue.increment(xp.toLong()),
                "sessions" to FieldValue.increment(1)
            )
        ).await()
    }

    suspend fun completeTwister(uid: String, index: Int, xp: Int) {
        db.collection("users").document(uid).update(
            mapOf("zungenbrecherDone" to FieldValue.arrayUnion(index.toLong()), "xp" to FieldValue.increment(xp.toLong()))
        ).await()
    }

    suspend fun saveNotifications(uid: String, daily: Boolean, streak: Boolean) {
        db.collection("users").document(uid).update(
            "notifications", mapOf("daily" to daily, "streak" to streak)
        ).await()
    }

    suspend fun changePassword(currentPassword: String, newPassword: String) {
        val user = requireNotNull(auth.currentUser)
        val email = requireNotNull(user.email)
        val credential = com.google.firebase.auth.EmailAuthProvider.getCredential(email, currentPassword)
        user.reauthenticate(credential).await()
        user.updatePassword(newPassword).await()
    }

    fun isGoogleOnly(): Boolean {
        val providers = auth.currentUser?.providerData.orEmpty()
        return providers.isNotEmpty() && providers.all { it.providerId == "google.com" }
    }

    suspend fun loadSession(uid: String): SessionUser {
        val data = db.collection("users").document(uid).get().await().data ?: emptyMap()
        val user = auth.currentUser
        return SessionUser(
            uid = uid,
            displayName = data["displayName"] as? String ?: user?.displayName ?: "Lerner",
            email = user?.email,
            photoUrl = data["photoURL"] as? String ?: user?.photoUrl?.toString(),
            xp = (data["xp"] as? Number)?.toLong() ?: 0,
            streak = (data["streak"] as? Number)?.toLong() ?: 0,
            // The website stores mastered words in `masteredVocabIds` (array of ids).
            masteredWords = (data["masteredVocabIds"] as? List<*>)?.size?.toLong() ?: 0,
            sessions = (data["sessions"] as? Number)?.toLong() ?: 0
        )
    }

    // ───── Invite / referral (website-compatible: users/{uid}.referralCode, referralCount, referrals, referralActivity) ─────
    data class ReferralInfo(val code: String, val count: Int, val activity: List<String>)

    suspend fun loadReferral(uid: String, displayName: String): ReferralInfo {
        val d = db.collection("users").document(uid).get().await().data ?: emptyMap()
        var code = d["referralCode"] as? String
        if (code.isNullOrBlank()) {
            code = (displayName.filter { it in 'A'..'Z' || it in 'a'..'z' }.uppercase().take(4).ifEmpty { "USER" }) +
                java.util.UUID.randomUUID().toString().replace("-", "").take(4).uppercase()
            runCatching { db.collection("users").document(uid).update("referralCode", code).await() }
        }
        val referrals = (d["referrals"] as? List<*>)?.size ?: 0
        val count = ((d["referralCount"] as? Number)?.toInt() ?: 0).coerceAtLeast(referrals)
        val activity = (d["referralActivity"] as? List<*>)?.map { a ->
            (a as? Map<*, *>)?.let { (it["name"] ?: it["displayName"] ?: "Neuer Lerner").toString() } ?: a.toString()
        }.orEmpty()
        return ReferralInfo(code!!, count, activity.reversed().take(10))
    }

    // ───── Community feed (collection community_posts; rules: create needs uid==auth.uid, update may only touch `likes`) ─────
    data class CommunityPost(val id: String, val uid: String, val name: String, val text: String, val likes: List<String>, val createdAt: Long)

    suspend fun loadCommunityPosts(): List<CommunityPost> =
        db.collection("community_posts").orderBy("createdAt", com.google.firebase.firestore.Query.Direction.DESCENDING).limit(50).get().await().documents.map { doc ->
            CommunityPost(
                doc.id, doc.getString("uid").orEmpty(), doc.getString("name") ?: doc.getString("displayName") ?: "Lerner", doc.getString("text").orEmpty(),
                (doc.get("likes") as? List<*>)?.filterIsInstance<String>().orEmpty(),
                doc.getTimestamp("createdAt")?.toDate()?.time ?: 0L
            )
        }

    suspend fun createCommunityPost(uid: String, name: String, text: String) {
        db.collection("community_posts").add(
            mapOf("uid" to uid, "name" to name, "text" to text.trim().take(500), "likes" to emptyList<String>(), "createdAt" to FieldValue.serverTimestamp())
        ).await()
    }

    suspend fun toggleCommunityLike(postId: String, uid: String, liked: Boolean) {
        db.collection("community_posts").document(postId)
            .update("likes", if (liked) FieldValue.arrayRemove(uid) else FieldValue.arrayUnion(uid)).await()
    }

    suspend fun deleteCommunityPost(postId: String) {
        db.collection("community_posts").document(postId).delete().await()
    }
}
