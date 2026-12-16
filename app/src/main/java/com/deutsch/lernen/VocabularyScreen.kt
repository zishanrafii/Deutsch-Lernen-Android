package com.deutsch.lernen

import android.speech.tts.TextToSpeech
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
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
import java.util.Locale

/**
 * Native port of the website's woerterbuch pages:
 * level (A1–C2) -> sub-levels of 20 words (70% unlock rule) -> flashcards.
 * Signed-in users persist progress exactly like the website (masteredVocabIds + 5 XP).
 * Guests browse read-only: nothing is written and every sub-level is open.
 */
@Composable
fun VocabularyScreen(user: SessionUser, guest: Boolean, repo: AuthRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var level by remember { mutableStateOf<VocabLevel?>(null) }
    var subIdx by remember { mutableStateOf<Int?>(null) }
    var query by remember { mutableStateOf("") }
    var mastered by remember { mutableStateOf<Set<String>>(emptySet()) }
    var loaded by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    val words = remember { mutableStateMapOf<VocabLevel, List<VocabWord>>() }
    val speak = rememberGermanTts()
    val srs = remember(user.uid) { SrsStore(context, user.uid) }
    var review by remember { mutableStateOf(false) }
    var srsTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.Default) {
            VocabLevel.entries.forEach { lv ->
                val list = VocabData.load(context, lv)
                withContext(Dispatchers.Main) { words[lv] = list }
            }
        }
        if (!guest) {
            runCatching { repo.loadMasteredIds(user.uid) }
                .onSuccess { mastered = it }
                .onFailure { status = "Progress লোড করা যায়নি: ${it.message}" }
        }
        loaded = true
    }

    fun goBack() {
        if (review) { review = false; srsTick++ }
        else if (subIdx != null) subIdx = null
        else if (level != null) level = null
        else onBack()
    }
    BackHandler(enabled = review || subIdx != null || level != null) { goBack() }

    val currentLevel = level
    val currentSub = subIdx
    val levelWords = currentLevel?.let { words[it] }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Header(
            when {
                review -> "Wiederholung · রিভিউ"
                currentLevel != null && currentSub != null -> "${currentLevel.title} · Sub-level ${currentSub + 1}"
                currentLevel != null -> "Vokabeln · ${currentLevel.title}"
                else -> "Vokabeln · শব্দভান্ডার"
            },
            ::goBack
        )
        status?.let { Text(it, color = Rose, fontSize = 12.sp); Spacer(Modifier.height(6.dp)) }

        when {
            !loaded && words.isEmpty() -> LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold)

            review -> {
                val byId = remember(words.size) { words.values.flatten().associateBy { it.id } }
                val due = remember(srsTick, byId.size) { srs.dueIds(20).mapNotNull { byId[it] } }
                if (due.isEmpty()) Text("🎉 আজকের জন্য কোনো রিভিউ বাকি নেই!", color = Teal)
                else FlashcardSession(
                    key = "review-$srsTick", words = due, mastered = mastered, guest = guest, review = true, speak = speak,
                    onKnown = { srs.record(it.id, true) }, onUnknown = { srs.record(it.id, false) },
                    onDone = { review = false; srsTick++ }
                )
            }

            currentLevel != null && currentSub != null && levelWords != null -> {
                val subs = remember(levelWords) { VocabData.subLevels(levelWords) }
                val sub = subs.getOrNull(currentSub)
                if (sub != null) {
                    FlashcardSession(
                        key = "${currentLevel.code}-$currentSub",
                        words = sub,
                        mastered = mastered,
                        guest = guest,
                        speak = speak,
                        onUnknown = { word -> if (!guest) srs.record(word.id, false) },
                        onKnown = { word ->
                            if (!guest) srs.record(word.id, true)
                            if (guest || word.id in mastered) return@FlashcardSession
                            scope.launch {
                                try {
                                    repo.markVocabMastered(user.uid, word.id)
                                    mastered = mastered + word.id
                                    status = null
                                } catch (e: Exception) {
                                    status = "সংরক্ষণ করতে সমস্যা হয়েছে, ইন্টারনেট চেক করো।"
                                }
                            }
                        },
                        onDone = { subIdx = null }
                    )
                }
            }

            currentLevel != null && levelWords != null -> SubLevelGrid(
                subs = remember(levelWords) { VocabData.subLevels(levelWords) },
                mastered = mastered,
                guest = guest,
                onOpen = { subIdx = it }
            )

            else -> LevelList(
                words = words,
                mastered = mastered,
                guest = guest,
                query = query,
                onQuery = { query = it },
                speak = speak,
                dueCount = if (guest) 0 else remember(srsTick, loaded) { srs.dueCount() },
                onReview = { review = true },
                onOpen = { level = it }
            )
        }
    }
}

