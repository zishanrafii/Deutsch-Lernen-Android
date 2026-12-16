package com.deutsch.lernen

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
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
import org.json.JSONArray

data class QuizQuestion(val type: String, val question: String, val options: List<String>, val answer: String, val cat: String)

/** Same rules as the website's quiz-*.html: 20 questions per Stufe, 70% to pass, 10 XP per correct answer, +50 for 100%. */
object QuizRules {
    const val PER_STUFE = 20
    const val PASS_PCT = 70
    const val XP_CORRECT = 10
    const val XP_BONUS = 50
}

object QuizData {
    private val cache = HashMap<VocabLevel, List<QuizQuestion>>()

    @Synchronized
    fun load(context: Context, level: VocabLevel): List<QuizQuestion> = cache.getOrPut(level) {
        val text = context.applicationContext.assets.open("quiz/quiz_${level.code}.json")
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
        val arr = JSONArray(text)
        List(arr.length()) { i ->
            val r = arr.getJSONArray(i)
            val opts = r.getJSONArray(2)
            QuizQuestion(r.getString(0), r.getString(1), List(opts.length()) { opts.getString(it) }, r.getString(3), r.optString(4, ""))
        }
    }
}

/**
 * On-device copy of Stufe progress. Keeps unlocking working even when the server-side
 * quizStats write is not permitted by the current Firestore rules; merged with server data (best of both).
 */
private class LocalQuizStore(context: Context, uid: String, level: VocabLevel) {
    private val prefs = context.getSharedPreferences("quiz_${uid}_${level.code}", Context.MODE_PRIVATE)
    fun load(): Map<Int, AuthRepository.QuizSubState> = prefs.all.mapNotNull { (k, v) ->
        val n = k.toIntOrNull() ?: return@mapNotNull null
        val p = (v as? String)?.split(":") ?: return@mapNotNull null
        if (p.size != 3) return@mapNotNull null
        n to AuthRepository.QuizSubState(p[0].toIntOrNull() ?: 0, p[1].toIntOrNull() ?: 0, p[2] == "1")
    }.toMap()

    fun save(n: Int, s: AuthRepository.QuizSubState) {
        prefs.edit().putString(n.toString(), "${s.bestScore}:${s.attempts}:${if (s.completed) 1 else 0}").apply()
    }
}

