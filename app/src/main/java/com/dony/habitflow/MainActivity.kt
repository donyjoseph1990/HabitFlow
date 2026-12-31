package com.dony.habitflow

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.dony.habitflow.data.*
import com.dony.habitflow.sync.*
import com.dony.habitflow.ui.UpdateDialog
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private var resumeTick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ReminderManager.ensureChannel(this)
        setContent { HabitFlowApp(resumeTick) }
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
    }
}

private fun accentColor(accent: String): Color = when (accent) {
    "indigo" -> Color(0xFF5B6EE1)
    "sage" -> Color(0xFF4F8A6B)
    else -> Color(0xFF0F9D8A)
}

private fun hashPass(s: String): String = s.hashCode().toString()

private fun parseTime(str: String, fh: Int, fm: Int): Pair<Int, Int> {
    val parts = str.trim().split(":")
    if (parts.size != 2) return fh to fm
    val h = parts[0].toIntOrNull()?.coerceIn(0, 23) ?: fh
    val m = parts[1].toIntOrNull()?.coerceIn(0, 59) ?: fm
    return h to m
}

@Composable
fun HabitFlowApp(resumeTick: Int) {
    val context = LocalContext.current
    val main = remember { Handler(Looper.getMainLooper()) }
    val exec = remember { Executors.newSingleThreadExecutor() }

    var state by remember { mutableStateOf(HabitStore.load(context)) }
    var tab by remember { mutableIntStateOf(0) }
    var showQuickAdd by remember { mutableStateOf(false) }
    var showAddHabit by remember { mutableStateOf<Boolean?>(null) }
    var showAddSaving by remember { mutableStateOf(false) }
    var showEditGoal by remember { mutableStateOf(false) }
    var showEditSkill by remember { mutableStateOf(false) }
    var showEditProfile by remember { mutableStateOf(false) }
    var showAuth by remember { mutableStateOf(false) }
    var resetHabit by remember { mutableStateOf<HabitItem?>(null) }

    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var showUpdate by remember { mutableStateOf(false) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateStatus by remember { mutableStateOf("v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})") }
    var dlBusy by remember { mutableStateOf(false) }
    var dlBytes by remember { mutableLongStateOf(0L) }
    var dlTotal by remember { mutableLongStateOf(0L) }
    var dlErr by remember { mutableStateOf<String?>(null) }
    var dlFile by remember { mutableStateOf<File?>(null) }
    var needsPerm by remember { mutableStateOf(false) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) ReminderManager.syncAll(context, state.reminders)
        Toast.makeText(context, if (granted) "Reminders enabled!" else "Permission denied", Toast.LENGTH_SHORT).show()
    }

    fun persist(next: AppState) {
        state = next
        HabitStore.save(context, next)
        ReminderManager.syncAll(context, next.reminders)
    }

    fun checkUpdate(manual: Boolean) {
        if (checkingUpdate) return
        checkingUpdate = true
        if (manual) updateStatus = "Checking for updates..."
        exec.execute {
            val res = UpdateManager.checkForUpdate()
            main.post {
                checkingUpdate = false
                when {
                    res.update != null -> {
                        updateInfo = res.update; dlErr = null; dlFile = null; needsPerm = false
                        updateStatus = "Update v${res.update.versionName} available"
                        showUpdate = true
                    }
                    res.upToDate -> {
                        updateStatus = "Up to date · v${BuildConfig.VERSION_NAME}"
                        if (manual) Toast.makeText(context, updateStatus, Toast.LENGTH_SHORT).show()
                    }
                    else -> {
                        updateStatus = if (manual) (res.error ?: "Update check failed") else "v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})"
                        if (manual) Toast.makeText(context, updateStatus, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    fun startDownload() {
        val info = updateInfo ?: return
        dlBusy = true; dlErr = null; dlBytes = 0L; dlTotal = 0L
        exec.execute {
            val res = UpdateManager.downloadApk(context, info) { b, t ->
                main.post { dlBytes = b; dlTotal = t }
            }
            main.post {
                dlBusy = false
                if (res.file != null) {
                    dlFile = res.file
                    if (UpdateManager.canInstall(context)) {
                        needsPerm = false
                        UpdateManager.installApk(context, res.file)
                    } else needsPerm = true
                } else dlErr = res.error ?: "Download failed"
            }
        }
    }

    LaunchedEffect(Unit) {
        ReminderManager.syncAll(context, state.reminders)
        checkUpdate(manual = false)
    }

    LaunchedEffect(resumeTick) {
        if (resumeTick > 0) state = HabitStore.load(context)
    }

    DisposableEffect(Unit) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                main.post { checkUpdate(manual = false) }
            }
        }
        runCatching {
            cm.registerNetworkCallback(
                NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),
                cb
            )
        }
        onDispose { runCatching { cm.unregisterNetworkCallback(cb) } }
    }

    val isDark = when (state.themeMode) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val primary = accentColor(state.accent)
    val colors = if (isDark) {
        darkColorScheme(
            primary = primary, background = Color(0xFF121417),
            surface = Color(0xFF1A1D22), surfaceVariant = Color(0xFF242830),
            onPrimary = Color.White, onBackground = Color(0xFFF2F4F7), onSurface = Color(0xFFF2F4F7)
        )
    } else {
        lightColorScheme(
            primary = primary, background = Color(0xFFF7F8FA),
            surface = Color.White, surfaceVariant = Color(0xFFEEF1F4),
            onPrimary = Color.White, onBackground = Color(0xFF14181F), onSurface = Color(0xFF14181F)
        )
    }

    MaterialTheme(colorScheme = colors) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Icon(Icons.Default.Home, "Home") }, label = { Text("Home", fontSize = 11.sp) })
                    NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Default.Star, "Goals") }, label = { Text("Goals", fontSize = 11.sp) })
                    FloatingActionButton(
                        onClick = { showQuickAdd = true }, shape = CircleShape,
                        containerColor = MaterialTheme.colorScheme.primary, contentColor = Color.White,
                        modifier = Modifier.size(48.dp)
                    ) { Icon(Icons.Default.Add, "Add") }
                    NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Icon(Icons.Default.DateRange, "Summary") }, label = { Text("Summary", fontSize = 11.sp) })
                    NavigationBarItem(selected = tab == 3, onClick = { tab = 3 }, icon = { Icon(Icons.Default.Person, "Profile") }, label = { Text("Profile", fontSize = 11.sp) })
                }
            }
        ) { pad ->
            Box(Modifier.fillMaxSize().padding(pad)) {
                when (tab) {
                    0 -> HomeScreen(state, { persist(it) }, { showAddHabit = false }, { showAddHabit = true }, { tab = 1 })
                    1 -> GoalsScreen(state, { persist(it) }, { showAddSaving = true }, { showEditGoal = true }, { showEditSkill = true }, { showAddHabit = true }, { resetHabit = it })
                    2 -> SummaryScreen(state)
                    else -> ProfileScreen(
                        state, updateStatus, { persist(it) }, { showEditProfile = true }, { showAuth = true },
                        onAllowNotif = {
                            if (Build.VERSION.SDK_INT >= 33) {
                                val ok = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                                if (!ok) notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                else Toast.makeText(context, "Notifications already allowed", Toast.LENGTH_SHORT).show()
                            } else Toast.makeText(context, "Notifications enabled", Toast.LENGTH_SHORT).show()
                        },
                        onCheckUpdate = { checkUpdate(manual = true) }
                    )
                }
            }
        }

        if (showQuickAdd) {
            AlertDialog(
                onDismissRequest = { showQuickAdd = false },
                title = { Text("Quick Add", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { showQuickAdd = false; showAddHabit = false }, modifier = Modifier.fillMaxWidth()) { Text("Add Good Habit (Build)") }
                        OutlinedButton(onClick = { showQuickAdd = false; showAddHabit = true }, modifier = Modifier.fillMaxWidth()) { Text("Quit Bad Habit (Avoid)") }
                        OutlinedButton(onClick = { showQuickAdd = false; showAddSaving = true }, modifier = Modifier.fillMaxWidth()) { Text("Add Saving Amount") }
                    }
                },
                confirmButton = { TextButton(onClick = { showQuickAdd = false }) { Text("Close") } }
            )
        }

        showAddHabit?.let { isBad ->
            var title by remember { mutableStateOf("") }
            var target by remember { mutableStateOf(if (isBad) "Stay clean" else "Daily") }
            AlertDialog(
                onDismissRequest = { showAddHabit = null },
                title = { Text(if (isBad) "Quit Bad Habit" else "Add Good Habit", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text(if (isBad) "e.g., No Junk Food" else "e.g., Read 20 pages") }, singleLine = true)
                        if (!isBad) OutlinedTextField(value = target, onValueChange = { target = it }, label = { Text("Daily target") }, singleLine = true)
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        if (title.isNotBlank()) {
                            persist(state.copy(habits = state.habits + HabitItem((if (isBad) "b_" else "h_") + System.currentTimeMillis(), title.trim(), isBad, target.ifBlank { "Daily" }, todayIso())))
                            showAddHabit = null
                        }
                    }) { Text("Save") }
                },
                dismissButton = { TextButton(onClick = { showAddHabit = null }) { Text("Cancel") } }
            )
        }

        if (showAddSaving) {
            var amt by remember { mutableStateOf("") }
            var note by remember { mutableStateOf("Daily saving") }
            AlertDialog(
                onDismissRequest = { showAddSaving = false },
                title = { Text("Add Saving (${state.currency})", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = amt, onValueChange = { amt = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Amount") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                        OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Note") }, singleLine = true)
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        val v = amt.toDoubleOrNull() ?: 0.0
                        if (v > 0) {
                            val today = todayIso()
                            val cur = state.logs[today] ?: DayLog()
                            persist(state.copy(
                                savings = state.savings + SavingEntry("s_${System.currentTimeMillis()}", v, note.ifBlank { "Saved" }, today),
                                logs = state.logs + (today to cur.copy(savedAmount = cur.savedAmount + v, doneIds = cur.doneIds + "h_savings"))
                            ))
                            showAddSaving = false
                        }
                    }) { Text("Add") }
                },
                dismissButton = { TextButton(onClick = { showAddSaving = false }) { Text("Cancel") } }
            )
        }

        if (showEditGoal) {
            var goal by remember { mutableStateOf(state.savingsGoal.toInt().toString()) }
            AlertDialog(
                onDismissRequest = { showEditGoal = false },
                title = { Text("Savings Target") },
                text = { OutlinedTextField(value = goal, onValueChange = { goal = it.filter(Char::isDigit) }, label = { Text("Goal (${state.currency})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)) },
                confirmButton = { Button(onClick = { goal.toDoubleOrNull()?.takeIf { it > 0 }?.let { persist(state.copy(savingsGoal = it)) }; showEditGoal = false }) { Text("Save") } },
                dismissButton = { TextButton(onClick = { showEditGoal = false }) { Text("Cancel") } }
            )
        }

        if (showEditSkill) {
            var sName by remember { mutableStateOf(state.skillName) }
            var sGoal by remember { mutableStateOf(state.skillDailyGoalMin.toString()) }
            AlertDialog(
                onDismissRequest = { showEditSkill = false },
                title = { Text("Skill Goal") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = sName, onValueChange = { sName = it }, label = { Text("Skill name") }, singleLine = true)
                        OutlinedTextField(value = sGoal, onValueChange = { sGoal = it.filter(Char::isDigit) }, label = { Text("Daily minutes") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                    }
                },
                confirmButton = { Button(onClick = { persist(state.copy(skillName = sName.ifBlank { "New Skill" }, skillDailyGoalMin = (sGoal.toIntOrNull() ?: 30).coerceAtLeast(5))); showEditSkill = false }) { Text("Save") } },
                dismissButton = { TextButton(onClick = { showEditSkill = false }) { Text("Cancel") } }
            )
        }

        if (showEditProfile) {
            var name by remember { mutableStateOf(state.userName) }
            var email by remember { mutableStateOf(state.email) }
            var cur by remember { mutableStateOf(state.currency) }
            AlertDialog(
                onDismissRequest = { showEditProfile = false },
                title = { Text("Edit Profile", fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Display Name") }, singleLine = true)
                        OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email") }, singleLine = true)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("INR", "SAR", "AED", "USD").forEach { code ->
                                FilterChip(selected = cur == code, onClick = { cur = code }, label = { Text(code, fontSize = 11.sp) })
                            }
                        }
                    }
                },
                confirmButton = { Button(onClick = { persist(state.copy(userName = name.ifBlank { "Friend" }, email = email.trim(), currency = cur)); showEditProfile = false }) { Text("Save") } },
                dismissButton = { TextButton(onClick = { showEditProfile = false }) { Text("Cancel") } }
            )
        }

        if (showAuth) {
            var isLogin by remember { mutableStateOf(true) }
            var email by remember { mutableStateOf(state.email) }
            var pass by remember { mutableStateOf("") }
            var err by remember { mutableStateOf<String?>(null) }
            AlertDialog(
                onDismissRequest = { showAuth = false },
                title = { Text(if (!state.isGuest) "Account" else if (isLogin) "Login" else "Register", fontWeight = FontWeight.Bold) },
                text = {
                    if (!state.isGuest) Text("Signed in locally as ${state.email}. Cloud sync can be added next.")
                    else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email") }, singleLine = true)
                        OutlinedTextField(value = pass, onValueChange = { pass = it }, label = { Text("Password (6+ chars)") }, visualTransformation = PasswordVisualTransformation(), singleLine = true)
                        if (err != null) Text(err!!, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                        TextButton(onClick = { isLogin = !isLogin; err = null }) { Text(if (isLogin) "New here? Register" else "Already registered? Login") }
                    }
                },
                confirmButton = {
                    if (!state.isGuest) Button(onClick = { persist(state.copy(isGuest = true)); showAuth = false }) { Text("Sign Out") }
                    else Button(onClick = {
                        if (email.isBlank() || pass.length < 6) err = "Enter valid email & 6+ char password"
                        else if (isLogin && state.passwordHash.isNotBlank() && state.email == email.trim() && state.passwordHash != hashPass(pass)) err = "Wrong password"
                        else {
                            persist(state.copy(email = email.trim(), passwordHash = hashPass(pass), isGuest = false))
                            Toast.makeText(context, if (isLogin) "Logged in!" else "Registered!", Toast.LENGTH_SHORT).show()
                            showAuth = false
                        }
                    }) { Text(if (isLogin) "Login" else "Create") }
                },
                dismissButton = { TextButton(onClick = { showAuth = false }) { Text("Guest / Close") } }
            )
        }

        resetHabit?.let { item ->
            AlertDialog(
                onDismissRequest = { resetHabit = null },
                title = { Text("Reset Counter?") },
                text = { Text("Reset '${item.title}' to Day 0 and start fresh today?") },
                confirmButton = {
                    Button(onClick = {
                        val today = todayIso()
                        val cur = state.logs[today] ?: DayLog()
                        persist(state.copy(
                            habits = state.habits.map { if (it.id == item.id) it.copy(quitStart = today) else it },
                            logs = state.logs + (today to cur.copy(avoidedIds = cur.avoidedIds - item.id))
                        ))
                        resetHabit = null
                    }) { Text("Reset") }
                },
                dismissButton = { TextButton(onClick = { resetHabit = null }) { Text("Cancel") } }
            )
        }

        if (showUpdate && updateInfo != null) {
            UpdateDialog(
                updateInfo!!, dlBusy, dlBytes, dlTotal, dlFile, needsPerm, dlErr,
                onDownload = ::startDownload,
                onInstall = {
                    val f = dlFile
                    if (f != null && UpdateManager.canInstall(context)) { needsPerm = false; UpdateManager.installApk(context, f) }
                    else needsPerm = true
                },
                onSettings = { UpdateManager.openUnknownSourcesSettings(context) },
                onDismiss = { showUpdate = false }
            )
        }
    }
}