@Composable
private fun LevelList(
    words: Map<VocabLevel, List<VocabWord>>,
    mastered: Set<String>,
    guest: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    speak: (String) -> Unit,
    dueCount: Int,
    onReview: () -> Unit,
    onOpen: (VocabLevel) -> Unit
) {
    val q = query.trim()
    val results = remember(q, words.size) {
        if (q.length < 2) emptyList()
        else VocabLevel.entries.flatMap { words[it].orEmpty() }
            .filter { it.german.contains(q, true) || it.bengali.contains(q, true) }
            .take(100)
    }
    OutlinedTextField(
        value = query, onValueChange = onQuery, modifier = Modifier.fillMaxWidth(), singleLine = true,
        label = { Text("Search German or বাংলা (A1–C2)") },
        leadingIcon = { Icon(Icons.Default.Search, null, tint = Muted) }, colors = fieldColors()
    )
    Spacer(Modifier.height(10.dp))
    if (q.length >= 2) {
        Text("${results.size}${if (results.size == 100) "+" else ""} results", color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(6.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(results, key = { it.id }) { WordRow(it, it.id in mastered, speak) }
        }
        return
    }
    if (guest) {
        Text("Gast-Modus: শুধু পড়া যাবে, progress save হবে না। Progress রাখতে sign in করো।", color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(8.dp))
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { ModuleHeroBanner(R.drawable.banner_vocabulary, "Vocabulary Builder. Learn new German words every day.") }
        if (dueCount > 0) item {
            Button(onClick = onReview, modifier = Modifier.fillMaxWidth().height(50.dp), colors = ButtonDefaults.buttonColors(containerColor = Teal, contentColor = Bg)) {
                Text("🔁 Wiederholung · $dueCount শব্দ রিভিউ বাকি", fontWeight = FontWeight.Bold)
            }
        }
        items(VocabLevel.entries.toList(), key = { it.code }) { lv ->
            val list = words[lv].orEmpty()
            val done = VocabData.masteredIn(list, mastered)
            val pct = if (list.isEmpty()) 0f else done.toFloat() / list.size
            Card(
                onClick = { onOpen(lv) }, enabled = list.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = CardSurface),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(lv.title, color = Gold, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                        Text("${list.size} Wörter", color = Muted, fontSize = 12.sp)
                    }
                    Text(lv.subtitle, color = MainText, fontSize = 13.sp)
                    LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth(), color = Teal, trackColor = Color.White.copy(alpha = .08f))
                    Text(if (guest) "Browse only" else "$done / ${list.size} mastered", color = Muted, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun WordRow(word: VocabWord, isMastered: Boolean, speak: (String) -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable { speak(word.german) },
        colors = CardDefaults.cardColors(containerColor = CardSurface), shape = RoundedCornerShape(14.dp)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(word.german, color = Gold, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                if (isMastered) Text("✓", color = Teal, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(word.id, color = Muted, fontSize = 10.sp)
            }
            Text(word.bengali, color = Teal, fontSize = 14.sp)
            if (word.example.isNotBlank()) Text(word.example, color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun SubLevelGrid(subs: List<List<VocabWord>>, mastered: Set<String>, guest: Boolean, onOpen: (Int) -> Unit) {
    Text("প্রতি sub-level-এ ২০টি শব্দ। আগেরটির ৭০% master করলে পরেরটি খুলবে।", color = Muted, fontSize = 12.sp)
    Spacer(Modifier.height(10.dp))
    val rows = remember(subs.size) { (0 until subs.size).chunked(4) }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(rows) { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { idx ->
                    val sub = subs[idx]
                    val unlocked = guest || VocabData.isUnlocked(subs, idx, mastered)
                    val done = VocabData.masteredIn(sub, mastered)
                    Card(
                        onClick = { onOpen(idx) }, enabled = unlocked,
                        modifier = Modifier.weight(1f).heightIn(min = 84.dp),
                        colors = CardDefaults.cardColors(containerColor = CardSurface, disabledContainerColor = CardSurface.copy(alpha = .5f)),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(Modifier.fillMaxWidth().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            if (unlocked) {
                                Text("${idx + 1}", color = Gold, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                                if (!guest) Text("$done/${sub.size}", color = if (done == sub.size) Teal else Muted, fontSize = 11.sp)
                            } else {
                                Icon(Icons.Default.Lock, "locked", tint = Muted)
                                Text("${idx + 1}", color = Muted, fontSize = 11.sp)
                            }
                        }
                    }
                }
                // keep the last row's cells the same width
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun FlashcardSession(
    key: String,
    words: List<VocabWord>,
    mastered: Set<String>,
    guest: Boolean,
    speak: (String) -> Unit,
    onKnown: (VocabWord) -> Unit,
    onDone: () -> Unit,
    onUnknown: (VocabWord) -> Unit = {},
    review: Boolean = false
) {
    var index by remember(key) { mutableIntStateOf(0) }
    var flipped by remember(key) { mutableStateOf(false) }
    var finished by remember(key) { mutableStateOf(false) }

    if (finished) {
        val done = VocabData.masteredIn(words, mastered)
        Column(Modifier.fillMaxWidth().padding(top = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("🎉 Sub-level সম্পন্ন!", color = Gold, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
            Text(
                if (guest) "Sign in করলে তোমার progress save হবে।"
                else "তুমি $done/${words.size} শব্দ master করেছো।",
                color = MainText, textAlign = TextAlign.Center
            )
            Button(onClick = onDone, colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)) {
                Text("Sub-level লিস্টে ফিরে যাও", fontWeight = FontWeight.Bold)
            }
            OutlinedButton(onClick = { index = 0; flipped = false; finished = false }) { Text("আবার শুরু করো") }
        }
        return
    }

    val word = words[index.coerceIn(0, words.lastIndex)]
    fun advance() {
        flipped = false
        if (index < words.lastIndex) index++ else finished = true
    }

    LinearProgressIndicator(progress = { index.toFloat() / words.size }, modifier = Modifier.fillMaxWidth(), color = Gold, trackColor = Color.White.copy(alpha = .08f))
    Spacer(Modifier.height(14.dp))
    Card(
        onClick = { flipped = !flipped },
        modifier = Modifier.fillMaxWidth().heightIn(min = 250.dp),
        colors = CardDefaults.cardColors(containerColor = Surface), shape = RoundedCornerShape(24.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("${index + 1} / ${words.size}", color = Muted, fontSize = 11.sp)
            Spacer(Modifier.height(20.dp))
            Text(word.german, color = Gold, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)
            IconButton(onClick = { speak(word.german) }) { Icon(Icons.Default.VolumeUp, "উচ্চারণ শুনুন", tint = Teal) }
            if (flipped) {
                Text(word.bengali, color = Teal, fontSize = 21.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                if (word.example.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(word.example, color = MainText, fontSize = 14.sp, textAlign = TextAlign.Center)
                }
            } else {
                Text("Tap to reveal বাংলা meaning", color = Muted, fontSize = 12.sp)
            }
            Spacer(Modifier.height(14.dp))
            Text(if (word.id in mastered) "${word.id} ✓" else word.id, color = Muted, fontSize = 10.sp)
        }
    }
    Spacer(Modifier.height(14.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton(onClick = { onUnknown(word); advance() }, modifier = Modifier.weight(1f).height(48.dp)) { Text("জানি না") }
        Button(
            onClick = { onKnown(word); advance() },
            modifier = Modifier.weight(1f).height(48.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)
        ) { Text(if (guest || review) "জানি" else "জানি +5 XP", fontWeight = FontWeight.Bold) }
    }
    Spacer(Modifier.height(8.dp))
    OutlinedButton(
        onClick = { flipped = false; if (index > 0) index-- },
        enabled = index > 0, modifier = Modifier.fillMaxWidth()
    ) { Text("← Previous") }
}

/** German text-to-speech (de-DE, slightly slower), mirrors the website's pronounce button. */
@Composable
private fun rememberGermanTts(): (String) -> Unit {
    val context = LocalContext.current
    val holder = remember { arrayOfNulls<TextToSpeech>(1) }
    var ready by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        holder[0] = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = holder[0]?.setLanguage(Locale.GERMANY)
                ready = result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
                holder[0]?.setSpeechRate(0.86f)
            }
        }
        onDispose { holder[0]?.stop(); holder[0]?.shutdown(); holder[0] = null }
    }
    return { text -> if (ready) holder[0]?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "word") }
}