@Composable
fun QuizScreen(user: SessionUser, guest: Boolean, repo: AuthRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    var level by remember { mutableStateOf<VocabLevel?>(null) }
    var stufe by remember { mutableStateOf<Int?>(null) }
    var attemptKey by remember { mutableIntStateOf(0) }

    fun goBack() {
        if (stufe != null) stufe = null
        else if (level != null) level = null
        else onBack()
    }
    BackHandler(enabled = level != null) { goBack() }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        val lv = level
        val st = stufe
        Header(
            when {
                lv != null && st != null -> "Quiz ${lv.title} · Stufe $st"
                lv != null -> "Quiz ${lv.title}"
                else -> "Vokabelquiz · কুইজ"
            }, ::goBack
        )
        when {
            lv == null -> {
                Text(
                    if (guest) "Gast-Modus: সব Stufe খোলা, কিন্তু XP/progress save হবে না।"
                    else "প্রতি Stufe-এ ২০টি প্রশ্ন। ৭০% পেলে পরের Stufe খুলবে।",
                    color = Muted, fontSize = 12.sp
                )
                Spacer(Modifier.height(10.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(VocabLevel.entries.toList(), key = { it.code }) { l ->
                        Card(
                            onClick = { level = l }, modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = CardSurface), shape = RoundedCornerShape(18.dp)
                        ) {
                            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column {
                                    Text(l.title, color = Gold, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                                    Text(l.subtitle, color = MainText, fontSize = 13.sp)
                                }
                                Text("50 Stufen · 1000 Fragen", color = Muted, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
            st == null -> StufeGrid(lv, user, guest, repo) { stufe = it; attemptKey++ }
            else -> QuizRun(
                level = lv, stufe = st, user = user, guest = guest, repo = repo, runKey = attemptKey,
                onRetry = { attemptKey++ },
                onNext = { stufe = st + 1; attemptKey++ },
                onGrid = { stufe = null }
            )
        }
    }
}

@Composable
private fun StufeGrid(level: VocabLevel, user: SessionUser, guest: Boolean, repo: AuthRepository, onOpen: (Int) -> Unit) {
    val context = LocalContext.current
    var progress by remember { mutableStateOf<Map<Int, AuthRepository.QuizSubState>>(emptyMap()) }
    var note by remember { mutableStateOf<String?>(null) }
    val total = 50
    LaunchedEffect(level) {
        if (guest) return@LaunchedEffect
        val local = LocalQuizStore(context, user.uid, level).load()
        val remote = runCatching { repo.loadQuizProgress(user.uid, level.code) }
            .onFailure { note = "Server progress লোড হয়নি (${it.message}); device-এর progress দেখানো হচ্ছে।" }
            .getOrDefault(emptyMap())
        progress = (local.keys + remote.keys).associateWith { n ->
            val a = local[n]; val b = remote[n]
            AuthRepository.QuizSubState(
                maxOf(a?.bestScore ?: 0, b?.bestScore ?: 0),
                maxOf(a?.attempts ?: 0, b?.attempts ?: 0),
                (a?.completed == true) || (b?.completed == true)
            )
        }
    }
    fun unlocked(n: Int) = guest || n == 1 || progress[n - 1]?.completed == true
    val done = progress.values.count { it.completed }
    Text("${level.title} · $done / $total Stufen সম্পন্ন", color = Gold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
    note?.let { Text(it, color = Rose, fontSize = 11.sp) }
    Spacer(Modifier.height(10.dp))
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items((1..total).chunked(5)) { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { n ->
                    val p = progress[n]
                    Card(
                        onClick = { onOpen(n) }, enabled = unlocked(n), modifier = Modifier.weight(1f).heightIn(min = 70.dp),
                        colors = CardDefaults.cardColors(containerColor = CardSurface, disabledContainerColor = CardSurface.copy(alpha = .5f)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(Modifier.fillMaxWidth().padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            if (unlocked(n)) {
                                Text("$n", color = if (p?.completed == true) Teal else Gold, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                                if (p != null && p.attempts > 0) Text("${p.bestScore}%", color = Muted, fontSize = 10.sp)
                            } else Icon(Icons.Default.Lock, "locked", tint = Muted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuizRun(
    level: VocabLevel, stufe: Int, user: SessionUser, guest: Boolean, repo: AuthRepository, runKey: Int,
    onRetry: () -> Unit, onNext: () -> Unit, onGrid: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var questions by remember(level, stufe, runKey) { mutableStateOf<List<QuizQuestion>?>(null) }
    var index by remember(level, stufe, runKey) { mutableIntStateOf(0) }
    var picked by remember(level, stufe, runKey) { mutableStateOf<String?>(null) }
    var correct by remember(level, stufe, runKey) { mutableIntStateOf(0) }
    var saved by remember(level, stufe, runKey) { mutableStateOf<String?>(null) }
    var finished by remember(level, stufe, runKey) { mutableStateOf(false) }
    var showExit by remember { mutableStateOf(false) }

    LaunchedEffect(level, stufe, runKey) {
        questions = withContext(Dispatchers.Default) {
            val all = QuizData.load(context, level)
            val start = (stufe - 1) * QuizRules.PER_STUFE
            all.subList(start, minOf(start + QuizRules.PER_STUFE, all.size))
        }
    }
    val qs = questions
    if (qs == null) { LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold); return }

    if (finished) {
        val pct = Math.round(correct * 100f / qs.size)
        val passed = pct >= QuizRules.PASS_PCT
        val xp = correct * QuizRules.XP_CORRECT + if (pct == 100) QuizRules.XP_BONUS else 0
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (pct >= 90) "🏆" else if (pct >= 70) "🎉" else if (pct >= 50) "💪" else "😅", fontSize = 48.sp)
            Text(if (pct >= 90) "অসাধারণ!" else if (pct >= 70) "পাস হয়েছে!" else if (pct >= 50) "প্রায় হয়ে গেছে!" else "আবার চেষ্টা করো", color = MainText, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Text("$pct%", color = if (passed) Teal else Rose, fontSize = 40.sp, fontWeight = FontWeight.ExtraBold)
            Text("সঠিক $correct · ভুল ${qs.size - correct}" + if (guest) "" else " · ⚡ +$xp XP", color = Muted)
            Text(
                if (passed) (if (stufe < 50) "✅ পাস! Stufe ${stufe + 1} এখন unlock হয়েছে 🔓" else "✅ সব Stufe সম্পন্ন!")
                else "❌ পাস করতে ${QuizRules.PASS_PCT}% দরকার। আরেকবার চেষ্টা করো!",
                color = if (passed) Teal else Rose, textAlign = TextAlign.Center
            )
            if (guest) Text("Guest mode: progress save হয়নি।", color = Muted, fontSize = 11.sp)
            saved?.let { Text(it, color = Rose, fontSize = 11.sp, textAlign = TextAlign.Center) }
            if (passed && stufe < 50) Button(onClick = onNext, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)) { Text("পরের Stufe →", fontWeight = FontWeight.Bold) }
            OutlinedButton(onClick = onRetry, modifier = Modifier.fillMaxWidth()) { Text("আবার চেষ্টা করো") }
            OutlinedButton(onClick = onGrid, modifier = Modifier.fillMaxWidth()) { Text("সব Stufe দেখো") }
        }
        return
    }

    val q = qs[index]
    BackHandler(enabled = true) { showExit = true }
    if (showExit) {
        AlertDialog(
            onDismissRequest = { showExit = false },
            title = { Text("Quiz বাতিল?") },
            text = { Text("বাতিল করলে এই session-এর progress save হবে না।") },
            confirmButton = { TextButton(onClick = { showExit = false; onGrid() }) { Text("বাতিল করো", color = Rose) } },
            dismissButton = { TextButton(onClick = { showExit = false }) { Text("চালিয়ে যাও") } }
        )
    }

    fun finish() {
        finished = true
        if (guest) return
        val pct = Math.round(correct * 100f / qs.size)
        val passed = pct >= QuizRules.PASS_PCT
        val xp = correct * QuizRules.XP_CORRECT + if (pct == 100) QuizRules.XP_BONUS else 0
        val store = LocalQuizStore(context, user.uid, level)
        val prev = store.load()[stufe]
        val updated = AuthRepository.QuizSubState(maxOf(prev?.bestScore ?: 0, pct), (prev?.attempts ?: 0) + 1, passed || prev?.completed == true)
        store.save(stufe, updated)
        scope.launch {
            try {
                saved = repo.saveQuizResult(user.uid, level.code, stufe, 50, pct, passed, correct, qs.size, xp, prev)
            } catch (e: Exception) {
                saved = "XP save হয়নি, ইন্টারনেট চেক করো (${e.message})"
            }
        }
    }

    LinearProgressIndicator(progress = { index.toFloat() / qs.size }, modifier = Modifier.fillMaxWidth(), color = Gold, trackColor = Color.White.copy(alpha = .08f))
    Spacer(Modifier.height(10.dp))
    Text("${index + 1} / ${qs.size}" + if (q.cat.isNotBlank()) " · ${q.cat}" else "", color = Muted, fontSize = 11.sp)
    Spacer(Modifier.height(8.dp))
    Text(q.question, color = MainText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(14.dp))
    val shuffled = remember(level, stufe, runKey, index) { q.options.shuffled() }
    shuffled.forEach { opt ->
        val isAnswer = opt == q.answer
        val bg = when {
            picked == null -> CardSurface
            isAnswer -> Teal.copy(alpha = .25f)
            opt == picked -> Rose.copy(alpha = .25f)
            else -> CardSurface
        }
        Card(
            onClick = { if (picked == null) { picked = opt; if (isAnswer) correct++ } },
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            colors = CardDefaults.cardColors(containerColor = bg), shape = RoundedCornerShape(14.dp)
        ) { Text(opt, color = MainText, fontSize = 16.sp, modifier = Modifier.padding(16.dp)) }
    }
    if (picked != null) {
        Spacer(Modifier.height(6.dp))
        Button(
            onClick = { picked = null; if (index < qs.lastIndex) index++ else finish() },
            modifier = Modifier.fillMaxWidth().height(48.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)
        ) { Text(if (index < qs.lastIndex) "পরের প্রশ্ন →" else "ফলাফল দেখো", fontWeight = FontWeight.Bold) }
    }
}
