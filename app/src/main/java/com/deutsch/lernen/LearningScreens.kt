package com.deutsch.lernen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// ───────────────────────── shared pieces ─────────────────────────

/** Loads the signed-in user's progress arrays once (guests get empty data and are never written). */
@Composable
private fun rememberUserData(user: SessionUser, guest: Boolean, repo: AuthRepository): State<Map<String, Any?>> {
    val state = remember { mutableStateOf<Map<String, Any?>>(emptyMap()) }
    LaunchedEffect(user.uid, guest) {
        if (!guest) runCatching { repo.loadProfileData(user.uid) }.onSuccess { state.value = it }
    }
    return state
}

private fun Map<String, Any?>.stringList(key: String): List<String> =
    (this[key] as? List<*>)?.filterIsInstance<String>() ?: emptyList()

/** MCQ / fill-in-the-blank runner. Calls onFinish(correctCount) after the last question. */
@Composable
fun PracticeRun(items: List<PracticeItem>, shuffle: Boolean, onFinish: (Int) -> Unit) {
    var index by remember(items) { mutableIntStateOf(0) }
    var picked by remember(items) { mutableStateOf<String?>(null) }
    var typed by remember(items) { mutableStateOf("") }
    var correct by remember(items) { mutableIntStateOf(0) }
    val item = items[index]
    val options = remember(items, index) { if (shuffle) item.options.shuffled() else item.options }
    val answered = picked != null

    LinearProgressIndicator(progress = { index.toFloat() / items.size }, modifier = Modifier.fillMaxWidth(), color = Gold, trackColor = Color.White.copy(alpha = .08f))
    Spacer(Modifier.height(10.dp))
    Text("প্রশ্ন ${index + 1} / ${items.size}", color = Muted, fontSize = 11.sp)
    Spacer(Modifier.height(6.dp))
    Text(item.prompt, color = MainText, fontSize = 19.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(12.dp))
    if (options.isNotEmpty()) {
        options.forEach { opt ->
            val bg = when {
                !answered -> CardSurface
                opt == item.answer -> Teal.copy(alpha = .25f)
                opt == picked -> Rose.copy(alpha = .25f)
                else -> CardSurface
            }
            Card(
                onClick = { if (!answered) { picked = opt; if (opt == item.answer) correct++ } },
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                colors = CardDefaults.cardColors(containerColor = bg), shape = RoundedCornerShape(14.dp)
            ) { Text(opt, color = MainText, fontSize = 16.sp, modifier = Modifier.padding(16.dp)) }
        }
    } else {
        OutlinedTextField(
            value = typed, onValueChange = { if (!answered) typed = it }, singleLine = true, enabled = !answered,
            modifier = Modifier.fillMaxWidth(), label = { Text("উত্তর লিখো") }, colors = fieldColors()
        )
        Spacer(Modifier.height(8.dp))
        if (!answered) {
            Button(
                onClick = {
                    val given = typed.trim()
                    picked = given.ifEmpty { "—" }
                    if (given.equals(item.answer, ignoreCase = true)) correct++
                },
                enabled = typed.isNotBlank(), modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)
            ) { Text("Check", fontWeight = FontWeight.Bold) }
        } else {
            val ok = picked.equals(item.answer, ignoreCase = true)
            Text(if (ok) "✓ সঠিক" else "✗ সঠিক উত্তর: ${item.answer}", color = if (ok) Teal else Rose, fontWeight = FontWeight.Bold)
        }
    }
    if (answered) {
        if (item.fb.isNotBlank()) { Spacer(Modifier.height(4.dp)); Text(item.fb, color = Muted, fontSize = 12.sp) }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                picked = null; typed = ""
                if (index < items.lastIndex) index++ else onFinish(correct)
            },
            modifier = Modifier.fillMaxWidth().height(48.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)
        ) { Text(if (index < items.lastIndex) "পরের প্রশ্ন →" else "ফলাফল দেখো", fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun ResultPanel(correct: Int, total: Int, xp: Int, guest: Boolean, saveError: String?, onAgain: () -> Unit, onDone: () -> Unit) {
    val pct = Math.round(correct * 100f / total)
    Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (pct == 100) "🏆" else if (pct >= 80) "🎉" else if (pct >= 60) "💪" else "📚", fontSize = 46.sp)
        Text("$correct / $total ($pct%)", color = Gold, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
        Text(
            when {
                guest -> "Sign in করলে XP ও progress save হবে।"
                xp > 0 -> "⚡ +$xp XP অর্জিত!"
                else -> "আগেই সম্পন্ন করা হয়েছে — নতুন XP নেই।"
            }, color = MainText, textAlign = TextAlign.Center
        )
        saveError?.let { Text(it, color = Rose, fontSize = 11.sp, textAlign = TextAlign.Center) }
        Button(onClick = onDone, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)) { Text("ফিরে যাও", fontWeight = FontWeight.Bold) }
        OutlinedButton(onClick = onAgain, modifier = Modifier.fillMaxWidth()) { Text("আবার চেষ্টা করো") }
    }
}

