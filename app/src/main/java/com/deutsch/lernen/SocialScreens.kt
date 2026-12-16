package com.deutsch.lernen

import androidx.activity.compose.BackHandler
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun other(req: AuthRepository.FriendRequest, me: String) = if (req.from == me) req.to else req.from

// ───────────────────────── Freunde ─────────────────────────

@Composable
fun FriendsScreen(user: SessionUser, guest: Boolean, repo: AuthRepository, onBack: () -> Unit, onOpenChat: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf("friends") }
    var requests by remember { mutableStateOf<List<AuthRepository.FriendRequest>>(emptyList()) }
    val profiles = remember { mutableStateMapOf<String, AuthRepository.PublicProfile>() }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<AuthRepository.PublicProfile>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    suspend fun refresh() {
        runCatching { repo.loadFriendRequests(user.uid) }
            .onSuccess { list ->
                requests = list
                list.map { other(it, user.uid) }.distinct().filter { it !in profiles }.forEach { id ->
                    runCatching { repo.loadPublicProfile(id) }.onSuccess { profiles[id] = it }
                }
            }
            .onFailure { status = "লোড করা যায়নি: ${it.message}" }
    }
    LaunchedEffect(user.uid, guest) { if (!guest) refresh() }

    fun act(block: suspend () -> Unit) {
        scope.launch {
            busy = true; status = null
            try { block(); refresh() } catch (e: Exception) { status = "সমস্যা হয়েছে: ${e.message}" }
            busy = false
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Header("Freunde · বন্ধু", onBack)
        if (guest) { Text("বন্ধু যোগ করতে sign in করো।", color = Muted); return@Column }
        status?.let { Text(it, color = Rose, fontSize = 12.sp) }
        val friends = requests.filter { it.status == "accepted" }
        val incoming = requests.filter { it.status == "pending" && it.to == user.uid }
        val outgoing = requests.filter { it.status == "pending" && it.from == user.uid }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = tab == "friends", onClick = { tab = "friends" }, label = { Text("Freunde ${friends.size}") })
            FilterChip(selected = tab == "requests", onClick = { tab = "requests" }, label = { Text("Anfragen ${incoming.size}") })
            FilterChip(selected = tab == "search", onClick = { tab = "search" }, label = { Text("Suchen") })
        }
        Spacer(Modifier.height(10.dp))
        fun name(id: String) = profiles[id]?.name ?: "…"
        when (tab) {
            "friends" -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (friends.isEmpty()) item { Text("এখনো কোনো বন্ধু নেই। Suchen থেকে খুঁজে নাও।", color = Muted, fontSize = 13.sp) }
                items(friends, key = { it.id }) { r ->
                    val id = other(r, user.uid)
                    PersonRow(name(id), "${profiles[id]?.xp ?: 0} XP") {
                        TextButton(enabled = !busy, onClick = {
                            act {
                                val p = profiles[id] ?: repo.loadPublicProfile(id)
                                onOpenChat(repo.findOrCreateDm(user, p))
                            }
                        }) { Text("Chat") }
                        TextButton(enabled = !busy, onClick = { act { repo.deleteFriendRequest(r.id) } }) { Text("Entfernen", color = Rose) }
                    }
                }
            }
            "requests" -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (incoming.isEmpty() && outgoing.isEmpty()) item { Text("কোনো pending request নেই।", color = Muted, fontSize = 13.sp) }
                items(incoming, key = { it.id }) { r ->
                    PersonRow(name(r.from), "আপনাকে request পাঠিয়েছে") {
                        Button(enabled = !busy, onClick = { act { repo.acceptFriendRequest(r.id) } }, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)) { Text("Annehmen") }
                        TextButton(enabled = !busy, onClick = { act { repo.deleteFriendRequest(r.id) } }) { Text("Ablehnen", color = Rose) }
                    }
                }
                items(outgoing, key = { it.id }) { r ->
                    PersonRow(name(r.to), "আপনি request পাঠিয়েছেন") {
                        TextButton(enabled = !busy, onClick = { act { repo.deleteFriendRequest(r.id) } }) { Text("Abbrechen", color = Rose) }
                    }
                }
            }
            else -> {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text("নাম দিয়ে খুঁজুন (বড়/ছোট হাতের অক্ষর মিলতে হবে)") }, colors = fieldColors()
                )
                Spacer(Modifier.height(6.dp))
                Button(
                    enabled = !busy && query.trim().length >= 2,
                    onClick = {
                        act { results = repo.searchProfiles(query.trim()).filter { it.uid != user.uid }; results.forEach { profiles[it.uid] = it } }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)
                ) { Text("Suchen", fontWeight = FontWeight.Bold) }
                Spacer(Modifier.height(8.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(results, key = { it.uid }) { p ->
                        val existing = requests.firstOrNull { other(it, user.uid) == p.uid }
                        PersonRow(p.name, "${p.xp} XP") {
                            when {
                                existing?.status == "accepted" -> Text("✓ Freund", color = Teal, fontSize = 12.sp)
                                existing != null -> Text("Pending", color = Muted, fontSize = 12.sp)
                                else -> Button(enabled = !busy, onClick = { act { repo.sendFriendRequest(user.uid, p.uid) } }, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)) { Text("Hinzufügen") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PersonRow(title: String, subtitle: String, actions: @Composable RowScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = CardSurface), shape = RoundedCornerShape(14.dp)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Gold, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(subtitle, color = Muted, fontSize = 11.sp)
            }
            actions()
        }
    }
}

// ───────────────────────── Chat ─────────────────────────

private val REACTIONS = listOf("👍", "❤️", "😂", "😮", "😢", "🙏")

private class VoiceRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var file: File? = null

    fun start(): Boolean = try {
        val f = File(context.cacheDir, "voice-${System.currentTimeMillis()}.m4a")
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
        r.setOutputFile(f.absolutePath)
        r.prepare(); r.start()
        recorder = r; file = f; true
    } catch (e: Exception) { recorder?.release(); recorder = null; false }

    /** Returns the recorded file, or null when the recording was too short / failed. */
    fun stop(): File? {
        val r = recorder ?: return null
        recorder = null
        return try { r.stop(); r.release(); file } catch (e: Exception) { r.release(); null }
    }
}

