package com.deutsch.lernen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale

private data class ExamDef(
    val lesenText: String, val lesen: List<PracticeItem>, val hoerenText: String, val hoeren: List<PracticeItem>,
    val writingPrompt: String, val minWords: Int
)

private fun loadExams(context: android.content.Context): Map<String, ExamDef> {
    val root = JSONObject(context.applicationContext.assets.open("exams.json").bufferedReader(Charsets.UTF_8).use { it.readText() })
    fun items(arr: org.json.JSONArray) = List(arr.length()) { i ->
        val q = arr.getJSONObject(i); val o = q.getJSONArray("opts")
        val opts = List(o.length()) { o.getString(it) }
        PracticeItem(q.getString("q"), opts, opts[q.getInt("correct")])
    }
    return root.keys().asSequence().associateWith { k ->
        val e = root.getJSONObject(k)
        ExamDef(
            e.getJSONObject("lesen").getString("passage"), items(e.getJSONObject("lesen").getJSONArray("questions")),
            e.getJSONObject("hoeren").getString("passage"), items(e.getJSONObject("hoeren").getJSONArray("questions")),
            e.getJSONObject("schreiben").getString("prompt"), e.getJSONObject("schreiben").getInt("minWords")
        )
    }
}

/** Prüfung: Lesen + Hören + Schreiben, pass at 70% overall (+150 XP), A1 free, other levels need Pro (as on the website). */
@Composable
fun ExamScreen(user: SessionUser, guest: Boolean, repo: AuthRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val speak = rememberTts(Locale.GERMANY, 0.8f)
    val exams = remember { loadExams(context) }
    var hasPro by remember { mutableStateOf(false) }
    var level by remember { mutableStateOf<String?>(null) }
    var stage by remember { mutableStateOf("lesen") } // lesen | hoeren | schreiben | grading | result
    var lesenCorrect by remember { mutableIntStateOf(0) }
    var hoerenCorrect by remember { mutableIntStateOf(0) }
    var writing by remember { mutableStateOf("") }
    var overall by remember { mutableIntStateOf(0) }
    var parts by remember { mutableStateOf(Triple(0, 0, 0)) }
    var note by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(user.uid, guest) {
        if (!guest) runCatching { repo.hasProAccess(user.uid) }.onSuccess { hasPro = it }
    }
    fun words(t: String) = t.trim().split(Regex("\\s+")).count { it.isNotBlank() }
    fun leave() { if (level != null) { level = null; stage = "lesen"; writing = ""; note = null } else onBack() }
    BackHandler(enabled = level != null) { leave() }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Header(level?.let { "Prüfung $it" } ?: "Prüfung · পরীক্ষা", ::leave)
        if (guest) { Text("পরীক্ষা দিতে sign in করো।", color = Muted); return@Column }
        val lv = level
        val ex = lv?.let { exams[it] }
        if (lv == null || ex == null) {
            Text("Lesen + Hören + Schreiben · ৭০% পেলে পাস (+150 XP). A1 free, বাকি level-এ Pro লাগে।", color = Muted, fontSize = 12.sp)
            exams.keys.sorted().forEach { k ->
                val locked = k != "A1" && !hasPro
                Card(
                    onClick = { level = k; stage = "lesen"; lesenCorrect = 0; hoerenCorrect = 0; writing = ""; note = null },
                    enabled = !locked, modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = CardSurface, disabledContainerColor = CardSurface.copy(alpha = .5f)),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(k, color = if (locked) Muted else Gold, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
                        Text(if (locked) "🔒 Pro" else if (k == "A1") "Free" else "Pro ✓", color = Muted, fontSize = 12.sp)
                    }
                }
            }
            return@Column
        }
        when (stage) {
            "lesen" -> {
                Text("📖 Lesen", color = Gold, fontWeight = FontWeight.Bold)
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = CardSurface), shape = RoundedCornerShape(14.dp)) {
                    Text(ex.lesenText, color = MainText, fontSize = 15.sp, lineHeight = 24.sp, modifier = Modifier.padding(14.dp))
                }
                key("lesen") { PracticeRun(ex.lesen, shuffle = false) { lesenCorrect = it; stage = "hoeren" } }
            }
            "hoeren" -> {
                Text("👂 Hören", color = Gold, fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = { speak(ex.hoerenText) }) { Icon(Icons.Default.VolumeUp, null); Text("  Text anhören") }
                key("hoeren") { PracticeRun(ex.hoeren, shuffle = false) { hoerenCorrect = it; stage = "schreiben" } }
            }
            "schreiben" -> {
                Text("✍️ Schreiben", color = Gold, fontWeight = FontWeight.Bold)
                Text(ex.writingPrompt, color = MainText, fontSize = 14.sp)
                OutlinedTextField(writing, { writing = it }, modifier = Modifier.fillMaxWidth(), minLines = 5, colors = fieldColors(),
                    label = { Text("${words(writing)} / mindestens ${ex.minWords} Wörter") })
                Button(
                    onClick = {
                        stage = "grading"
                        scope.launch {
                            val lesenPct = Math.round(lesenCorrect * 100f / ex.lesen.size)
                            val hoerenPct = Math.round(hoerenCorrect * 100f / ex.hoeren.size)
                            val w = words(writing)
                            var schreiben: Int
                            if (w < ex.minWords) schreiben = Math.round(w.toFloat() / ex.minWords * 40)
                            else schreiben = try { repo.requestWritingFeedback(writing.trim(), lv).score.coerceIn(0, 100) }
                            catch (e: Exception) { note = "⚠️ AI feedback পাওয়া যায়নি, শব্দসংখ্যা অনুযায়ী স্কোর দেওয়া হয়েছে।"; 75 }
                            val total = Math.round((lesenPct + hoerenPct + schreiben) / 3f)
                            val passed = total >= 70
                            parts = Triple(lesenPct, hoerenPct, schreiben); overall = total
                            runCatching { repo.saveExamAttempt(user.uid, lv, lesenPct, hoerenPct, schreiben, total, passed, writing.trim()) }
                                .onFailure { note = (note ?: "") + " Result save হয়নি: ${it.message}" }
                            stage = "result"
                        }
                    },
                    enabled = writing.isNotBlank(), modifier = Modifier.fillMaxWidth().height(50.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)
                ) { Text("Prüfung abgeben", fontWeight = FontWeight.Bold) }
            }
            "grading" -> {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold)
                Text("AI আপনার লেখা যাচাই করছে...", color = Muted)
            }
            else -> Column(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val passed = overall >= 70
                Text(if (passed) "🏆 Bestanden!" else "📚 Nicht bestanden", color = if (passed) Teal else Rose, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                Text("$overall%", color = Gold, fontSize = 40.sp, fontWeight = FontWeight.ExtraBold)
                Text("Lesen ${parts.first}% · Hören ${parts.second}% · Schreiben ${parts.third}%", color = MainText, textAlign = TextAlign.Center)
                if (passed) Text("⚡ +150 XP", color = Teal)
                note?.let { Text(it, color = Rose, fontSize = 11.sp, textAlign = TextAlign.Center) }
                Button(onClick = { leave() }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)) { Text("ফিরে যাও", fontWeight = FontWeight.Bold) }
            }
        }
    }
}