@Composable
private fun LevelChips(selected: String?, onSelect: (String?) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        item { FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text("Alle") }) }
        items(listOf("A1", "A2", "B1", "B2", "C1", "C2")) { l ->
            FilterChip(selected = selected == l, onClick = { onSelect(if (selected == l) null else l) }, label = { Text(l) })
        }
    }
}

@Composable
private fun ListCard(title: String, subtitle: String, meta: String, done: Boolean, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = CardSurface), shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = Gold, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                if (subtitle.isNotBlank()) Text(subtitle, color = MainText, fontSize = 12.sp)
                Text(meta, color = Muted, fontSize = 10.sp)
            }
            if (done) Text("✓", color = Teal, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

// ───────────────────────── Grammatik ─────────────────────────

@Composable
fun GrammarScreen(user: SessionUser, guest: Boolean, repo: AuthRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var topics by remember { mutableStateOf<List<GrammarTopic>>(emptyList()) }
    val userData by rememberUserData(user, guest, repo)
    var doneLocal by remember { mutableStateOf<Set<String>>(emptySet()) }
    var open by remember { mutableStateOf<GrammarTopic?>(null) }
    var practicing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Int?>(null) }
    var awarded by remember { mutableIntStateOf(0) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var runKey by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { topics = withContext(Dispatchers.Default) { GrammarData.load(context) } }
    val done = userData.stringList("completedTopics").toSet() + doneLocal

    fun back() {
        if (result != null) { result = null; practicing = false }
        else if (practicing) practicing = false
        else if (open != null) open = null
        else onBack()
    }
    BackHandler(enabled = open != null) { back() }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        val t = open
        Header(t?.title?.let { "Grammatik · $it" } ?: "Grammatik · ব্যাকরণ", ::back)
        when {
            t == null -> {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { ModuleHeroBanner(R.drawable.banner_grammar, "Grammar Academy. Build strong German grammar foundations.") }
                    item { Text("${topics.size} topics · theory, উদাহরণ ও practice", color = Muted, fontSize = 12.sp) }
                    items(topics, key = { it.slug }) { g ->
                        ListCard(g.title, "${g.sections.size} sections", "${g.practice.size} practice questions", g.topicId in done) { open = g; practicing = false; result = null }
                    }
                }
            }
            result != null -> ResultPanel(
                correct = result!!, total = t.practice.size.coerceAtMost(30), xp = awarded, guest = guest, saveError = saveError,
                onAgain = { result = null; runKey++ }, onDone = { result = null; practicing = false }
            )
            practicing -> key(runKey) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val run = remember(t, runKey) { t.practice.shuffled().take(30) }
                    PracticeRun(run, shuffle = true) { correct ->
                        val pct = Math.round(correct * 100f / run.size)
                        val xp = if (pct >= 80) 20 else if (pct >= 60) 15 else 10
                        awarded = 0; saveError = null
                        if (!guest && t.topicId !in done) {
                            awarded = xp
                            scope.launch {
                                runCatching { repo.completeTopic(user.uid, t.topicId, xp) }
                                    .onSuccess { doneLocal = doneLocal + t.topicId }
                                    .onFailure { saveError = "Save হয়নি: ${it.message}" }
                            }
                        }
                        result = correct
                    }
                }
            }
            else -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                t.sections.forEach { s ->
                    Text(s.heading, color = Gold, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    s.theory.forEach { th ->
                        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = CardSurface), shape = RoundedCornerShape(14.dp)) {
                            Text(th, color = MainText, fontSize = 13.sp, lineHeight = 21.sp, modifier = Modifier.padding(14.dp))
                        }
                    }
                    s.examples.forEach { ex ->
                        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Surface), shape = RoundedCornerShape(12.dp)) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(ex.de, color = Teal, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                if (ex.bn.isNotBlank()) Text(ex.bn, color = MainText, fontSize = 12.sp)
                                if (ex.note.isNotBlank()) Text(ex.note, color = Muted, fontSize = 11.sp)
                            }
                        }
                    }
                }
                Button(onClick = { practicing = true; runKey++ }, modifier = Modifier.fillMaxWidth().height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)) {
                    Text("Practice করো (${t.practice.size.coerceAtMost(30)} প্রশ্ন)", fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

// ───────────────────────── Hören ─────────────────────────

@Composable
fun ListeningScreen(user: SessionUser, guest: Boolean, repo: AuthRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val speak = rememberTts(Locale.GERMANY, 0.85f)
    var clips by remember { mutableStateOf<List<ListeningClip>>(emptyList()) }
    val userData by rememberUserData(user, guest, repo)
    var doneLocal by remember { mutableStateOf<Set<String>>(emptySet()) }
    var level by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<ListeningClip?>(null) }
    var quiz by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Int?>(null) }
    var awarded by remember { mutableIntStateOf(0) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var showBn by remember { mutableStateOf(true) }
    var runKey by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { clips = withContext(Dispatchers.Default) { ListeningData.load(context) } }
    val done = userData.stringList("completedTopics").toSet() + doneLocal

    fun back() { if (result != null) { result = null; quiz = false } else if (quiz) quiz = false else if (open != null) open = null else onBack() }
    BackHandler(enabled = open != null) { back() }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        val c = open
        Header(c?.title ?: "Hören · শোনা", ::back)
        when {
            c == null -> {
                val shown = clips.filter { level == null || it.level == level }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { ModuleHeroBanner(R.drawable.banner_listening, "Listening Corner. Train your ears to understand German.") }
                    item { LevelChips(level) { level = it } }
                    item { Text("${shown.size} clips", color = Muted, fontSize = 11.sp) }
                    items(shown, key = { it.id }) { clip ->
                        ListCard("${clip.icon} ${clip.title}", clip.subtitle, "${clip.level} · ${clip.category} · ${clip.questions.size} Fragen", "hoeren-${clip.id}" in done) { open = clip; quiz = false; result = null }
                    }
                }
            }
            result != null -> ResultPanel(result!!, c.questions.size, awarded, guest, saveError, onAgain = { result = null; runKey++ }, onDone = { result = null; quiz = false })
            quiz -> key(runKey) { Column(Modifier.verticalScroll(rememberScrollState())) {
                PracticeRun(c.questions, shuffle = false) { correct ->
                    awarded = 0; saveError = null
                    if (!guest && "hoeren-${c.id}" !in done) {
                        awarded = 15
                        scope.launch {
                            runCatching { repo.completeTopic(user.uid, "hoeren-${c.id}", 15) }
                                .onSuccess { doneLocal = doneLocal + "hoeren-${c.id}" }
                                .onFailure { saveError = "Save হয়নি: ${it.message}" }
                        }
                    }
                    result = correct
                }
            } }
            else -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${c.level} · ${c.category} — প্রতিটি লাইনে tap করে শুনুন", color = Muted, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = showBn, onClick = { showBn = !showBn }, label = { Text("বাংলা অনুবাদ") })
                }
                c.transcript.forEach { (de, bn) ->
                    Card(Modifier.fillMaxWidth().clickable { speak(de) }, colors = CardDefaults.cardColors(containerColor = CardSurface), shape = RoundedCornerShape(12.dp)) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(de, color = Gold, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                if (showBn && bn.isNotBlank()) Text(bn, color = Muted, fontSize = 12.sp)
                            }
                            Icon(Icons.Default.VolumeUp, "শুনুন", tint = Teal)
                        }
                    }
                }
                Button(onClick = { quiz = true; runKey++ }, modifier = Modifier.fillMaxWidth().height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)) {
                    Text("প্রশ্নের উত্তর দাও (${c.questions.size})", fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

// ───────────────────────── Lesen ─────────────────────────

@Composable
fun ReadingScreen(user: SessionUser, guest: Boolean, repo: AuthRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val speak = rememberTts(Locale.GERMANY, 0.85f)
    var passages by remember { mutableStateOf<List<ReadingPassage>>(emptyList()) }
    val userData by rememberUserData(user, guest, repo)
    var doneLocal by remember { mutableStateOf<Set<String>>(emptySet()) }
    var level by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<ReadingPassage?>(null) }
    var quiz by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Int?>(null) }
    var awarded by remember { mutableIntStateOf(0) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var showBn by remember { mutableStateOf(false) }
    var runKey by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { passages = withContext(Dispatchers.Default) { ReadingData.load(context) } }
    val done = userData.stringList("completedReadings").toSet() + doneLocal

    fun back() { if (result != null) { result = null; quiz = false } else if (quiz) quiz = false else if (open != null) open = null else onBack() }
    BackHandler(enabled = open != null) { back() }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        val p = open
        Header(p?.title ?: "Lesen · পড়া", ::back)
        when {
            p == null -> {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { ModuleHeroBanner(R.drawable.banner_reading, "Reading Journey. Read German stories at your level.") }
                    item { LevelChips(level) { level = it } }
                    items(passages.filter { level == null || it.level == level }, key = { it.slug }) { ps ->
                        ListCard("${ps.icon} ${ps.title}", ps.desc.ifBlank { ps.titleBn }, "${ps.level} · ${ps.category} · ⚡ ${ps.xp} XP", ps.slug in done) { open = ps; quiz = false; result = null; showBn = false }
                    }
                }
            }
            result != null -> ResultPanel(result!!, p.questions.size, awarded, guest, saveError, onAgain = { result = null; runKey++ }, onDone = { result = null; quiz = false })
            quiz -> key(runKey) { Column(Modifier.verticalScroll(rememberScrollState())) {
                PracticeRun(p.questions, shuffle = false) { correct ->
                    awarded = 0; saveError = null
                    if (!guest && p.slug !in done) {
                        // same as lesen.html: XP proportional to the score, only the first time
                        val xp = Math.round(correct.toFloat() / p.questions.size * p.xp)
                        awarded = xp
                        scope.launch {
                            runCatching { repo.completeReading(user.uid, p.slug, xp, correct) }
                                .onSuccess { doneLocal = doneLocal + p.slug }
                                .onFailure { saveError = "Save হয়নি: ${it.message}" }
                        }
                    }
                    result = correct
                }
            } }
            else -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${p.level} · ${p.category} · ${p.titleBn}", color = Muted, fontSize = 12.sp)
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = CardSurface), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(p.de, color = MainText, fontSize = 16.sp, lineHeight = 26.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { speak(p.de) }) { Icon(Icons.Default.VolumeUp, null); Text("  শুনুন") }
                            FilterChip(selected = showBn, onClick = { showBn = !showBn }, label = { Text("বাংলা অনুবাদ") })
                        }
                        if (showBn) Text(p.bn, color = Muted, fontSize = 13.sp, lineHeight = 21.sp)
                    }
                }
                if (p.vocab.isNotEmpty()) {
                    Text("Wortschatz · শব্দার্থ", color = Gold, fontWeight = FontWeight.Bold)
                    p.vocab.forEach { (w, bn) -> Text("• $w — $bn", color = MainText, fontSize = 13.sp) }
                }
                Button(onClick = { quiz = true; runKey++ }, modifier = Modifier.fillMaxWidth().height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)) {
                    Text("প্রশ্নের উত্তর দাও (${p.questions.size})", fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

// ───────────────────────── Sprechen ─────────────────────────

private fun todayUtc(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())

@Composable
fun SpeakingScreen(user: SessionUser, guest: Boolean, repo: AuthRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val speak = rememberTts(Locale.GERMANY, 0.8f)
    val tasks = remember { SpeakingData.tasks(context) }
    val prompts = remember { SpeakingData.prompts(context) }
    val sets = remember { SpeakingData.shadowing(context) }
    val userData by rememberUserData(user, guest, repo)
    var tab by remember { mutableStateOf("tasks") }
    var level by remember { mutableStateOf<String?>(null) }
    var openSet by remember { mutableStateOf<ShadowSet?>(null) }
    var promptIdx by remember { mutableIntStateOf(java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_WEEK) % prompts.size.coerceAtLeast(1)) }
    var tasksDoneLocal by remember { mutableStateOf<List<String>?>(null) }
    var shadowDoneLocal by remember { mutableStateOf<Set<String>>(emptySet()) }
    var status by remember { mutableStateOf<String?>(null) }
    val today = todayUtc()
    val tasksDone = tasksDoneLocal ?: if (userData["speakingTasksDate"] == today) userData.stringList("speakingTasksDone") else emptyList()
    val shadowDone = userData.stringList("shadowingDone").toSet() + shadowDoneLocal

    BackHandler(enabled = openSet != null) { openSet = null }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Header(openSet?.title ?: "Sprechen · বলা") { if (openSet != null) openSet = null else onBack() }
        status?.let { Text(it, color = Rose, fontSize = 12.sp) }
        val set = openSet
        if (set != null) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${set.level} · ${set.bn} — শুনুন, তারপর জোরে repeat করুন", color = Muted, fontSize = 12.sp)
                set.sentences.forEach { (de, bn) ->
                    Card(Modifier.fillMaxWidth().clickable { speak(de) }, colors = CardDefaults.cardColors(containerColor = CardSurface), shape = RoundedCornerShape(12.dp)) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(de, color = Gold, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                Text(bn, color = Muted, fontSize = 12.sp)
                            }
                            Icon(Icons.Default.VolumeUp, "শুনুন", tint = Teal)
                        }
                    }
                }
                val already = set.id in shadowDone
                Button(
                    onClick = {
                        if (guest || already) { openSet = null; return@Button }
                        scope.launch {
                            runCatching { repo.completeShadowing(user.uid, set.id, set.xp) }
                                .onSuccess { shadowDoneLocal = shadowDoneLocal + set.id; openSet = null }
                                .onFailure { status = "Save হয়নি: ${it.message}" }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)
                ) { Text(if (guest || already) "ফিরে যাও" else "Set সম্পন্ন +${set.xp} XP", fontWeight = FontWeight.Bold) }
                Spacer(Modifier.height(16.dp))
            }
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = tab == "tasks", onClick = { tab = "tasks" }, label = { Text("Aufgaben") })
            FilterChip(selected = tab == "shadow", onClick = { tab = "shadow" }, label = { Text("Shadowing") })
            FilterChip(selected = tab == "prompt", onClick = { tab = "prompt" }, label = { Text("Prompt") })
        }
        Spacer(Modifier.height(10.dp))
        when (tab) {
            "tasks" -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { ModuleHeroBanner(R.drawable.banner_speaking, "Speaking Practice. Speak German with confidence.") }
                item { Text("${tasks.count { it.id in tasksDone }} / ${tasks.size} heute erledigt", color = Muted, fontSize = 12.sp) }
                items(tasks, key = { it.id }) { t ->
                    val isDone = t.id in tasksDone
                    ListCard(t.name, t.sub, "⚡ +${t.xp} XP" + if (guest) " (sign in to earn)" else "", isDone) {
                        if (guest || isDone) return@ListCard
                        val updated = tasksDone + t.id
                        tasksDoneLocal = updated
                        scope.launch {
                            runCatching { repo.saveSpeakingTasks(user.uid, updated, today, t.xp) }
                                .onFailure { status = "Save হয়নি: ${it.message}"; tasksDoneLocal = tasksDone }
                        }
                    }
                }
            }
            "shadow" -> {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { ModuleHeroBanner(R.drawable.banner_speaking, "Speaking Practice. Speak German with confidence.") }
                    item { LevelChips(level) { level = it } }
                    items(sets.filter { level == null || it.level == level }, key = { it.id }) { s ->
                        ListCard("${s.icon} ${s.title}", s.bn, "${s.level} · ${s.sentences.size} Sätze · ⚡ ${s.xp} XP", s.id in shadowDone) { openSet = s }
                    }
                }
            }
            else -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ModuleHeroBanner(R.drawable.banner_speaking, "Speaking Practice. Speak German with confidence.")
                val p = prompts.getOrNull(promptIdx % prompts.size.coerceAtLeast(1))
                if (p != null) Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Surface), shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(p.level, color = Muted, fontSize = 11.sp)
                        Text(p.de, color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text(p.bn, color = MainText, fontSize = 14.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { speak(p.de) }) { Icon(Icons.Default.VolumeUp, null); Text("  শুনুন") }
                            Button(onClick = { promptIdx = (promptIdx + 1) % prompts.size }, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)) { Text("Nächste →") }
                        }
                    }
                }
            }
        }
    }
}