/** One shared player so only one voice message plays at a time. */
private object VoicePlayer {
    private var player: MediaPlayer? = null
    var playingUrl: String? = null
    fun toggle(url: String, onState: () -> Unit) {
        if (playingUrl == url) { stop(); onState(); return }
        stop()
        val p = MediaPlayer()
        try {
            p.setDataSource(url)
            p.setOnPreparedListener { it.start() }
            p.setOnCompletionListener { stop(); onState() }
            p.setOnErrorListener { _, _, _ -> stop(); onState(); true }
            p.prepareAsync()
            player = p; playingUrl = url
        } catch (e: Exception) { p.release() }
        onState()
    }
    fun stop() { try { player?.release() } catch (_: Exception) { }; player = null; playingUrl = null }
}

/** Live 1-to-1 / group chat on the website's `conversations` collection: text, photo/file/video, voice, replies, reactions, typing, presence. */
@Composable
fun ChatScreen(user: SessionUser, guest: Boolean, repo: AuthRepository, startConversationId: String?, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var conversations by remember { mutableStateOf<List<AuthRepository.Conversation>>(emptyList()) }
    var openId by remember { mutableStateOf(startConversationId) }
    var error by remember { mutableStateOf<String?>(null) }
    var showGroupDialog by remember { mutableStateOf(false) }
    var friends by remember { mutableStateOf<List<AuthRepository.PublicProfile>>(emptyList()) }
    var partnerPresence by remember { mutableStateOf<AuthRepository.Presence?>(null) }
    var searching by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    var showGroupInfo by remember { mutableStateOf(false) }

    DisposableEffect(user.uid, guest) {
        if (guest) return@DisposableEffect onDispose { }
        val reg = repo.listenConversations(user.uid, { conversations = it }, { error = "Chat লোড হয়নি: $it" })
        onDispose { reg.remove() }
    }
    // presence heartbeat, same cadence as chat.html (every 25 s while this screen is open)
    LaunchedEffect(user.uid, guest) {
        if (guest) return@LaunchedEffect
        while (true) { runCatching { repo.setPresence(user.uid, true) }; delay(25_000) }
    }
    DisposableEffect(user.uid, guest) { onDispose { if (!guest) scope.launch { runCatching { repo.setPresence(user.uid, false) } } } }
    BackHandler(enabled = openId != null) { openId = null; searching = false; searchText = "" }

    val conv = conversations.firstOrNull { it.id == openId }
    val partnerId = conv?.takeIf { !it.isGroup }?.participants?.firstOrNull { it != user.uid }
    DisposableEffect(partnerId) {
        partnerPresence = null
        val reg = partnerId?.let { id -> repo.listenPresence(id) { partnerPresence = it } }
        onDispose { reg?.remove() }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Header(if (openId != null) (conv?.title ?: "Chat") else "Chat · বার্তা") { if (openId != null) openId = null else onBack() }
        if (guest) { Text("Chat করতে sign in করো।", color = Muted); return@Column }
        error?.let { Text(it, color = Rose, fontSize = 12.sp) }
        val id = openId
        if (id == null) {
            OutlinedButton(onClick = {
                showGroupDialog = true
                scope.launch {
                    runCatching {
                        val reqs = repo.loadFriendRequests(user.uid).filter { it.status == "accepted" }
                        friends = reqs.map { if (it.from == user.uid) it.to else it.from }.distinct().map { repo.loadPublicProfile(it) }
                    }.onFailure { error = "বন্ধুদের লোড করা যায়নি: ${it.message}" }
                }
            }) { Text("👥 Neue Gruppe") }
            Spacer(Modifier.height(8.dp))
            if (conversations.isEmpty()) Text("কোনো কথোপকথন নেই। Freunde থেকে বন্ধুর সাথে Chat শুরু করো।", color = Muted, fontSize = 13.sp)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(conversations, key = { it.id }) { c ->
                    Card(
                        onClick = { openId = c.id; scope.launch { runCatching { repo.markConversationRead(c.id, user.uid) } } },
                        modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = CardSurface), shape = RoundedCornerShape(14.dp)
                    ) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text((if (c.isGroup) "👥 " else "") + c.title, color = Gold, fontWeight = FontWeight.Bold)
                                Text(c.lastText.ifBlank { "—" }, color = Muted, fontSize = 12.sp, maxLines = 1)
                            }
                            if (c.unread > 0) Badge { Text("${c.unread}") }
                        }
                    }
                }
            }
        } else {
            if (conv != null && !conv.isGroup) {
                val p = partnerPresence
                Text(
                    if (p?.online == true) "● online" else "offline", fontSize = 11.sp,
                    color = if (p?.online == true) Teal else Muted
                )
            } else if (conv != null) Text("${conv.participants.size} Mitglieder", color = Muted, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = searching, onClick = { searching = !searching; if (!searching) searchText = "" }, label = { Text("🔍 Suchen") })
                if (conv?.isGroup == true) AssistChip(onClick = {
                    showGroupInfo = true
                    scope.launch {
                        runCatching {
                            val reqs = repo.loadFriendRequests(user.uid).filter { it.status == "accepted" }
                            friends = reqs.map { if (it.from == user.uid) it.to else it.from }.distinct().map { repo.loadPublicProfile(it) }
                        }
                    }
                }, label = { Text("ⓘ Gruppe") })
            }
            if (searching) OutlinedTextField(
                searchText, { searchText = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text("In dieser Unterhaltung suchen") }, colors = fieldColors()
            )
            if (conv != null && conv.pinnedId.isNotBlank()) {
                Card(colors = CardDefaults.cardColors(containerColor = Gold.copy(alpha = .12f)), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("📌 ${conv.pinnedText.ifBlank { "Nachricht" }}", color = MainText, fontSize = 12.sp, maxLines = 1, modifier = Modifier.weight(1f))
                        TextButton(onClick = { scope.launch { runCatching { repo.pinMessage(conv.id, null) } } }) { Text("✕") }
                    }
                }
            }
            MessageList(user, repo, id, conv, conversations, searchText.trim())
        }
    }

    if (showGroupDialog) {
        var name by remember { mutableStateOf("") }
        val picked = remember { mutableStateListOf<String>() }
        AlertDialog(
            onDismissRequest = { showGroupDialog = false },
            title = { Text("Neue Gruppe") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Gruppenname") })
                    Spacer(Modifier.height(8.dp))
                    if (friends.isEmpty()) Text("কোনো বন্ধু নেই।", color = Muted, fontSize = 12.sp)
                    LazyColumn(Modifier.heightIn(max = 260.dp)) {
                        items(friends, key = { it.uid }) { f ->
                            Row(Modifier.fillMaxWidth().clickable { if (f.uid in picked) picked.remove(f.uid) else picked.add(f.uid) }, verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = f.uid in picked, onCheckedChange = { if (it) picked.add(f.uid) else picked.remove(f.uid) })
                                Text(f.name)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = name.isNotBlank() && picked.isNotEmpty(), onClick = {
                    val members = friends.filter { it.uid in picked }
                    showGroupDialog = false
                    scope.launch {
                        runCatching { repo.createGroup(user, name.trim(), members) }
                            .onSuccess { openId = it }
                            .onFailure { error = "Group তৈরি হয়নি: ${it.message}" }
                    }
                }) { Text("Erstellen") }
            },
            dismissButton = { TextButton(onClick = { showGroupDialog = false }) { Text("Abbrechen") } }
        )
    }

    val gc = conversations.firstOrNull { it.id == openId }
    if (showGroupInfo && gc != null && gc.isGroup) {
        var newName by remember(gc.id) { mutableStateOf(gc.title) }
        val isAdmin = gc.admin == user.uid
        val addable = if (isAdmin) friends.filter { it.uid !in gc.participants } else emptyList()
        AlertDialog(
            onDismissRequest = { showGroupInfo = false },
            title = { Text("Gruppe") },
            text = {
                Column(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (isAdmin) {
                        OutlinedTextField(newName, { newName = it }, singleLine = true, label = { Text("Gruppenname") })
                        TextButton(enabled = newName.isNotBlank() && newName.trim() != gc.title, onClick = {
                            scope.launch { runCatching { repo.renameGroup(gc.id, newName.trim()) }.onFailure { error = "Rename হয়নি: ${it.message}" } }
                        }) { Text("Umbenennen") }
                    } else Text(gc.title, color = MainText, fontWeight = FontWeight.SemiBold)
                    Text("Mitglieder", fontWeight = FontWeight.Bold)
                    LazyColumn(Modifier.heightIn(max = 160.dp)) {
                        items(gc.participants, key = { it }) { uid ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text((gc.names[uid] ?: "?") + if (uid == gc.admin) " (Admin)" else if (uid == user.uid) " (du)" else "", modifier = Modifier.weight(1f))
                                if (isAdmin && uid != user.uid) TextButton(onClick = {
                                    scope.launch { runCatching { repo.removeFromGroup(gc.id, uid) }.onFailure { error = "Remove হয়নি: ${it.message}" } }
                                }) { Text("Entfernen", color = Rose) }
                            }
                        }
                    }
                    if (addable.isNotEmpty()) {
                        Text("Hinzufügen", fontWeight = FontWeight.Bold)
                        LazyColumn(Modifier.heightIn(max = 120.dp)) {
                            items(addable, key = { it.uid }) { f ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(f.name, modifier = Modifier.weight(1f))
                                    TextButton(onClick = {
                                        scope.launch { runCatching { repo.addGroupMembers(gc.id, listOf(f)) }.onFailure { error = "Add হয়নি: ${it.message}" } }
                                    }) { Text("＋") }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showGroupInfo = false }) { Text("Fertig") } },
            dismissButton = {
                TextButton(onClick = {
                    showGroupInfo = false; openId = null
                    scope.launch { runCatching { repo.removeFromGroup(gc.id, user.uid) } }
                }) { Text("Gruppe verlassen", color = Rose) }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ColumnScope.MessageList(
    user: SessionUser, repo: AuthRepository, convId: String, conv: AuthRepository.Conversation?,
    allConversations: List<AuthRepository.Conversation>, search: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val participants = conv?.participants.orEmpty()
    val names = conv?.names.orEmpty()
    var messages by remember(convId) { mutableStateOf<List<AuthRepository.ChatMessage>>(emptyList()) }
    var text by remember(convId) { mutableStateOf("") }
    var error by remember(convId) { mutableStateOf<String?>(null) }
    var busy by remember(convId) { mutableStateOf(false) }
    var recording by remember(convId) { mutableStateOf(false) }
    var replyTo by remember(convId) { mutableStateOf<AuthRepository.ChatMessage?>(null) }
    var menuFor by remember(convId) { mutableStateOf<String?>(null) }
    var typers by remember(convId) { mutableStateOf<Set<String>>(emptySet()) }
    var playTick by remember { mutableIntStateOf(0) }
    var forwarding by remember(convId) { mutableStateOf<AuthRepository.ChatMessage?>(null) }
    var editing by remember(convId) { mutableStateOf<AuthRepository.ChatMessage?>(null) }
    var editText by remember(convId) { mutableStateOf("") }
    val listState = rememberLazyListState()
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val recorder = remember { VoiceRecorder(context) }

    DisposableEffect(convId) {
        val a = repo.listenMessages(convId, { messages = it }, { error = "Message লোড হয়নি: $it" })
        val b = repo.listenTyping(convId, user.uid) { typers = it }
        onDispose { a.remove(); b.remove(); VoicePlayer.stop(); runCatching { recorder.stop() } }
    }
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
            runCatching { repo.markConversationRead(convId, user.uid) }
            messages.takeLast(20).filter { it.senderId != user.uid && user.uid !in it.seenBy }
                .forEach { m -> runCatching { repo.markSeen(convId, m.id, user.uid) } }
        }
    }
    // typing indicator: "typing" while the field changes, cleared after 2.5 s of silence
    LaunchedEffect(text) {
        if (text.isBlank()) { runCatching { repo.setTyping(convId, user.uid, false) }; return@LaunchedEffect }
        runCatching { repo.setTyping(convId, user.uid, true) }
        delay(2500)
        runCatching { repo.setTyping(convId, user.uid, false) }
    }

    fun send(body: String, type: String = "text", url: String = "", fileName: String = "") {
        val reply = replyTo
        replyTo = null
        scope.launch {
            runCatching {
                repo.sendChatMessage(
                    convId, user.uid, participants.filter { it != user.uid }, body, type, url, fileName,
                    reply?.let { names[it.senderId] ?: "?" } ?: "", reply?.let { if (it.deleted) "" else it.text.ifBlank { it.fileName } } ?: ""
                )
            }.onFailure { error = "পাঠানো যায়নি: ${it.message}" }
        }
    }
    fun upload(uri: Uri, caption: String) {
        scope.launch {
            busy = true
            runCatching { repo.uploadAttachment(context, uri) }
                .onSuccess { (url, type, name) -> send(caption, type, url, name) }
                .onFailure { error = "Upload ব্যর্থ: ${it.message}" }
            busy = false
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> if (uri != null) { upload(uri, text.trim()); text = "" } }
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) recording = recorder.start() else error = "মাইক্রোফোন permission দরকার।"
    }

    error?.let { Text(it, color = Rose, fontSize = 12.sp) }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(
            if (search.isBlank()) messages else messages.filter { !it.deleted && (it.text.contains(search, true) || it.fileName.contains(search, true)) },
            key = { it.id }
        ) { m ->
            val mine = m.senderId == user.uid
            Row(Modifier.fillMaxWidth(), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start) {
                Box {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = if (mine) Gold.copy(alpha = .22f) else CardSurface),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.widthIn(max = 290.dp).combinedClickable(onClick = { }, onLongClick = { if (!m.deleted) menuFor = m.id })
                    ) {
                        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            if (!mine && conv?.isGroup == true) Text(names[m.senderId] ?: "?", color = Teal, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            if (m.replyName.isNotBlank() || m.replyText.isNotBlank()) {
                                Card(colors = CardDefaults.cardColors(containerColor = Bg.copy(alpha = .35f)), shape = RoundedCornerShape(8.dp)) {
                                    Column(Modifier.padding(6.dp)) {
                                        Text(m.replyName, color = Teal, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        Text(m.replyText.take(60), color = Muted, fontSize = 11.sp, maxLines = 2)
                                    }
                                }
                            }
                            if (m.deleted) Text("🚫 মুছে ফেলা হয়েছে", color = Muted, fontSize = 13.sp)
                            else {
                                when (m.type) {
                                    "image" -> AsyncImage(
                                        model = m.mediaUrl, contentDescription = "Foto",
                                        modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp).clickable { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(m.mediaUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                                    )
                                    "audio" -> {
                                        val playing = VoicePlayer.playingUrl == m.mediaUrl
                                        key(playTick) {
                                            OutlinedButton(onClick = { VoicePlayer.toggle(m.mediaUrl) { playTick++ } }) { Text(if (playing) "⏸ Sprachnachricht" else "▶ Sprachnachricht") }
                                        }
                                    }
                                    "video", "file" -> OutlinedButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(m.mediaUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) {
                                        Text((if (m.type == "video") "🎬 " else "📎 ") + m.fileName.ifBlank { "Öffnen" }, maxLines = 1)
                                    }
                                }
                                if (m.text.isNotBlank()) Text(if (m.edited) m.text + "  (bearbeitet)" else m.text, color = MainText, fontSize = 14.sp)
                            }
                            if (m.reactions.isNotEmpty()) Text(m.reactions.values.groupingBy { it }.eachCount().entries.joinToString("  ") { "${it.key}${if (it.value > 1) it.value else ""}" }, fontSize = 13.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (m.millis != Long.MAX_VALUE) Text(timeFmt.format(Date(m.millis)), color = Muted, fontSize = 9.sp)
                                if (mine && !m.deleted) Text(if (m.seenBy.size > 1) "✓✓" else "✓", color = if (m.seenBy.size > 1) Teal else Muted, fontSize = 9.sp)
                            }
                        }
                    }
                    DropdownMenu(expanded = menuFor == m.id, onDismissRequest = { menuFor = null }) {
                        Row(Modifier.padding(horizontal = 8.dp)) {
                            REACTIONS.forEach { e ->
                                Text(e, fontSize = 22.sp, modifier = Modifier.clickable {
                                    menuFor = null
                                    val remove = m.reactions[user.uid] == e
                                    scope.launch { runCatching { repo.reactToMessage(convId, m.id, user.uid, if (remove) null else e) } }
                                }.padding(6.dp))
                            }
                        }
                        DropdownMenuItem(text = { Text("↩ Antworten") }, onClick = { replyTo = m; menuFor = null })
                        DropdownMenuItem(text = { Text("➡ Weiterleiten") }, onClick = { forwarding = m; menuFor = null })
                        DropdownMenuItem(
                            text = { Text(if (conv?.pinnedId == m.id) "📌 Lösen" else "📌 Anheften") },
                            onClick = {
                                menuFor = null
                                val unpin = conv?.pinnedId == m.id
                                scope.launch { runCatching { repo.pinMessage(convId, if (unpin) null else m.id, m.text.ifBlank { m.fileName.ifBlank { m.type } }) }.onFailure { error = "Pin হয়নি: ${it.message}" } }
                            }
                        )
                        if (mine && m.type == "text") DropdownMenuItem(text = { Text("✏ Bearbeiten") }, onClick = {
                            menuFor = null; editText = m.text; editing = m
                        })
                        if (mine) DropdownMenuItem(text = { Text("🗑 Löschen", color = Rose) }, onClick = {
                            menuFor = null
                            scope.launch { runCatching { repo.deleteOwnMessage(convId, m.id) }.onFailure { error = "মুছতে পারেনি: ${it.message}" } }
                        })
                    }
                }
            }
        }
    }
    if (typers.isNotEmpty()) Text("${typers.joinToString { names[it] ?: "…" }} schreibt…", color = Muted, fontSize = 11.sp)
    replyTo?.let { r ->
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("↩ ${names[r.senderId] ?: "?"}: ${r.text.ifBlank { r.fileName }.take(40)}", color = Teal, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1)
            TextButton(onClick = { replyTo = null }) { Text("✕") }
        }
    }
    Spacer(Modifier.height(6.dp))
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(enabled = !busy && !recording, onClick = { picker.launch("*/*") }) { Text("📎", fontSize = 20.sp) }
        OutlinedTextField(
            value = text, onValueChange = { text = it }, modifier = Modifier.weight(1f), maxLines = 4, enabled = !recording,
            placeholder = { Text(if (recording) "🔴 Aufnahme läuft…" else "Nachricht…") }, colors = fieldColors()
        )
        if (text.isBlank()) {
            TextButton(enabled = !busy, onClick = {
                if (!recording) {
                    if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                        recording = recorder.start()
                    else micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
                } else {
                    recording = false
                    val f = recorder.stop()
                    if (f != null && f.length() > 1500) upload(Uri.fromFile(f), "") else error = "Aufnahme zu kurz."
                }
            }) { Text(if (recording) "⏹" else "🎤", fontSize = 20.sp) }
        } else {
            Button(
                onClick = { val t = text.trim(); text = ""; send(t) },
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)
            ) { Text("Senden", fontWeight = FontWeight.Bold) }
        }
    }

    editing?.let { em ->
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Nachricht bearbeiten") },
            text = { OutlinedTextField(editText, { editText = it.take(2000) }, modifier = Modifier.fillMaxWidth(), maxLines = 5, colors = fieldColors()) },
            confirmButton = {
                TextButton(enabled = editText.isNotBlank(), onClick = {
                    val t = editText
                    editing = null
                    scope.launch { runCatching { repo.editOwnMessage(convId, em.id, t) }.onFailure { error = "Edit হয়নি: ${it.message}" } }
                }) { Text("Speichern") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Abbrechen") } }
        )
    }
    forwarding?.let { fm ->
        AlertDialog(
            onDismissRequest = { forwarding = null },
            title = { Text("Weiterleiten an…") },
            text = {
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    items(allConversations.filter { it.id != convId }, key = { it.id }) { c ->
                        Text(
                            (if (c.isGroup) "👥 " else "") + c.title,
                            modifier = Modifier.fillMaxWidth().clickable {
                                forwarding = null
                                scope.launch {
                                    runCatching {
                                        repo.sendChatMessage(c.id, user.uid, c.participants.filter { it != user.uid }, fm.text, fm.type, fm.mediaUrl, fm.fileName)
                                    }.onFailure { error = "Forward হয়নি: ${it.message}" }
                                }
                            }.padding(vertical = 12.dp)
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { forwarding = null }) { Text("Abbrechen") } }
        )
    }
}
