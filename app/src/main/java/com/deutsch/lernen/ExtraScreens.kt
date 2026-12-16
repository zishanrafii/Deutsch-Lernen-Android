package com.deutsch.lernen

import android.content.Context
import android.speech.tts.TextToSpeech
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.Locale

// ───────────────────────────── Rangliste ─────────────────────────────

@Composable
fun LeaderboardScreen(user: SessionUser, guest: Boolean, repo: AuthRepository, onBack: () -> Unit) {
    var entries by remember { mutableStateOf<List<AuthRepository.LeaderEntry>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        runCatching { repo.loadLeaderboard(50) }
            .onSuccess { entries = it }
            .onFailure { error = "Rangliste লোড হয়নি: ${it.message}"; entries = emptyList() }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Header("Rangliste · লিডারবোর্ড", onBack)
        if (guest) {
            // Firestore rules require sign-in to read publicProfiles.
            Text("Leaderboard দেখতে sign in করো।", color = Muted)
            return@Column
        }
        error?.let { Text(it, color = Rose, fontSize = 12.sp) }
        val list = entries
        if (list == null) { LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold); return@Column }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(list, key = { _, e -> e.uid }) { i, e ->
                val me = e.uid == user.uid
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = if (me) Gold.copy(alpha = .15f) else CardSurface),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(when (i) { 0 -> "🥇"; 1 -> "🥈"; 2 -> "🥉"; else -> "${i + 1}" }, color = Gold, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(34.dp))
                        Text(e.name + if (me) " (du)" else "", color = MainText, fontSize = 15.sp, modifier = Modifier.weight(1f))
                        Text("${e.xp} XP", color = Teal, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

// ───────────────────────────── Aussprache ─────────────────────────────

data class PronWord(val german: String, val ipa: String, val bengali: String, val example: String, val category: String, val level: String)

object PronData {
    private var cache: List<PronWord>? = null

    @Synchronized
    fun load(context: Context): List<PronWord> = cache ?: run {
        val text = context.applicationContext.assets.open("aussprache.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val arr = JSONArray(text)
        List(arr.length()) { i ->
            val r = arr.getJSONArray(i)
            PronWord(r.getString(0), r.optString(1), r.optString(2), r.optString(3), r.optString(4), r.optString(5))
        }.also { cache = it }
    }
}

/** Pronunciation trainer: IPA + Bangla meaning + tap-to-hear (system German TTS), filter by level. */
@Composable
fun AussprachScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var words by remember { mutableStateOf<List<PronWord>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var levelFilter by remember { mutableStateOf<String?>(null) }
    val speak = rememberTts(Locale.GERMANY, 0.8f)
    LaunchedEffect(Unit) { words = withContext(Dispatchers.Default) { PronData.load(context) } }
    val shown = remember(words, query, levelFilter) {
        words.filter { (levelFilter == null || it.level == levelFilter) &&
            (query.isBlank() || it.german.contains(query, true) || it.bengali.contains(query, true)) }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Header("Aussprache · উচ্চারণ", onBack)
        OutlinedTextField(
            value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("Search German or বাংলা") }, leadingIcon = { Icon(Icons.Default.Search, null, tint = Muted) }, colors = fieldColors()
        )
        Spacer(Modifier.height(8.dp))
        LazyRow {
            item { FilterChip(selected = levelFilter == null, onClick = { levelFilter = null }, label = { Text("Alle") }); Spacer(Modifier.width(6.dp)) }
            items(listOf("A1", "A2", "B1", "B2", "C1", "C2")) { l ->
                FilterChip(selected = levelFilter == l, onClick = { levelFilter = if (levelFilter == l) null else l }, label = { Text(l) })
                Spacer(Modifier.width(6.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("${shown.size} Wörter · tap করে শুনুন", color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(6.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shown.take(300)) { w ->
                Card(Modifier.fillMaxWidth().clickable { speak(w.german) }, colors = CardDefaults.cardColors(containerColor = CardSurface), shape = RoundedCornerShape(14.dp)) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(w.german, color = Gold, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                            if (w.ipa.isNotBlank()) Text("/${w.ipa}/", color = Teal, fontSize = 13.sp)
                            Text(w.bengali, color = MainText, fontSize = 13.sp)
                            if (w.example.isNotBlank()) Text(w.example, color = Muted, fontSize = 12.sp)
                            Text("${w.level} · ${w.category}", color = Muted, fontSize = 10.sp)
                        }
                        Icon(Icons.Default.VolumeUp, "শুনুন", tint = Teal)
                    }
                }
            }
        }
    }
}

@Composable
internal fun rememberTts(locale: Locale, rate: Float): (String) -> Unit {
    val context = LocalContext.current
    val holder = remember { arrayOfNulls<TextToSpeech>(1) }
    var ready by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        holder[0] = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val r = holder[0]?.setLanguage(locale)
                ready = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
                holder[0]?.setSpeechRate(rate)
            }
        }
        onDispose { holder[0]?.stop(); holder[0]?.shutdown(); holder[0] = null }
    }
    return { text -> if (ready) holder[0]?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "w") }
}