// ───────────────────────── Lernreise ─────────────────────────

@Composable
fun JourneyScreen(user: SessionUser, guest: Boolean, repo: AuthRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val levels = remember { JourneyData.load(context) }
    val userData by rememberUserData(user, guest, repo)
    val xp = (userData["xp"] as? Number)?.toLong() ?: 0L
    val doneTopics = userData.stringList("completedTopics").toSet() + userData.stringList("shadowingDone").map { "shadow-$it" }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Header("Lernreise · যাত্রা", onBack)
        if (guest) { Text("তোমার যাত্রা দেখতে sign in করো।", color = Muted); return@Column }
        Text("⚡ $xp XP · প্রতিটি level নির্দিষ্ট XP-তে খোলে", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(levels, key = { it.id }) { lv ->
                val unlocked = xp >= lv.xpRequired
                val doneHere = lv.topics.count { it.id in doneTopics }
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = if (unlocked) Surface else CardSurface.copy(alpha = .55f)), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("${lv.emoji} ${lv.id}", color = if (unlocked) Gold else Muted, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                            Text(lv.name, color = MainText, fontSize = 14.sp)
                            Spacer(Modifier.weight(1f))
                            Text(if (unlocked) "$doneHere/${lv.topics.size}" else "🔒 ${lv.xpRequired} XP", color = if (unlocked) Teal else Muted, fontSize = 12.sp)
                        }
                        Text(lv.desc, color = Muted, fontSize = 12.sp)
                        if (unlocked) {
                            if (doneHere == lv.topics.size && lv.topics.isNotEmpty()) {
                                OutlinedButton(onClick = { Certificate.share(context, user.displayName, lv.id, lv.name, lv.topics.size) }) { Text("🎓 Zertifikat") }
                            }
                            LinearProgressIndicator(progress = { doneHere.toFloat() / lv.topics.size }, modifier = Modifier.fillMaxWidth(), color = Teal, trackColor = Color.White.copy(alpha = .08f))
                            lv.topics.forEach { t ->
                                val d = t.id in doneTopics
                                Text("${if (d) "✓" else "○"} ${t.icon} ${t.name} — ${t.desc}", color = if (d) Teal else MainText, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ───────────────────────── Schreiben ─────────────────────────

private val WRITING_XP = mapOf("A1" to 30, "A2" to 35, "B1" to 40, "B2" to 45, "C1" to 50, "C2" to 60)

@Composable
fun WritingScreen(user: SessionUser, guest: Boolean, repo: AuthRepository, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var level by remember { mutableStateOf("A1") }
    var text by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var feedback by remember { mutableStateOf<AuthRepository.WritingFeedback?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var history by remember { mutableStateOf<List<AuthRepository.WritingEntry>>(emptyList()) }
    var historyTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(historyTick, guest) {
        if (!guest) runCatching { repo.loadWritings(user.uid) }.onSuccess { history = it }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Header("Schreiben · লেখা", onBack)
        ModuleHeroBanner(R.drawable.banner_writing, "Writing Lab. Improve your German writing skills.")
        if (guest) { Text("Writing Lab ব্যবহার করতে sign in করো।", color = Muted); return@Column }
        Text("German-এ লিখো — AI শিক্ষক ভুল সংশোধন ও বাংলায় feedback দেবে।", color = Muted, fontSize = 12.sp)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(WRITING_XP.keys.toList()) { l -> FilterChip(selected = level == l, onClick = { level = l }, label = { Text(l) }) }
        }
        OutlinedTextField(
            value = text, onValueChange = { if (it.length <= 3000) text = it }, modifier = Modifier.fillMaxWidth(),
            minLines = 6, label = { Text("Dein Text (${text.length}/3000)") }, colors = fieldColors()
        )
        error?.let { Text(it, color = Rose, fontSize = 12.sp) }
        Button(
            onClick = {
                val t = text.trim()
                if (t.length < 5) { error = "আরেকটু বড় করে লিখুন (কমপক্ষে ৫ অক্ষর)।"; return@Button }
                scope.launch {
                    busy = true; error = null; note = null; feedback = null
                    try {
                        val fb = repo.requestWritingFeedback(t, level)
                        feedback = fb
                        val xp = WRITING_XP[level] ?: 30
                        runCatching { repo.saveWriting(user.uid, level, t, fb, xp) }
                            .onSuccess { note = "⚡ +$xp XP অর্জিত!"; historyTick++ }
                            .onFailure { note = "Feedback পাওয়া গেছে, কিন্তু save হয়নি: ${it.message}" }
                    } catch (e: Exception) { error = "❌ ${e.message ?: "একটি সমস্যা হয়েছে, আবার চেষ্টা করুন।"}" }
                    finally { busy = false }
                }
            },
            enabled = !busy && text.isNotBlank(), modifier = Modifier.fillMaxWidth().height(50.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)
        ) { if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = Bg, strokeWidth = 2.dp) else Text("Feedback নাও", fontWeight = FontWeight.Bold) }
        feedback?.let { fb ->
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Surface), shape = RoundedCornerShape(18.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Score: ${fb.score}/100", color = Gold, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                    note?.let { Text(it, color = Teal, fontSize = 12.sp) }
                    if (fb.overall.isNotBlank()) Text(fb.overall, color = MainText, fontSize = 13.sp)
                    Text("Korrigierter Text", color = Gold, fontWeight = FontWeight.Bold)
                    Text(fb.corrected, color = Teal, fontSize = 14.sp)
                    fb.errors.forEach { (orig, corr, why) ->
                        Text("✗ $orig  →  ✓ $corr", color = MainText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        if (why.isNotBlank()) Text(why, color = Muted, fontSize = 12.sp)
                    }
                }
            }
        }
        if (history.isNotEmpty()) {
            Text("Frühere Texte · আগের লেখা (tap করে আবার খুলুন)", color = Gold, fontWeight = FontWeight.Bold)
            val fmt = remember { SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()) }
            history.forEach { h ->
                Card(Modifier.fillMaxWidth().clickable { text = h.text; if (h.level.isNotBlank()) level = h.level }, colors = CardDefaults.cardColors(containerColor = CardSurface), shape = RoundedCornerShape(12.dp)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("${h.level} · ${h.score}/100 · ${if (h.millis > 0) fmt.format(Date(h.millis)) else ""}", color = Teal, fontSize = 11.sp)
                        Text(h.text, color = MainText, fontSize = 13.sp, maxLines = 2)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
