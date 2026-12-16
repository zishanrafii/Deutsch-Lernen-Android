package com.deutsch.lernen

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private const val SITE = "https://deutsch-lernen-bd.netlify.app"

private fun openUrl(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

// ───────────────────────── Daily Challenge ─────────────────────────
// Same 7 challenges as the website's dashboard (indexed by weekday, Sunday = 0). Completion is tracked on the phone only
// (the website does not store it either), so it never touches XP or Firestore.

private val CHALLENGES = listOf(
    "১০টি নতুন German word শিখুন এবং বাক্যে ব্যবহার করুন" to "Learn 10 new German words and use them in sentences",
    "Quiz-এ ৮০% বা বেশি score করুন" to "Score 80% or higher on a quiz",
    "Grammatik-এর একটি topic পড়ুন এবং exercise করুন" to "Read a Grammatik topic and do the exercise",
    "Community-তে ৩টি German sentence লিখুন" to "Write 3 German sentences in the community",
    "Speaking practice-এ ৫টি German sentence বলুন" to "Say 5 German sentences in speaking practice",
    "Artikel (der/die/das) সহ ১০টি Nomen মুখস্থ করুন" to "Memorize 10 nouns with their article (der/die/das)",
    "Roadmap-এর একটি topic সম্পন্ন করুন" to "Complete one topic on the roadmap"
)

@Composable
fun DailyChallengeScreen(user: SessionUser, onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.applicationContext.getSharedPreferences("challenge_${user.uid}", Context.MODE_PRIVATE) }
    val dayFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    val today = remember { dayFmt.format(Date()) }
    var doneDays by remember { mutableStateOf(prefs.getStringSet("done", emptySet()) ?: emptySet()) }
    val dow = Calendar.getInstance().get(Calendar.DAY_OF_WEEK) - 1
    val done = today in doneDays

    fun streakDays(): Int {
        val c = Calendar.getInstance()
        if (dayFmt.format(c.time) !in doneDays) c.add(Calendar.DAY_OF_YEAR, -1)
        var n = 0
        while (dayFmt.format(c.time) in doneDays) { n++; c.add(Calendar.DAY_OF_YEAR, -1) }
        return n
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Header("Daily Challenge · আজকের টাস্ক", onBack)
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Surface), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("🎯 HEUTE", color = Muted, fontSize = 11.sp)
                Text(AppLang.pick(CHALLENGES[dow].first, CHALLENGES[dow].second), color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("🔥 ${streakDays()} Tage in Folge", color = Teal, fontSize = 13.sp)
            }
        }
        Button(
            onClick = {
                doneDays = if (done) doneDays - today else doneDays + today
                prefs.edit().putStringSet("done", doneDays).apply()
            },
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = if (done) Teal else Gold, contentColor = Bg)
        ) { Text(if (done) "✅ Heute erledigt (zurücknehmen)" else "Als erledigt markieren", fontWeight = FontWeight.Bold) }
        Text("Diese Challenge gibt keine XP – sie hält nur deine Gewohnheit fest und wird auf diesem Telefon gespeichert.", color = Muted, fontSize = 11.sp)
        Text("Diese Woche", color = Gold, fontWeight = FontWeight.Bold)
        CHALLENGES.forEachIndexed { i, c ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(listOf("So", "Mo", "Di", "Mi", "Do", "Fr", "Sa")[i], color = if (i == dow) Gold else Muted, fontWeight = FontWeight.Bold, modifier = Modifier.width(32.dp))
                Text(AppLang.pick(c.first, c.second), color = if (i == dow) MainText else Muted, fontSize = 12.sp)
            }
        }
    }
}

// ───────────────────────── Invite ─────────────────────────

private data class Tier(val count: Int, val icon: String, val title: String, val reward: String)

private val TIERS = listOf(
    Tier(1, "⭐", "Erster Freund", "+200 XP (auto)"),
    Tier(3, "🎉", "3 Freunde", "7 Tage Premium gratis"),
    Tier(5, "🔥", "5 Freunde", "15 Tage Premium gratis"),
    Tier(10, "💎", "10 Freunde", "1 Monat Premium + Badge"),
    Tier(25, "👑", "Referral King", "20% Rabatt für immer")
)

@Composable
fun InviteScreen(user: SessionUser, guest: Boolean, repo: AuthRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    var info by remember { mutableStateOf<AuthRepository.ReferralInfo?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(user.uid, guest) {
        if (!guest) runCatching { repo.loadReferral(user.uid, user.displayName) }.onSuccess { info = it }.onFailure { error = it.message }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Header("Freunde einladen · Invite", onBack)
        if (guest) { Text("Invite link পেতে sign in করো।", color = Muted); return@Column }
        error?.let { Text(it, color = Rose, fontSize = 12.sp) }
        val i = info ?: run { CircularProgressIndicator(color = Gold); return@Column }
        val link = "$SITE/index.html?ref=${i.code}"
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Surface), shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Dein Code", color = Muted, fontSize = 11.sp)
                Text(i.code, color = Gold, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                Text(link, color = MainText, fontSize = 12.sp)
                Button(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, "Lerne Deutsch mit mir auf Deutsch Lernen! $link")
                        context.startActivity(Intent.createChooser(send, "Einladen").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    },
                    modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)
                ) { Text("Link teilen", fontWeight = FontWeight.Bold) }
            }
        }
        Text("👥 ${i.count} eingeladen · ⚡ ${i.count * 200} XP durch Referrals", color = Teal, fontSize = 13.sp)
        Text("Belohnungen", color = Gold, fontWeight = FontWeight.Bold)
        TIERS.forEach { t ->
            val ok = i.count >= t.count
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(if (ok) "✅" else t.icon, fontSize = 20.sp, modifier = Modifier.width(34.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.title, color = if (ok) Teal else MainText, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(t.reward, color = Muted, fontSize = 12.sp)
                }
            }
        }
        TIERS.firstOrNull { i.count < it.count }?.let { LinearProgressIndicator(progress = { (i.count.toFloat() / it.count).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth(), color = Gold) }
        if (i.activity.isNotEmpty()) {
            Text("Zuletzt beigetreten", color = Gold, fontWeight = FontWeight.Bold)
            i.activity.forEach { Text("• $it", color = MainText, fontSize = 13.sp) }
        }
        Text("Belohnungen werden vom Server vergeben, sobald sich jemand mit deinem Link registriert.", color = Muted, fontSize = 11.sp)
    }
}

