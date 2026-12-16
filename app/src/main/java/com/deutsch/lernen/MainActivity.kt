package com.deutsch.lernen

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import kotlinx.coroutines.launch

internal val Bg = Color(0xFF04080F)
internal val Surface = Color(0xFF080E1A)
internal val CardSurface = Color(0xFF0C1322)
internal val Gold = Color(0xFFF5C842)
internal val Teal = Color(0xFF2DD4BF)
internal val MainText = Color(0xFFF0F4F8)
internal val Muted = Color(0xFF94A3B8)
internal val Rose = Color(0xFFFB7185)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { DeutschLernenApp() }
    }
}

@Composable
fun DeutschLernenApp() {
    val repo = remember { AuthRepository() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var user by remember { mutableStateOf<SessionUser?>(null) }
    var guest by remember { mutableStateOf(false) }
    var chatStart by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableStateOf("dashboard") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var mode by remember { mutableStateOf("login") }

    val googleOptions = remember {
        GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(context.getString(R.string.default_web_client_id))
            .requestEmail()
            .build()
    }
    val googleClient = remember { GoogleSignIn.getClient(context, googleOptions) }
    val googleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            try {
                val account = GoogleSignIn.getSignedInAccountFromIntent(result.data)
                    .getResult(ApiException::class.java)
                val token = account.idToken
                if (token.isNullOrBlank()) {
                    error = "Google sign-in token পাওয়া যায়নি। Firebase OAuth setup পরীক্ষা করুন।"
                } else {
                    scope.launch {
                        busy = true; error = null
                        try { user = repo.signInWithGoogleIdToken(token); page = "dashboard" }
                        catch (e: Exception) { error = e.message ?: "Google sign-in failed" }
                        finally { busy = false }
                    }
                }
            } catch (e: ApiException) {
                if (e.statusCode != 12501) error = "Google sign-in failed (code ${e.statusCode})"
            }
        }
    }

    LaunchedEffect(Unit) {
        AppLang.load(context)
        repo.currentUser?.let { existing ->
            runCatching { repo.loadSession(existing.uid) }.onSuccess { user = it }
        }
    }

    // Re-apply the saved reminder settings after sign-in (schedules only if notification permission is already granted)
    LaunchedEffect(user?.uid) {
        val uid = user?.uid ?: return@LaunchedEffect
        runCatching { repo.loadProfileData(uid) }.onSuccess { d ->
            val n = d["notifications"] as? Map<*, *>
            (d["language"] as? String)?.let { AppLang.set(context, it) }
            Reminders.apply(context, n?.get("daily") != false, n?.get("streak") != false)
        }
    }

    LaunchedEffect(user?.uid, user?.xp) {
        user?.let { Reminders.recordXp(context, it.uid, it.xp) }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        background = Bg, surface = Surface, primary = Gold,
        secondary = Teal, onBackground = MainText, onSurface = MainText
    )) {
        Surface(Modifier.fillMaxSize(), color = Bg) {
            when {
                user != null && page in MODULE_ROUTES -> ModuleHost(
                    route = page, user = user!!, guest = false, repo = repo, chatStart = chatStart,
                    onChat = { chatStart = it; page = "chat" },
                    onBack = {
                        // refresh XP / counters after practising
                        scope.launch { runCatching { repo.loadSession(user!!.uid) }.onSuccess { user = it } }
                        page = "dashboard"
                    }
                )
                guest && page in MODULE_ROUTES -> ModuleHost(
                    route = page, user = SessionUser("guest", "Gast / অতিথি", null, null), guest = true, repo = repo,
                    chatStart = null, onChat = { },
                    onBack = { page = "dashboard" }
                )
                user != null -> when (page) {
                    "profile" -> ProfileScreen(
                        user = user!!, repo = repo,
                        onBack = { page = "dashboard" },
                        onSaved = { user = repo.loadSession(user!!.uid) }
                    )
                    "settings" -> SettingsScreen(
                        user = user!!, repo = repo,
                        onBack = { page = "dashboard" },
                        onLogout = {
                            scope.launch { repo.signOut(); user = null; page = "dashboard" }
                        }
                    )
                    else -> Dashboard(
                        user = user!!,
                        onProfile = { page = "profile" },
                        onSettings = { page = "settings" },
                        onOpen = { page = it },
                        onLogout = { scope.launch { repo.signOut(); user = null } }
                    )
                }
                guest -> Dashboard(
                    SessionUser("guest", "Gast / অতিথি", null, null),
                    guestMode = true,
                    onProfile = { guest = false },
                    onSettings = { guest = false },
                    onOpen = { page = it },
                    onLogout = { guest = false }
                )
                else -> AuthScreen(
                    mode = mode, busy = busy, error = error, message = message,
                    onMode = { mode = it; error = null; message = null },
                    onGuest = { guest = true },
                    onGoogle = { error = null; googleLauncher.launch(googleClient.signInIntent) },
                    onSubmit = { name, email, password ->
                        scope.launch {
                            busy = true; error = null; message = null
                            try {
                                user = if (mode == "register") repo.register(name, email, password)
                                else repo.signIn(email, password)
                            } catch (e: Exception) { error = e.message ?: "Authentication failed" }
                            finally { busy = false }
                        }
                    },
                    onReset = { email ->
                        scope.launch {
                            busy = true; error = null; message = null
                            try { repo.sendPasswordReset(email); message = "Password reset email sent." }
                            catch (e: Exception) { error = e.message ?: "Could not send reset email." }
                            finally { busy = false }
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun AuthScreen(
    mode: String, busy: Boolean, error: String?, message: String?,
    onMode: (String) -> Unit, onGuest: () -> Unit, onGoogle: () -> Unit,
    onSubmit: (String, String, String) -> Unit, onReset: (String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("DEUTSCH", color = Gold, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
        Text("Lernen", color = MainText, fontSize = 36.sp, fontWeight = FontWeight.ExtraBold)
        Text("Learn German. Build Fluency.", color = Muted, fontSize = 13.sp)
        Spacer(Modifier.height(28.dp))
        CardBox {
            Text(if (mode == "register") "Create account" else "Welcome back", fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Text("A1 → C2 · বাংলা ব্যাখ্যাসহ জার্মান শেখা", color = Muted, fontSize = 12.sp)
            Spacer(Modifier.height(12.dp))
            if (mode == "register") AuthField("Your name", name, { name = it })
            AuthField("Email address", email, { email = it })
            AuthPassword("Password", password, { password = it })
            if (mode == "register") AuthPassword("Confirm password", confirm, { confirm = it })
            if (error != null) Text(error, color = Rose, fontSize = 12.sp)
            if (message != null) Text(message, color = Teal, fontSize = 12.sp)
            Button(
                onClick = {
                    when {
                        email.isBlank() || password.isBlank() -> onSubmit("", "", "")
                        mode == "register" && name.isBlank() -> onSubmit("", "", "")
                        mode == "register" && password.length < 8 -> onSubmit("", "", "")
                        mode == "register" && password != confirm -> onSubmit("", "", "")
                        else -> onSubmit(name, email, password)
                    }
                },
                enabled = !busy, modifier = Modifier.fillMaxWidth().height(50.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg),
                shape = RoundedCornerShape(14.dp)
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = Bg, strokeWidth = 2.dp)
                else Text(if (mode == "register") "Create account" else "Sign in", fontWeight = FontWeight.Bold)
            }
            if (mode == "login") TextButton(onClick = { onReset(email) }, modifier = Modifier.align(Alignment.End)) {
                Text("Forgot password?", color = Teal)
            }
            HorizontalDivider(color = Color.White.copy(alpha = .08f))
            OutlinedButton(onClick = onGoogle, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.AccountCircle, null)
                Spacer(Modifier.width(8.dp))
                Text("Continue with Google")
            }
            OutlinedButton(onClick = onGuest, modifier = Modifier.fillMaxWidth()) {
                Text("Continue as guest")
            }
            TextButton(onClick = { onMode(if (mode == "login") "register" else "login") }) {
                Text(if (mode == "login") "New here? Create an account" else "Already registered? Sign in", color = Gold)
            }
        }
        Text("Guest mode is read-only. Progress sync requires an account.", color = Muted, fontSize = 11.sp)
    }
}

@Composable private fun AuthField(label: String, value: String, onValue: (String) -> Unit) {
    OutlinedTextField(value, onValue, label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
        singleLine = true, colors = fieldColors())
}
@Composable private fun AuthPassword(label: String, value: String, onValue: (String) -> Unit) {
    OutlinedTextField(value, onValue, label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
        singleLine = true, visualTransformation = PasswordVisualTransformation(), colors = fieldColors())
}
@Composable internal fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Gold, unfocusedBorderColor = Color.White.copy(alpha = .14f),
    focusedLabelColor = Gold, unfocusedLabelColor = Muted, cursorColor = Gold
)
@Composable internal fun CardBox(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Surface),
        shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

private val MODULE_ROUTES = setOf(
    "vocabulary", "quiz", "aussprache", "rangliste", "grammar", "hoeren", "lesen", "sprechen", "lernreise", "schreiben", "pruefung", "freunde", "chat", "themen", "lektionen", "zungenbrecher", "challenge", "invite", "community", "pricing"
)

@Composable
private fun ModuleHost(
    route: String, user: SessionUser, guest: Boolean, repo: AuthRepository, chatStart: String?,
    onChat: (String) -> Unit, onBack: () -> Unit
) {
    when (route) {
        "vocabulary" -> VocabularyScreen(user, guest, repo, onBack)
        "quiz" -> QuizScreen(user, guest, repo, onBack)
        "aussprache" -> AussprachScreen(onBack)
        "rangliste" -> LeaderboardScreen(user, guest, repo, onBack)
        "grammar" -> GrammarScreen(user, guest, repo, onBack)
        "hoeren" -> ListeningScreen(user, guest, repo, onBack)
        "lesen" -> ReadingScreen(user, guest, repo, onBack)
        "sprechen" -> SpeakingScreen(user, guest, repo, onBack)
        "lernreise" -> JourneyScreen(user, guest, repo, onBack)
        "schreiben" -> WritingScreen(user, guest, repo, onBack)
        "pruefung" -> ExamScreen(user, guest, repo, onBack)
        "themen" -> SpeakingTopicsScreen(user, guest, repo, onBack)
        "lektionen" -> PronunciationLessonsScreen(user, guest, repo, onBack)
        "zungenbrecher" -> TwistersScreen(user, guest, repo, onBack)
        "challenge" -> DailyChallengeScreen(user, onBack)
        "invite" -> InviteScreen(user, guest, repo, onBack)
        "community" -> CommunityScreen(user, guest, repo, onBack)
        "pricing" -> PricingScreen(user, guest, repo, onBack)
        "freunde" -> FriendsScreen(user, guest, repo, onBack, onOpenChat = onChat)
        "chat" -> ChatScreen(user, guest, repo, chatStart, onBack)
        else -> onBack()
    }
}

@Composable
private fun Dashboard(
    user: SessionUser, guestMode: Boolean = false,
    onProfile: () -> Unit, onSettings: () -> Unit, onOpen: (String) -> Unit, onLogout: () -> Unit
) {
    // title, subtitle, route (null = still being ported)
    val modules = listOf(
        Triple("Vokabeln", "A1–C2 · 10 400 Wörter", "vocabulary"),
        Triple("Vokabelquiz", "6 000 Fragen · Stufen", "quiz"),
        Triple("Grammatik", "44 Themen · Practice", "grammar"),
        Triple("Hören", "118 Clips", "hoeren"),
        Triple("Lesen", "Reading", "lesen"),
        Triple("Sprechen", "Tasks · Shadowing", "sprechen"),
        Triple("Sprechthemen", "45 Themen · Dialoge", "themen"),
        Triple("Aussprache-Lektionen", "12 Lektionen", "lektionen"),
        Triple("Zungenbrecher", "12 Twister", "zungenbrecher"),
        Triple("Daily Challenge", "Heutige Aufgabe", "challenge"),
        Triple("Community", "Beiträge", "community"),
        Triple("Einladen", "Referral · Rewards", "invite"),
        Triple("Pläne", "Pro · Preise", "pricing"),
        Triple("Aussprache", "IPA + উচ্চারণ", "aussprache"),
        Triple("Schreiben", "Writing Lab (AI)", "schreiben"),
        Triple("Lernreise", "Learning journey", "lernreise"),
        Triple("Prüfung", "Exam preparation", "pruefung"),
        Triple("Rangliste", "Leaderboard", "rangliste"),
        Triple("Freunde", "বন্ধু · Requests", "freunde"),
        Triple("Chat", "Live messages", "chat")
    )
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("DEUTSCH LERNEN", color = Gold, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, fontSize = 12.sp)
                Text("Hallo, ${user.displayName.substringBefore(" ")}", color = MainText, fontSize = 25.sp, fontWeight = FontWeight.Bold)
            }
            IconButton(onClick = onLogout) { Icon(Icons.Default.Logout, contentDescription = "Sign out", tint = Muted) }
        }
        Spacer(Modifier.height(14.dp))
        DashboardBannerCarousel(onOpen = onOpen)
        Spacer(Modifier.height(14.dp))
        CardBox {
            Text(if (guestMode) "Guest learning" else "Dein Lernfortschritt", color = MainText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat("XP", user.xp.toString(), Gold)
                Stat("Streak", user.streak.toString(), Teal)
                Stat("Wörter", user.masteredWords.toString(), Color(0xFFA78BFA))
                Stat("Sessions", user.sessions.toString(), Color(0xFF38BDF8))
            }
            if (guestMode) Text("Sign in to save your learning progress.", color = Muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onProfile, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Person, null); Text(" Profile") }
            OutlinedButton(onClick = onSettings, modifier = Modifier.weight(1f)) { Icon(Icons.Default.Settings, null); Text(" Settings") }
        }
        Spacer(Modifier.height(22.dp))
        Text("Dein Lernbereich", color = MainText, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        modules.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { (title, subtitle, route) ->
                    Card(
                        onClick = { if (route != null) onOpen(route) },
                        enabled = route != null,
                        modifier = Modifier.weight(1f).padding(bottom = 12.dp),
                        colors = CardDefaults.cardColors(containerColor = CardSurface, disabledContainerColor = CardSurface.copy(alpha = .55f)),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Text(title, color = if (route != null) Gold else Muted, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(5.dp))
                            Text(subtitle, color = Muted, fontSize = 11.sp)
                            Spacer(Modifier.height(8.dp))
                            Text(if (route != null) "Öffnen →" else "Bald verfügbar", color = if (route != null) Teal else Muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        Text("Mehr Module folgen bald.", color = Muted, fontSize = 10.sp)
    }
}


@Composable
private fun ProfileScreen(user: SessionUser, repo: AuthRepository, onBack: () -> Unit, onSaved: suspend () -> Unit) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf(user.displayName) }
    var phone by remember { mutableStateOf("") }
    var dob by remember { mutableStateOf("") }
    var gender by remember { mutableStateOf("") }
    var city by remember { mutableStateOf("") }
    var country by remember { mutableStateOf("") }
    var goal by remember { mutableStateOf("") }
    var bio by remember { mutableStateOf("") }
    var occupation by remember { mutableStateOf("") }
    var facebook by remember { mutableStateOf("") }
    var youtube by remember { mutableStateOf("") }
    var instagram by remember { mutableStateOf("") }
    var github by remember { mutableStateOf("") }
    var telegram by remember { mutableStateOf("") }

    LaunchedEffect(user.uid) {
        val d = repo.loadProfileData(user.uid)
        phone = d["phone"] as? String ?: ""
        dob = d["dob"] as? String ?: ""
        gender = d["gender"] as? String ?: ""
        city = d["city"] as? String ?: ""
        country = d["country"] as? String ?: ""
        goal = d["goal"] as? String ?: ""
        bio = d["bio"] as? String ?: ""
        occupation = d["occupation"] as? String ?: ""
        val social = d["social"] as? Map<*, *> ?: emptyMap<Any,Any>()
        facebook = social["facebook"] as? String ?: ""
        youtube = social["youtube"] as? String ?: ""
        instagram = social["instagram"] as? String ?: ""
        github = social["github"] as? String ?: ""
        telegram = social["telegram"] as? String ?: ""
        loading = false
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Header("Mein Profil", onBack)
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold)
        Text("Account", color = Gold, fontWeight = FontWeight.Bold)
        Text(user.email ?: "", color = Muted, fontSize = 12.sp)
        ProfileField("Display name", name, { name = it })
        ProfileField("Phone", phone, { phone = it })
        ProfileField("Date of birth (YYYY-MM-DD)", dob, { dob = it })
        ProfileField("Gender", gender, { gender = it })
        ProfileField("City", city, { city = it })
        ProfileField("Country", country, { country = it })
        ProfileField("Learning goal", goal, { goal = it })
        ProfileField("Occupation / Study", occupation, { occupation = it })
        OutlinedTextField(bio, { bio = it }, label = { Text("Bio") }, modifier = Modifier.fillMaxWidth(),
            minLines = 3, colors = fieldColors())
        Spacer(Modifier.height(8.dp))
        Text("Social links", color = Gold, fontWeight = FontWeight.Bold)
        ProfileField("Facebook URL", facebook, { facebook = it })
        ProfileField("YouTube URL", youtube, { youtube = it })
        ProfileField("Instagram URL", instagram, { instagram = it })
        ProfileField("GitHub URL", github, { github = it })
        ProfileField("Telegram URL", telegram, { telegram = it })
        Text("XP: ${user.xp}  ·  Streak: ${user.streak}  ·  Mastered words: ${user.masteredWords}", color = Muted, fontSize = 12.sp)
        status?.let { Text(it, color = Teal, fontSize = 12.sp) }
        Button(onClick = {
            scope.launch {
                saving = true; status = null
                try {
                    repo.saveProfile(user.uid, mapOf(
                        "displayName" to name.trim(), "phone" to phone.trim(), "dob" to dob.trim(),
                        "gender" to gender.trim(), "city" to city.trim(), "country" to country.trim(),
                        "goal" to goal.trim(), "bio" to bio.trim(), "occupation" to occupation.trim(),
                        "social" to mapOf("facebook" to facebook.trim(), "youtube" to youtube.trim(),
                            "instagram" to instagram.trim(), "github" to github.trim(), "telegram" to telegram.trim())
                    ))
                    status = "Profile saved successfully."
                    onSaved()
                } catch (e: Exception) { status = e.message ?: "Could not save profile." }
                finally { saving = false }
            }
        }, enabled = !saving && !loading && name.isNotBlank(), modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Gold, contentColor = Bg)) {
            if (saving) CircularProgressIndicator(Modifier.size(18.dp), color = Bg) else Text("Save profile")
        }
    }
}

@Composable
private fun SettingsScreen(user: SessionUser, repo: AuthRepository, onBack: () -> Unit, onLogout: () -> Unit) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var daily by remember { mutableStateOf(true) }
    var streak by remember { mutableStateOf(true) }
    var language by remember { mutableStateOf("en") }
    var plan by remember { mutableStateOf("free") }
    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val googleOnly = remember { repo.isGoogleOnly() }
    val settingsContext = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted && (daily || streak)) status = "Notification permission দেওয়া হয়নি — phone Settings থেকে চালু করো।"
        Reminders.apply(settingsContext, daily, streak)
    }
    fun applyReminders() {
        if ((daily || streak) && !Reminders.hasPermission(settingsContext) && android.os.Build.VERSION.SDK_INT >= 33) {
            permissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } else Reminders.apply(settingsContext, daily, streak)
    }

    LaunchedEffect(user.uid) {
        val d = repo.loadProfileData(user.uid)
        val notifications = d["notifications"] as? Map<*, *> ?: emptyMap<Any,Any>()
        daily = notifications["daily"] != false
        streak = notifications["streak"] != false
        language = d["language"] as? String ?: "en"
        plan = d["plan"] as? String ?: "free"
        loading = false
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Header("Einstellungen", onBack)
        Text("Account", color = Gold, fontWeight = FontWeight.Bold)
        Text(user.displayName, color = MainText, fontWeight = FontWeight.SemiBold)
        Text(user.email ?: "", color = Muted, fontSize = 12.sp)
        Spacer(Modifier.height(14.dp))
        Text("Subscription", color = Gold, fontWeight = FontWeight.Bold)
        Text(if (plan == "free") "FREE plan" else "PRO · $plan", color = MainText)
        Text("Plan status is managed by the website/payment backend.", color = Muted, fontSize = 11.sp)
        Spacer(Modifier.height(16.dp))
        Text("App language", color = Gold, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("en" to "English", "bn" to "বাংলা", "de" to "Deutsch").forEach { item ->
                FilterChip(selected = language == item.first, onClick = {
                    language = item.first
                    AppLang.set(settingsContext, item.first)
                    scope.launch {
                        runCatching { repo.saveProfile(user.uid, mapOf("language" to language)) }
                            .onFailure { status = it.message }
                    }
                }, label = { Text(item.second) })
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("Notifications", color = Gold, fontWeight = FontWeight.Bold)
        SettingSwitch("Daily reminder", daily, { value ->
            daily = value
            applyReminders()
            scope.launch { runCatching { repo.saveNotifications(user.uid, daily, streak) }.onFailure { status = it.message } }
        })
        SettingSwitch("Streak alert", streak, { value ->
            streak = value
            applyReminders()
            scope.launch { runCatching { repo.saveNotifications(user.uid, daily, streak) }.onFailure { status = it.message } }
        })
        Spacer(Modifier.height(12.dp))
        Text("Password", color = Gold, fontWeight = FontWeight.Bold)
        if (googleOnly) {
            Text("This account uses Google sign-in. Password changes are managed by Google.", color = Muted, fontSize = 12.sp)
        } else {
            AuthPassword("Current password", currentPassword, { currentPassword = it })
            AuthPassword("New password (minimum 8 characters)", newPassword, { newPassword = it })
            Button(onClick = {
                scope.launch {
                    status = null
                    if (currentPassword.isBlank() || newPassword.length < 8) {
                        status = "Enter current password and a new password of at least 8 characters."
                    } else {
                        saving = true
                        try {
                            repo.changePassword(currentPassword, newPassword)
                            currentPassword = ""; newPassword = ""; status = "Password changed."
                        } catch (e: Exception) { status = e.message ?: "Password change failed." }
                        finally { saving = false }
                    }
                }
            }, enabled = !saving) { Text(if (saving) "Saving…" else "Change password") }
        }
        status?.let { Text(it, color = Teal, fontSize = 12.sp) }
        Spacer(Modifier.height(20.dp))
        OutlinedButton(onClick = onLogout, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Logout, null); Text("  Log out")
        }
    }
}

@Composable internal fun Header(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back", tint = Gold) }
        Text(title, color = MainText, fontSize = 22.sp, fontWeight = FontWeight.Bold)
    }
    Spacer(Modifier.height(12.dp))
}
@Composable private fun ProfileField(label: String, value: String, onValue: (String) -> Unit) {
    OutlinedTextField(value, onValue, label = { Text(label) }, modifier = Modifier.fillMaxWidth(),
        singleLine = true, colors = fieldColors())
}
@Composable private fun SettingSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = MainText)
        Switch(checked = checked, onCheckedChange = onChange, colors = SwitchDefaults.colors(checkedThumbColor = Bg, checkedTrackColor = Teal))
    }
}
@Composable private fun Stat(label: String, value: String, color: Color) {
    Column {
        Text(value, color = color, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Muted, fontSize = 10.sp)
    }
}
