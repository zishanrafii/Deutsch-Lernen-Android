package com.deutsch.lernen

import android.speech.tts.TextToSpeech
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.util.Locale

/** German TTS whose speed can change per call (tongue twisters: slow / normal / fast). */
@Composable
private fun rememberSpeedTts(): (String, Float, Boolean) -> Unit {
    val context = LocalContext.current
    val holder = remember { arrayOfNulls<TextToSpeech>(1) }
    var ready by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        holder[0] = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val r = holder[0]?.setLanguage(Locale.GERMANY)
                ready = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
            }
        }
        onDispose { holder[0]?.stop(); holder[0]?.shutdown(); holder[0] = null }
    }
    return { text, rate, queue ->
        if (ready) {
            holder[0]?.setSpeechRate(rate)
            holder[0]?.speak(text, if (queue) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH, null, "u")
        }
    }
}

@Composable
private fun SimpleListCard(title: String, subtitle: String, meta: String, done: Boolean, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = CardSurface), shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, color = Gold, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                if (subtitle.isNotBlank()) Text(subtitle, color = MainText, fontSize = 12.sp)
                Text(meta, color = Muted, fontSize = 10.sp)
            }
            if (done) Text("✓", color = Teal, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

private fun Map<String, Any?>.completed(): Set<String> = (this["completedTopics"] as? List<*>)?.filterIsInstance<String>()?.toSet() ?: emptySet()

// ───────────────────────── Sprechthemen (45 topics) ─────────────────────────

@Composable
fun SpeakingTopicsScreen(user: SessionUser, guest: Boolean, repo: AuthRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val speak = rememberSpeedTts()
    val topics = remember { SpeakingTopicsData.topics(context) }
    var done by remember { mutableStateOf<Set<String>>(emptySet()) }
    var open by remember { mutableStateOf<SpeakTopic?>(null) }
    var query by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    val checked = remember(open) { mutableStateListOf<Int>() }
    LaunchedEffect(user.uid, guest) {
        if (!guest) runCatching { repo.loadProfileData(user.uid) }.onSuccess { done = it.completed() }
    }
    BackHandler(enabled = open != null) { open = null }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        val t = open
        Header(t?.title ?: "Sprechthemen · বলার বিষয়") { if (t != null) open = null else onBack() }
        status?.let { Text(it, color = Rose, fontSize = 12.sp) }
        if (t == null) {
            OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text("Thema suchen") }, colors = fieldColors())
            Spacer(Modifier.height(8.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(topics.filter { query.isBlank() || it.title.contains(query, true) }, key = { it.id }) { tp ->
                    SimpleListCard(tp.title, AppLang.pick(tp.subBn, tp.subEn), "${tp.vocab.size} Vokabeln · ${tp.dialogue.size} Dialog-Zeilen · ⚡ ${tp.xp} XP", tp.topicId in done) { open = tp }
                }
            }
        } else {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(AppLang.pick(t.subBn, t.subEn), color = Muted, fontSize = 12.sp)
                Text("📖 Vokabeln", color = Gold, fontWeight = FontWeight.Bold)
                t.vocab.forEach { v ->
                    Card(Modifier.fillMaxWidth().clickable { speak(v.de, 0.85f, false) }, colors = CardDefaults.cardColors(containerColor = CardSurface), shape = RoundedCornerShape(12.dp)) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(v.de, color = Gold, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text(AppLang.pick(v.bn, v.en), color = Teal, fontSize = 13.sp)
                                if (v.example.isNotBlank()) Text(v.example, color = Muted, fontSize = 12.sp)
                            }
                            Icon(Icons.Default.VolumeUp, "শুনুন", tint = Teal)
                        }
                    }
                }
                Text("💬 Musterdialog", color = Gold, fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = { t.dialogue.forEach { speak(it.de, 0.85f, true) } }) { Icon(Icons.Default.VolumeUp, null); Text("  Ganzen Dialog abspielen") }
                t.dialogue.forEach { l ->
                    val a = l.speaker == "a"
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (a) Arrangement.Start else Arrangement.End) {
                        Card(
                            Modifier.widthIn(max = 300.dp).clickable { speak(l.de, 0.85f, false) },
                            colors = CardDefaults.cardColors(containerColor = if (a) CardSurface else Gold.copy(alpha = .18f)), shape = RoundedCornerShape(14.dp)
                        ) {
                            Column(Modifier.padding(10.dp)) {
                                Text(l.de, color = MainText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text(AppLang.pick(l.bn, l.en), color = Muted, fontSize = 12.sp)
                            }
                        }
                    }
                }
                Text("✅ Speaking Tasks", color = Gold, fontWeight = FontWeight.Bold)
                t.tasks.forEachIndexed { i, (bn, en) ->
                    Row(Modifier.fillMaxWidth().clickable { if (i in checked) checked.remove(i) else checked.add(i) }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = i in checked, onCheckedChange = { if (it) checked.add(i) else checked.remove(i) })
                        Text(AppLang.pick(bn, en), color = MainText, fontSize = 13.sp)
                    }
                }
                val already = t.topicId in done
                Button(
                    onClick = {
                        if (guest || already) { open = null; return@Button }
                        scope.launch {
                            runCatching { repo.completeSpeakingTopic(user.uid, t.topicId, t.xp) }
                                .onSuccess { done = done + t.topicId; open = null }
                                .onFailure { status = "Save হয়নি: ${it.message}" }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)
                ) { Text(if (guest) "ফিরে যাও (sign in করলে XP পাবে)" else if (already) "✅ আগেই সম্পন্ন" else "⭐ Complete (+${t.xp} XP)", fontWeight = FontWeight.Bold) }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

// ───────────────────────── Aussprache-Lektionen (12 lessons) ─────────────────────────

@Composable
fun PronunciationLessonsScreen(user: SessionUser, guest: Boolean, repo: AuthRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val speak = rememberSpeedTts()
    val lessons = remember { SpeakingTopicsData.lessons(context) }
    var done by remember { mutableStateOf<Set<String>>(emptySet()) }
    var open by remember { mutableStateOf<PronLesson?>(null) }
    var practicing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Int?>(null) }
    var awarded by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf<String?>(null) }
    var runKey by remember { mutableIntStateOf(0) }
    LaunchedEffect(user.uid, guest) {
        if (!guest) runCatching { repo.loadProfileData(user.uid) }.onSuccess { done = it.completed() }
    }
    fun back() { if (result != null) { result = null; practicing = false } else if (practicing) practicing = false else if (open != null) open = null else onBack() }
    BackHandler(enabled = open != null) { back() }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        val l = open
        Header(l?.title ?: "Aussprache-Lektionen · উচ্চারণ", ::back)
        status?.let { Text(it, color = Rose, fontSize = 12.sp) }
        when {
            l == null -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(lessons, key = { it.id }) { x ->
                    SimpleListCard(x.title, AppLang.pick(x.subBn, x.subEn), "${x.examples.size} Beispiele · ${x.exercises.size} Übungen · ⚡ ${x.xp} XP", x.topicId in done) { open = x; practicing = false; result = null }
                }
            }
            result != null -> Column(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("$result / ${l.exercises.size}", color = Gold, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold)
                Text(if (guest) "Sign in করলে XP save হবে।" else if (awarded > 0) "⚡ +$awarded XP!" else "আগেই সম্পন্ন করা হয়েছে।", color = MainText)
                Button(onClick = { result = null; practicing = false }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)) { Text("ফিরে যাও", fontWeight = FontWeight.Bold) }
                OutlinedButton(onClick = { result = null; runKey++ }, modifier = Modifier.fillMaxWidth()) { Text("আবার চেষ্টা করো") }
            }
            practicing -> key(runKey) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val items = remember(l, runKey, AppLang.code) {
                        l.exercises.map { q ->
                            val opts = if (AppLang.code == "en" && q.optsEn.size == q.optsBn.size) q.optsEn else q.optsBn
                            PracticeItem(AppLang.pick(q.qBn, q.qEn), opts, opts[q.answer.coerceIn(0, opts.lastIndex)])
                        }
                    }
                    PracticeRun(items, shuffle = true) { correct ->
                        awarded = 0
                        if (!guest && l.topicId !in done) {
                            awarded = l.xp
                            scope.launch {
                                runCatching { repo.completeSpeakingTopic(user.uid, l.topicId, l.xp) }
                                    .onSuccess { done = done + l.topicId }
                                    .onFailure { status = "Save হয়নি: ${it.message}" }
                            }
                        }
                        result = correct
                    }
                }
            }
            else -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(AppLang.pick(l.subBn, l.subEn), color = Muted, fontSize = 12.sp)
                l.examples.forEach { e ->
                    Card(Modifier.fillMaxWidth().clickable { speak(e.word.substringBefore(" [").substringAfter("— "), 0.8f, false) }, colors = CardDefaults.cardColors(containerColor = CardSurface), shape = RoundedCornerShape(12.dp)) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(e.word, color = Gold, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                if (e.ipa.isNotBlank()) Text("/${e.ipa}/", color = Teal, fontSize = 12.sp)
                                Text(AppLang.pick(e.bn, e.en), color = MainText, fontSize = 13.sp)
                                if (e.sentence.isNotBlank()) Text(e.sentence, color = Muted, fontSize = 12.sp)
                            }
                            Icon(Icons.Default.VolumeUp, "শুনুন", tint = Teal)
                        }
                    }
                    if (e.sentence.isNotBlank()) TextButton(onClick = { speak(e.sentence, 0.8f, false) }) { Text("▶ Satz anhören", fontSize = 12.sp) }
                }
                if (l.exercises.isNotEmpty()) Button(onClick = { practicing = true; runKey++ }, modifier = Modifier.fillMaxWidth().height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)) {
                    Text("Übungen starten (${l.exercises.size})", fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

// ───────────────────────── Zungenbrecher ─────────────────────────

private val TWISTER_XP = mapOf("A1" to 20, "A2" to 25, "B1" to 30, "B2" to 35, "C1" to 40, "C2" to 50)

@Composable
fun TwistersScreen(user: SessionUser, guest: Boolean, repo: AuthRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val speak = rememberSpeedTts()
    val twisters = remember { SpeakingTopicsData.twisters(context) }
    var done by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var open by remember { mutableStateOf<Int?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(user.uid, guest) {
        if (!guest) runCatching { repo.loadProfileData(user.uid) }.onSuccess { d ->
            done = (d["zungenbrecherDone"] as? List<*>)?.filterIsInstance<Number>()?.map { it.toInt() }?.toSet() ?: emptySet()
        }
    }
    BackHandler(enabled = open != null) { open = null }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Header("Zungenbrecher · জিভের ব্যায়াম") { if (open != null) open = null else onBack() }
        status?.let { Text(it, color = Rose, fontSize = 12.sp) }
        val idx = open
        if (idx == null) {
            Text("${done.size} / ${twisters.size} geschafft", color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(twisters.indices.toList(), key = { it }) { i ->
                    val t = twisters[i]
                    SimpleListCard(t.text, AppLang.pick(t.bn, t.en), "${t.level} · ⚡ ${TWISTER_XP[t.level] ?: 20} XP", i in done) { open = i }
                }
            }
        } else {
            val t = twisters[idx]
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Surface), shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(t.level, color = Muted, fontSize = 11.sp)
                        Text(t.text, color = Gold, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text(AppLang.pick(t.bn, t.en), color = MainText, fontSize = 13.sp)
                    }
                }
                Text("Erst langsam, dann normal, dann schnell – 3× hintereinander, am Ende 5× wiederholen.", color = Muted, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { speak(t.text, 0.55f, false) }) { Text("🐢 Slow") }
                    OutlinedButton(onClick = { speak(t.text, 0.9f, false) }) { Text("🚶 Normal") }
                    OutlinedButton(onClick = { speak(t.text, 1.4f, false) }) { Text("🐇 Fast") }
                }
                val already = idx in done
                Button(
                    onClick = {
                        if (guest || already) { open = null; return@Button }
                        val xp = TWISTER_XP[t.level] ?: 20
                        scope.launch {
                            runCatching { repo.completeTwister(user.uid, idx, xp) }
                                .onSuccess { done = done + idx; open = null }
                                .onFailure { status = "Save হয়নি: ${it.message}" }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)
                ) { Text(if (guest) "ফিরে যাও" else if (already) "✅ Schon geschafft" else "Said it! +${TWISTER_XP[t.level] ?: 20} XP", fontWeight = FontWeight.Bold) }
            }
        }
    }
}