private fun habitStreak(state: AppState, h: HabitItem): Int {
    var s = 0
    for (i in 0..364) {
        val log = state.logs[todayIso(-i)]
        val hit = if (h.isBad) log?.avoidedIds?.contains(h.id) == true else log?.doneIds?.contains(h.id) == true
        if (hit) s++ else if (i == 0) continue else break
    }
    return s
}

private fun overallStreak(state: AppState): Int {
    val goods = state.habits.filter { !it.isBad }
    if (goods.isEmpty()) return 0
    var s = 0
    for (i in 0..364) {
        val log = state.logs[todayIso(-i)]
        val done = goods.count { log?.doneIds?.contains(it.id) == true }
        if (done >= ((goods.size * 6) + 9) / 10) s++ else if (i == 0) continue else break
    }
    return s
}

@Composable
fun HomeScreen(state: AppState, onUpdate: (AppState) -> Unit, onAddGood: () -> Unit, onAddBad: () -> Unit, onJumpGoals: () -> Unit) {
    val today = todayIso()
    val log = state.logs[today] ?: DayLog()
    val goods = state.habits.filter { !it.isBad }
    val bads = state.habits.filter { it.isBad }
    val total = goods.size + bads.size
    val doneCnt = goods.count { it.id in log.doneIds } + bads.count { it.id in log.avoidedIds }
    val pct = if (total == 0) 0 else (doneCnt * 100) / total
    val hr = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val greet = if (hr < 12) "Good Morning" else if (hr < 17) "Good Afternoon" else "Good Evening"
    val dateLabel = SimpleDateFormat("EEE, MMM d, yyyy", Locale.US).format(Date())
    val sym = currencySymbol(state.currency)
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("$greet, ${state.userName.substringBefore(' ')}", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(dateLabel, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
            }
            Surface(shape = RoundedCornerShape(99.dp), color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
                Text("🔥 ${overallStreak(state)}d", modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp), fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }

        Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Box(Modifier.size(92.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawArc(track, 0f, 360f, false, style = Stroke(18f, cap = StrokeCap.Round))
                        drawArc(primary, -90f, 360f * (pct / 100f), false, style = Stroke(18f, cap = StrokeCap.Round))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("$pct%", fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                        Text("TODAY", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (pct == 100 && total > 0) "Perfect day!" else if (pct >= 60) "Strong momentum" else "Fresh start today", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text("$doneCnt of $total completed", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                    LinearProgressIndicator(progress = { pct / 100f }, modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)))
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            QuickTile("🌙", if (log.wakeHit || log.bedHit) "OK" else "Pending", "Sleep", Modifier.weight(1f), onJumpGoals)
            QuickTile("🏃", "${log.exerciseMin}m", "Exercise", Modifier.weight(1f), onJumpGoals)
            QuickTile("📚", "${log.skillMin}m", "Skill", Modifier.weight(1f), onJumpGoals)
            QuickTile("💰", "$sym${log.savedAmount.toInt()}", "Saved", Modifier.weight(1f), onJumpGoals)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("BUILD · GOOD HABITS", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            Text("+ Add", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = primary, modifier = Modifier.clickable { onAddGood() })
        }
        goods.forEach { h ->
            val checked = h.id in log.doneIds
            val st = habitStreak(state, h)
            HabitRowCard(h.title, h.target, if (st > 0) "${st}d" else "New", checked, false,
                onToggle = { onUpdate(state.copy(logs = state.logs + (today to log.copy(doneIds = if (checked) log.doneIds - h.id else log.doneIds + h.id)))) },
                onDelete = { onUpdate(state.copy(habits = state.habits.filterNot { it.id == h.id })) }
            )
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("AVOID · BAD HABITS", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            Text("+ Quit", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = primary, modifier = Modifier.clickable { onAddBad() })
        }
        bads.forEach { h ->
            val clean = h.id in log.avoidedIds
            val days = daysBetween(h.quitStart.ifBlank { today })
            HabitRowCard(h.title, if (clean) "Stayed clean today" else "Tap when clean", "Day $days", clean, true,
                onToggle = { onUpdate(state.copy(logs = state.logs + (today to log.copy(avoidedIds = if (clean) log.avoidedIds - h.id else log.avoidedIds + h.id)))) },
                onDelete = { onUpdate(state.copy(habits = state.habits.filterNot { it.id == h.id })) }
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun QuickTile(emoji: String, value: String, label: String, mod: Modifier, onClick: () -> Unit) {
    Card(mod.clickable { onClick() }, shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(emoji, fontSize = 16.sp)
            Text(value, fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
            Text(label, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
        }
    }
}

@Composable
private fun HabitRowCard(title: String, sub: String, badge: String, done: Boolean, isBad: Boolean, onToggle: () -> Unit, onDelete: () -> Unit) {
    val activeCol = if (isBad) Color(0xFF16A34A) else MaterialTheme.colorScheme.primary
    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(28.dp).clip(CircleShape)
                    .background(if (done) activeCol else MaterialTheme.colorScheme.surfaceVariant)
                    .border(1.5.dp, if (done) activeCol else Color.Gray.copy(alpha = 0.35f), CircleShape)
                    .clickable { onToggle() },
                contentAlignment = Alignment.Center
            ) { if (done) Icon(Icons.Default.Check, "Done", tint = Color.White, modifier = Modifier.size(16.dp)) }
            Column(Modifier.weight(1f).clickable { onToggle() }) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp, textDecoration = if (done && !isBad) TextDecoration.LineThrough else TextDecoration.None)
                Text(sub, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            }
            Surface(shape = RoundedCornerShape(8.dp), color = activeCol.copy(alpha = 0.14f)) {
                Text(badge, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = activeCol)
            }
            Icon(Icons.Default.Delete, "Delete", tint = Color.Gray.copy(alpha = 0.6f), modifier = Modifier.size(18.dp).clickable { onDelete() })
        }
    }
}

@Composable
fun GoalsScreen(state: AppState, onUpdate: (AppState) -> Unit, onCustomSaving: () -> Unit, onEditSavingsGoal: () -> Unit, onEditSkill: () -> Unit, onAddBad: () -> Unit, onRequestReset: (HabitItem) -> Unit) {
    val today = todayIso()
    val log = state.logs[today] ?: DayLog()
    val sym = currencySymbol(state.currency)
    var filter by remember { mutableStateOf("All") }
    var timerRunning by remember { mutableStateOf(false) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    var exType by remember { mutableStateOf(log.exerciseType.ifBlank { "Walking" }) }
    var exMinText by remember { mutableStateOf((if (log.exerciseMin > 0) log.exerciseMin else 30).toString()) }

    LaunchedEffect(timerRunning) { while (timerRunning) { delay(1000); elapsedSec++ } }

    fun addQuickSave(amount: Double) {
        val entry = SavingEntry("s_${System.currentTimeMillis()}", amount, "Quick Save", today)
        onUpdate(state.copy(savings = state.savings + entry, logs = state.logs + (today to log.copy(savedAmount = log.savedAmount + amount, doneIds = log.doneIds + "h_savings"))))
    }

    fun logSkill(mins: Int) {
        val newToday = log.skillMin + mins
        onUpdate(state.copy(skillTotalMin = state.skillTotalMin + mins, logs = state.logs + (today to log.copy(skillMin = newToday, doneIds = if (newToday >= state.skillDailyGoalMin) log.doneIds + "h_skill" else log.doneIds))))
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Goals", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("All", "Savings", "Skill", "Fitness", "Sleep", "Quit").forEach { f ->
                FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f) })
            }
        }

        if (filter == "All" || filter == "Savings") {
            val totalSaved = state.savings.sumOf { it.amount }
            val frac = (totalSaved / state.savingsGoal.coerceAtLeast(1.0)).toFloat().coerceIn(0f, 1f)
            Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("💰 Savings Tracker", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        TextButton(onClick = onEditSavingsGoal) { Text("Edit Target") }
                    }
                    Text("$sym${totalSaved.toInt()}", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                    Text("${(frac * 100).toInt()}% of $sym${state.savingsGoal.toInt()} goal", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                    LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { addQuickSave(50.0) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("+50") }
                        Button(onClick = { addQuickSave(100.0) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("+100") }
                        Button(onClick = { addQuickSave(500.0) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("+500") }
                        OutlinedButton(onClick = onCustomSaving, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("Custom") }
                    }
                }
            }
        }

        if (filter == "All" || filter == "Skill") {
            val h = elapsedSec / 3600; val m = (elapsedSec % 3600) / 60; val s = elapsedSec % 60
            Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("📚 ${state.skillName}", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        TextButton(onClick = onEditSkill) { Text("Edit") }
                    }
                    Text(String.format(Locale.US, "%02d:%02d:%02d", h, m, s), fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
                    Text("Today: ${log.skillMin}/${state.skillDailyGoalMin} min · Total: ${String.format(Locale.US, "%.1f", state.skillTotalMin / 60.0)} hrs", fontSize = 12.sp)
                    LinearProgressIndicator(progress = { (log.skillMin.toFloat() / state.skillDailyGoalMin.coerceAtLeast(1)).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { timerRunning = !timerRunning }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(if (timerRunning) "Pause" else "Start") }
                        OutlinedButton(onClick = { if (elapsedSec >= 10) { timerRunning = false; logSkill(((elapsedSec + 59) / 60).coerceAtLeast(1)); elapsedSec = 0 } }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("Save") }
                        OutlinedButton(onClick = { logSkill(15) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("+15m") }
                        OutlinedButton(onClick = { logSkill(30) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("+30m") }
                    }
                }
            }
        }

        if (filter == "All" || filter == "Fitness") {
            Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("🏃 Daily Exercise (${if (log.exerciseMin > 0) "${log.exerciseMin}m done" else "Pending"})", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = exType, onValueChange = { exType = it }, label = { Text("Type") }, modifier = Modifier.weight(1.3f), singleLine = true)
                        OutlinedTextField(value = exMinText, onValueChange = { exMinText = it.filter(Char::isDigit) }, label = { Text("Min") }, modifier = Modifier.weight(0.7f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { val mins = (exMinText.toIntOrNull() ?: 30).coerceAtLeast(1); onUpdate(state.copy(logs = state.logs + (today to log.copy(exerciseMin = mins, exerciseType = exType, doneIds = log.doneIds + "h_exercise")))) }) { Text("Log") }
                        OutlinedButton(onClick = { onUpdate(state.copy(logs = state.logs + (today to log.copy(exerciseMin = 30, exerciseType = exType, doneIds = log.doneIds + "h_exercise")))) }) { Text("Quick 30m") }
                    }
                    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                        val dayFmt = SimpleDateFormat("EEE", Locale.US)
                        for (i in 6 downTo 0) {
                            val iso = todayIso(-i)
                            val hit = (state.logs[iso]?.exerciseMin ?: 0) > 0
                            val lbl = dayFmt.format(parser.parse(iso) ?: Date()).take(1)
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(28.dp).clip(CircleShape).background(if (hit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                                    if (hit) Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                                }
                                Text(lbl, fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
        }

        if (filter == "All" || filter == "Sleep") {
            var bed by remember { mutableStateOf(state.bedtime) }
            var wake by remember { mutableStateOf(state.wakeTime) }
            Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("🌙 Sleep & Wake Timing", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = bed, onValueChange = { bed = it }, label = { Text("Bedtime (HH:mm)") }, modifier = Modifier.weight(1f), singleLine = true)
                        OutlinedTextField(value = wake, onValueChange = { wake = it }, label = { Text("Wake (HH:mm)") }, modifier = Modifier.weight(1f), singleLine = true)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = {
                            val (bh, bm) = parseTime(bed, 23, 0)
                            val (wh, wm) = parseTime(wake, 6, 30)
                            val windTotal = (bh * 60 + bm - 30 + 1440) % 1440
                            val nextRems = state.reminders.map {
                                when (it.key) {
                                    "sleep" -> it.copy(hour = windTotal / 60, minute = windTotal % 60)
                                    "wake" -> it.copy(hour = wh, minute = wm)
                                    else -> it
                                }
                            }
                            onUpdate(state.copy(bedtime = String.format(Locale.US, "%02d:%02d", bh, bm), wakeTime = String.format(Locale.US, "%02d:%02d", wh, wm), reminders = nextRems))
                        }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("Save") }
                        if (log.wakeHit) Button(onClick = { onUpdate(state.copy(logs = state.logs + (today to log.copy(wakeHit = false)))) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("Wake ✓") }
                        else OutlinedButton(onClick = { onUpdate(state.copy(logs = state.logs + (today to log.copy(wakeHit = true)))) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("Wake OK") }
                        if (log.bedHit) Button(onClick = { onUpdate(state.copy(logs = state.logs + (today to log.copy(bedHit = false)))) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("Bed ✓") }
                        else OutlinedButton(onClick = { onUpdate(state.copy(logs = state.logs + (today to log.copy(bedHit = true)))) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("Bed OK") }
                    }
                }
            }
        }

        if (filter == "All" || filter == "Quit") {
            val bads = state.habits.filter { it.isBad }
            Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("🚫 Bad Habits Quit Counter", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        TextButton(onClick = onAddBad) { Text("+ Add") }
                    }
                    if (bads.isEmpty()) Text("No bad habits added.", fontSize = 12.sp)
                    bads.forEach { b ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text(b.title, fontWeight = FontWeight.SemiBold)
                                Text("${daysBetween(b.quitStart.ifBlank { today })} days clean", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                            }
                            TextButton(onClick = { onRequestReset(b) }) { Text("Reset", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
fun SummaryScreen(state: AppState) {
    var range by remember { mutableStateOf("Month") }
    val days = when (range) { "Week" -> 7; "Year" -> 365; else -> 30 }
    val goods = state.habits.filter { !it.isBad }
    val bads = state.habits.filter { it.isBad }
    val totalHabits = state.habits.size.coerceAtLeast(1)

    var activeDays = 0; var scoreSum = 0.0; var goodSum = 0.0; var badSum = 0.0
    var exDays = 0; var exMin = 0; var sleepHits = 0; var sleepChecks = 0

    for (i in 0 until days) {
        val log = state.logs[todayIso(-i)] ?: continue
        activeDays++
        val d = goods.count { it.id in log.doneIds }
        val a = bads.count { it.id in log.avoidedIds }
        scoreSum += (d + a).toDouble() / totalHabits
        if (goods.isNotEmpty()) goodSum += d.toDouble() / goods.size
        if (bads.isNotEmpty()) badSum += a.toDouble() / bads.size
        if (log.exerciseMin > 0) { exDays++; exMin += log.exerciseMin }
        if (log.wakeHit || log.bedHit || log.doneIds.isNotEmpty()) {
            sleepChecks += 2; if (log.wakeHit) sleepHits++; if (log.bedHit) sleepHits++
        }
    }
    val denom = activeDays.coerceAtLeast(1)
    val scorePct = if (activeDays == 0) 0 else ((scoreSum / denom) * 100).toInt()
    val goodPct = if (activeDays == 0 || goods.isEmpty()) 0 else ((goodSum / denom) * 100).toInt()
    val badPct = if (activeDays == 0 || bads.isEmpty()) 0 else ((badSum / denom) * 100).toInt()
    val sleepPct = if (sleepChecks == 0) 0 else (sleepHits * 100) / sleepChecks
    val totalSaved = state.savings.sumOf { it.amount }
    val savedPct = ((totalSaved / state.savingsGoal.coerceAtLeast(1.0)) * 100).toInt().coerceAtMost(100)
    val sym = currencySymbol(state.currency)
    val primary = MaterialTheme.colorScheme.primary

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Summary", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Week", "Month", "Year").forEach { r -> FilterChip(selected = range == r, onClick = { range = r }, label = { Text(r) }) }
        }
        Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(range.uppercase(), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                Text("$scorePct%", fontSize = 42.sp, fontWeight = FontWeight.ExtraBold, color = primary)
                Text("$activeDays logged day(s)", fontSize = 12.sp)
            }
        }
        Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Activity Heatmap (Last 28 Days)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                for (row in 0 until 4) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        for (col in 0 until 7) {
                            val idx = 27 - (row * 7 + col)
                            val l = state.logs[todayIso(-idx)]
                            val ratio = if (l == null) 0f else (l.doneIds.size + l.avoidedIds.size).toFloat() / totalHabits
                            val c = when {
                                ratio <= 0f -> MaterialTheme.colorScheme.surfaceVariant
                                ratio < 0.4f -> primary.copy(alpha = 0.3f)
                                ratio < 0.75f -> primary.copy(alpha = 0.65f)
                                else -> primary
                            }
                            Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(5.dp)).background(c))
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Total Saved", "$sym${totalSaved.toInt()}", "$savedPct% of goal", Modifier.weight(1f))
            StatTile("Skill Hours", "${String.format(Locale.US, "%.1f", state.skillTotalMin / 60.0)}h", "logged", Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("Exercise Days", "$exDays", "$exMin min", Modifier.weight(1f))
            StatTile("Sleep Hit", "$sleepPct%", "on-time rate", Modifier.weight(1f))
        }
        Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Good vs Bad Balance", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text("Good Habits Done: $goodPct%", fontSize = 12.sp)
                LinearProgressIndicator(progress = { goodPct / 100f }, modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)))
                Text("Bad Habits Avoided: $badPct%", fontSize = 12.sp)
                LinearProgressIndicator(progress = { badPct / 100f }, color = Color(0xFF16A34A), modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)))
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun StatTile(label: String, value: String, sub: String, mod: Modifier) {
    Card(mod, shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(14.dp)) {
            Text(label.uppercase(), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
            Text(value, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
            Text(sub, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
        }
    }
}

@Composable
fun ProfileScreen(state: AppState, updateStatus: String, onUpdate: (AppState) -> Unit, onEditProfile: () -> Unit, onAuth: () -> Unit, onAllowNotif: () -> Unit, onCheckUpdate: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Profile", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                    Text(state.userName.firstOrNull()?.uppercase() ?: "H", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = MaterialTheme.colorScheme.primary)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(state.userName, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(if (state.isGuest) "Guest · Offline Local" else state.email, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onEditProfile, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) { Text("Edit Profile", fontSize = 12.sp) }
                        OutlinedButton(onClick = onAuth, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) { Text(if (state.isGuest) "Login" else "Account", fontSize = 12.sp) }
                    }
                }
            }
        }
        Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Theme & Accent", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("light" to "Light", "dark" to "Dark", "system" to "System").forEach { (id, lbl) ->
                        FilterChip(selected = state.themeMode == id, onClick = { onUpdate(state.copy(themeMode = id)) }, label = { Text(lbl) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf("teal" to Color(0xFF0F9D8A), "indigo" to Color(0xFF5B6EE1), "sage" to Color(0xFF4F8A6B)).forEach { (name, col) ->
                        Box(Modifier.size(32.dp).clip(CircleShape).background(col).border(if (state.accent == name) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape).clickable { onUpdate(state.copy(accent = name)) })
                    }
                }
            }
        }
        Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Reminders", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    TextButton(onClick = onAllowNotif) { Text("Allow Permission") }
                }
                state.reminders.forEach { r ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text(r.label, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
                            Text(String.format(Locale.US, "%02d:%02d daily", r.hour, r.minute), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f))
                        }
                        Switch(checked = r.enabled, onCheckedChange = { checked ->
                            onUpdate(state.copy(reminders = state.reminders.map { if (it.key == r.key) it.copy(enabled = checked) else it }))
                        })
                    }
                }
            }
        }
        Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("App Updates (Auto-Check)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(updateStatus, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                Button(onClick = onCheckUpdate) { Text("Check for Updates") }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}