// ───────────────────────── Community ─────────────────────────

@Composable
fun CommunityScreen(user: SessionUser, guest: Boolean, repo: AuthRepository, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var posts by remember { mutableStateOf<List<AuthRepository.CommunityPost>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var text by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    val fmt = remember { SimpleDateFormat("d. MMM HH:mm", Locale.GERMANY) }
    suspend fun reload() {
        runCatching { repo.loadCommunityPosts() }.onSuccess { posts = it; status = null }.onFailure { status = it.message }
        loading = false
    }
    LaunchedEffect(Unit) { reload() }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Header("Community", onBack)
        status?.let { Text(it, color = Rose, fontSize = 12.sp) }
        if (!guest) {
            OutlinedTextField(text, { text = it.take(500) }, modifier = Modifier.fillMaxWidth(), label = { Text("Schreib etwas auf Deutsch…") }, colors = fieldColors(), maxLines = 4)
            Button(
                onClick = {
                    val t = text.trim(); if (t.isEmpty()) return@Button
                    scope.launch {
                        runCatching { repo.createCommunityPost(user.uid, user.displayName, t) }
                            .onSuccess { text = ""; reload() }.onFailure { status = "Post হয়নি: ${it.message}" }
                    }
                },
                enabled = text.isNotBlank(), modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)
            ) { Text("Posten", fontWeight = FontWeight.Bold) }
        } else Text("Post করতে sign in করো।", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        if (loading) CircularProgressIndicator(color = Gold)
        else if (posts.isEmpty()) Text("Noch keine Beiträge.", color = Muted)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(posts, key = { it.id }) { p ->
                val liked = user.uid in p.likes
                Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = CardSurface), shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.name, color = Gold, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            if (p.createdAt > 0) Text(fmt.format(Date(p.createdAt)), color = Muted, fontSize = 10.sp)
                        }
                        Text(p.text, color = MainText, fontSize = 14.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                enabled = !guest,
                                onClick = { scope.launch { runCatching { repo.toggleCommunityLike(p.id, user.uid, liked) }.onSuccess { reload() }.onFailure { status = it.message } } }
                            ) { Text((if (liked) "❤️ " else "🤍 ") + p.likes.size, fontSize = 13.sp) }
                            if (p.uid == user.uid) TextButton(onClick = { scope.launch { runCatching { repo.deleteCommunityPost(p.id) }.onSuccess { reload() }.onFailure { status = it.message } } }) {
                                Text("Löschen", color = Rose, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ───────────────────────── Pricing ─────────────────────────
// Payment happens on the website (bKash / card). The app only shows the plans and opens the site — no in-app billing.

private data class Plan(val name: String, val price: String, val period: String, val feats: List<String>, val key: String?)

private val PLANS = listOf(
    Plan("Free", "৳0", "", listOf("Login & Dashboard", "Rangliste", "A1 Prüfung"), null),
    Plan("Monthly", "৳299", "/ Monat", listOf("Alle Quiz A1–C2", "Alle Grammatik", "Lernreise komplett", "Schreiben (AI) unbegrenzt", "Community", "Zertifikate"), "monthly"),
    Plan("6 Months", "৳999", "/ 6 Monate", listOf("Alles aus Monthly", "Priority Support", "Special Badge"), "sixmonths"),
    Plan("1 Year", "৳1999", "/ Jahr", listOf("Alles aus Monthly", "Priority Support", "Gold Badge", "Alle Zertifikate gratis"), "yearly")
)

@Composable
fun PricingScreen(user: SessionUser, guest: Boolean, repo: AuthRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    var pro by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(user.uid, guest) { pro = if (guest) false else runCatching { repo.hasProAccess(user.uid) }.getOrDefault(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Header("Pläne · Pricing", onBack)
        Text(if (pro == true) "✅ Du hast Pro-Zugang." else "Aktuell: Free", color = if (pro == true) Teal else MainText, fontWeight = FontWeight.SemiBold)
        PLANS.forEach { p ->
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = CardSurface), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(p.name, color = Gold, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                        Text(p.price, color = MainText, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
                        Text(" ${p.period}", color = Muted, fontSize = 11.sp)
                    }
                    p.feats.forEach { Text("✅ $it", color = MainText, fontSize = 12.sp) }
                    if (p.key != null && pro != true) Button(
                        onClick = { openUrl(context, "$SITE/bkash-payment.html?plan=${p.key}") },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp), colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)
                    ) { Text("Auf der Website bezahlen", fontWeight = FontWeight.Bold) }
                }
            }
        }
        OutlinedButton(onClick = { openUrl(context, "$SITE/pricing.html") }, modifier = Modifier.fillMaxWidth()) { Text("Alle Details auf der Website") }
        Text("Die Zahlung läuft über die Website (bKash). Nach der Freischaltung gilt Pro automatisch auch in der App.", color = Muted, fontSize = 11.sp)
    }
}
