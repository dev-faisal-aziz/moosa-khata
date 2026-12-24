package com.owesistudio.moosakhata

import android.Manifest
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.util.concurrent.Executors

val Teal = Color(0xFF007D73)
val Navy = Color(0xFF183B56)
val RedPay = Color(0xFFB93434)
val Bg = Color(0xFFF4F7F8)
val Ink = Color(0xFF111827)
val GrayText = Color(0xFF6B7280)
val BorderLight = Color(0xFFE3E8EC)

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = Store(this)
        val secrets = SecretStore(this)
        scheduleAutoBackup(this)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(
                primary = Teal, onPrimary = Color.White, background = Bg, surface = Color.White,
                onBackground = Navy, onSurface = Navy
            )) {
                Surface(Modifier.fillMaxSize(), color = Bg) { App(store, secrets) }
            }
        }
    }
}

class Holder(val store: Store, val secrets: SecretStore) {
    var tick by mutableStateOf(0)
    var busy by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    val executor = Executors.newSingleThreadExecutor()
    fun refresh() { tick++ }
    fun state(): LedgerState { tick; return store.state() }
    val workspaceId: String get() = store.meta("workspaceId") ?: ""
    val deviceId: String get() = store.meta("deviceId") ?: uid().also { store.setMeta("deviceId", it) }
    val authorId: String get() = store.meta("authorId") ?: uid().also { store.setMeta("authorId", it) }
    val authorName: String get() = store.meta("authorName") ?: ""
    val role: String get() = store.meta("role") ?: "Owner"
    fun workspaceKey(): ByteArray? = secrets.get("workspaceKey")
    // Simple khata code — user ko sirf yehi dikhta hai, recovery key nahi.
    val khataCode: String get() = secrets.get("khataCode")?.toString(Charsets.UTF_8) ?: ""
    fun emit(type: String, partyId: String, effDate: String, payload: JSONObject) {
        val e = Event(uid(), workspaceId, authorId, authorName, deviceId, type, partyId, effDate,
            System.currentTimeMillis(), payload)
        store.insertEvent(e, synced = false)
        refresh()
    }
    fun runAsync(label: String, block: () -> String) {
        busy = true
        executor.execute {
            val result = try { block() } catch (e: Exception) { "Masla: ${e.message ?: e.javaClass.simpleName}" }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                busy = false; message = result; refresh()
            }
        }
    }
}

@Composable
fun App(store: Store, secrets: SecretStore) {
    val h = remember { Holder(store, secrets) }
    var tab by remember { mutableStateOf("Home") }
    var selectedParty by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val tick = h.tick // refresh() par onboarding gate dobara check ho
    LaunchedEffect(h.message) {
        h.message?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show(); h.message = null }
    }
    if (h.authorName.isBlank() || h.workspaceKey() == null || h.workspaceId.isBlank()) {
        Onboarding(h)
        return
    }
    var unlocked by remember { mutableStateOf(store.meta("biometricLock") != "1") }
    if (!unlocked) {
        val activity = context as? FragmentActivity
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Icon(Icons.Default.Fingerprint, null, Modifier.size(64.dp), tint = Teal)
            Spacer(Modifier.height(16.dp))
            Text("Moosa Khata band hai", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Navy)
            Spacer(Modifier.height(16.dp))
            Button(onClick = {
                if (activity != null) promptBiometric(activity, { unlocked = true },
                    { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() })
            }) { Text("Fingerprint se kholen") }
        }
        return
    }
    Scaffold(
        topBar = {
            Row(Modifier.fillMaxWidth().background(Color.White).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("Moosa Khata", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Navy)
                Spacer(Modifier.weight(1f))
                val pending = remember(h.tick) { store.pendingEvents().size }
                if (pending > 0) Text("$pending pending", color = RedPay, fontSize = 13.sp)
                if (h.busy) { Spacer(Modifier.width(8.dp)); CircularProgressIndicator(Modifier.size(18.dp)) }
            }
        },
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                listOf(
                    "Home" to Icons.Default.Home, "Parties" to Icons.Default.People,
                    "Schedule" to Icons.Default.CalendarMonth, "Reports" to Icons.Default.Assessment,
                    "Settings" to Icons.Default.Settings
                ).forEach { (name, icon) ->
                    NavigationBarItem(selected = tab == name, onClick = { tab = name; if (name != "Parties") selectedParty = null },
                        icon = { Icon(icon, name) }, label = { Text(name, fontSize = 11.sp) })
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
          AnimatedContent(tab, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "tab") { currentTab ->
            when (currentTab) {
                "Home" -> HomeScreen(h, openParty = { selectedParty = it; tab = "Parties" }, goParties = { tab = "Parties" })
                "Parties" -> PartiesScreen(h, selectedParty, { selectedParty = it })
                "Schedule" -> ScheduleScreen(h, openParty = { selectedParty = it; tab = "Parties" })
                "Reports" -> ReportsScreen(h)
                else -> SettingsScreen(h)
            }
          }
        }
    }
}

// First screen (2026-12-24): gehra sabz + sunehra, do full-width cards ek ke neeche ek.
// Hisaab/Aitbaar/Asani aur 100% mehfooz wali lines FAISAL ke kehne par NAHI hain.
// Recovery ka option first screen par NAHI hai (join step ke andar hai).
val DeepGreen = Color(0xFF06382B)
val DeepGreenDark = Color(0xFF03231B)
val CardGreen = Color(0xFF0A4A38)
val Gold = Color(0xFFD9A441)
val LightGold = Color(0xFFF2D38A)
val Cream = Color(0xFFFFF8E7)

@Composable
fun GoldDivider() {
    Row(Modifier.fillMaxWidth(0.72f), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(1.dp).background(Gold.copy(alpha = 0.65f)))
        Text("  ◆  ", color = Gold, fontSize = 11.sp)
        Box(Modifier.weight(1f).height(1.dp).background(Gold.copy(alpha = 0.65f)))
    }
}

// Cards full-width, ek ke neeche ek (2026-12-24 fix): side-by-side tang cards
// mein Urdu text dab raha tha. Poora card hi button hai, andar alag button nahi.
@Composable
fun KhataCard(
    dark: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    urduTitle: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 118.dp)
            .background(if (dark) CardGreen else Cream, RoundedCornerShape(24.dp))
            .border(1.dp, Gold.copy(alpha = if (dark) 0.8f else 0.55f), RoundedCornerShape(24.dp))
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(62.dp)
                .background(
                    if (dark) Brush.verticalGradient(listOf(LightGold, Gold))
                    else Brush.verticalGradient(listOf(CardGreen, DeepGreen)),
                    CircleShape
                )
                .border(2.dp, Gold, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null,
                tint = if (dark) DeepGreen else LightGold, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(urduTitle, fontSize = 24.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold,
                color = if (dark) Color.White else DeepGreen)
            Text(subtitle, fontSize = 14.sp, lineHeight = 20.sp,
                color = if (dark) Color(0xFFCFE3DA) else Color(0xFF4A655C))
        }
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier.size(40.dp)
                .background(if (dark) Cream else DeepGreen, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null,
                tint = if (dark) DeepGreen else LightGold, modifier = Modifier.size(26.dp))
        }
    }
}

@Composable
fun WelcomeScreen(onCreate: () -> Unit, onJoin: () -> Unit) {
    Column(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF0A4634), DeepGreen, DeepGreenDark)))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("✦", color = Gold, fontSize = 15.sp)
        Spacer(Modifier.height(10.dp))
        // MK shield logo
        Box(
            Modifier.size(width = 144.dp, height = 144.dp)
                .background(Brush.verticalGradient(listOf(CardGreen, DeepGreenDark)),
                    RoundedCornerShape(topStart = 70.dp, topEnd = 70.dp, bottomStart = 26.dp, bottomEnd = 26.dp))
                .border(2.dp, Gold,
                    RoundedCornerShape(topStart = 70.dp, topEnd = 70.dp, bottomStart = 26.dp, bottomEnd = 26.dp)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("MK", fontSize = 50.sp, lineHeight = 54.sp, fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Serif, color = LightGold)
                Icon(Icons.Default.MenuBook, contentDescription = null,
                    tint = Gold, modifier = Modifier.size(34.dp))
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Moosa ", fontSize = 42.sp, fontFamily = FontFamily.Serif, color = Color.White)
            Text("Khata", fontSize = 42.sp, fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold, color = LightGold)
        }
        Spacer(Modifier.height(10.dp))
        GoldDivider()
        Spacer(Modifier.height(8.dp))
        Text("خوش آمدید", fontSize = 42.sp, lineHeight = 76.sp,
            fontWeight = FontWeight.Bold, color = LightGold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(52.dp).height(1.dp).background(Gold.copy(alpha = 0.65f)))
            Text("  W E L C O M E  ", fontSize = 13.sp, letterSpacing = 2.sp, color = LightGold)
            Box(Modifier.width(52.dp).height(1.dp).background(Gold.copy(alpha = 0.65f)))
        }
        Spacer(Modifier.height(6.dp))
        Text("—  Moosa Khata  —", fontSize = 13.sp, color = Color(0xFFCFE3DA))
        Spacer(Modifier.height(22.dp))
        KhataCard(
            dark = false,
            icon = Icons.Default.LibraryAdd,
            urduTitle = "نیا کھاتہ بنائیں",
            subtitle = "Apni dukaan ka supplier hisaab shuru karein",
            onClick = onCreate
        )
        Spacer(Modifier.height(14.dp))
        KhataCard(
            dark = true,
            icon = Icons.Default.People,
            urduTitle = "موجودہ کھاتہ",
            subtitle = "Join karein — partner ke khate se jurain",
            onClick = onJoin
        )
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
fun Onboarding(h: Holder) {
    var name by remember { mutableStateOf("") }
    // Pehli screen sirf welcome hai; naam + simple code agle step mein manga jata hai.
    // Recovery key / Workspace ID user ko kahin nahi dikhta — sirf ek code hai.
    var step by remember { mutableStateOf("welcome") } // welcome | create | join | recover
    var code by remember { mutableStateOf("") }
    val context = LocalContext.current

    BackHandler(enabled = step != "welcome") { step = "welcome" }

    fun saveKhata(normalizedCode: String, role: String) {
        h.secrets.put("workspaceKey", Crypto.keyForCode(normalizedCode))
        h.secrets.put("khataCode", normalizedCode.toByteArray(Charsets.UTF_8))
        h.store.setMeta("workspaceId", Crypto.workspaceIdForCode(normalizedCode))
        h.store.setMeta("authorName", name.trim())
        h.store.setMeta("role", role)
    }

    // Purana khata backup file se wapis: naam + wohi code, phir file.
    val recoverLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                require(name.isNotBlank()) { "Naam likhen" }
                val normalized = Crypto.normalizeCode(code)
                val key = Crypto.keyForCode(normalized)
                h.runAsync("recover") {
                    val bytes = context.contentResolver.openInputStream(uri)?.readBytes()
                        ?: throw IllegalStateException("File parhi nahi gayi")
                    val preview = Backup.preview(bytes, key) // ghalat code / corrupt file yahin ruk jayegi
                    require(preview.workspaceId == Crypto.workspaceIdForCode(normalized)) {
                        "Ye backup is code ke khate ka nahi hai"
                    }
                    val result = Backup.restoreMerge(h.store, bytes, key)
                    saveKhata(normalized, "Owner")
                    "Khata wapis aa gaya — $result"
                }
            } catch (e: Exception) { Toast.makeText(context, e.message, Toast.LENGTH_LONG).show() }
        }
    }

    if (step == "welcome") {
        WelcomeScreen(onCreate = { step = "create" }, onJoin = { step = "join" })
        return
    }

    // Agla step: naam yahan manga jata hai, pehli screen par nahi.
    Column(
        Modifier.fillMaxSize().background(Color.White)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { step = "welcome" }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Wapis", tint = Navy)
            }
            Text(
                when (step) {
                    "create" -> "Naya khata banayein"
                    "join" -> "Maujooda khata join karein"
                    else -> "Purana khata wapis lao"
                },
                fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Navy
            )
        }
        Text(
            when (step) {
                "create" -> "Apni marzi ka chhota sa code banao, masalan moosa-store. " +
                    "Yehi code doosre bandon ko dena hai — woh ye code likhenge to wohi khata khul jayega. " +
                    "Code thoda alag rakho (dukaan ka naam + number) aur yaad rakho, yehi chabi hai."
                "join" -> "Owner se khata code lo aur yahan likho — wohi khata is phone par bhi khul jayega."
                else -> "Apna wohi purana code likho. Backup file hai to neeche se file chun kar hisaab wapis lao."
            },
            fontSize = 15.sp, lineHeight = 21.sp, color = GrayText
        )
        OutlinedTextField(name, { name = it }, label = { Text("Aap ka naam") },
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(code, { code = it },
            label = {
                Text(when (step) {
                    "create" -> "Apna code banao (masalan moosa-store)"
                    "join" -> "Khata code (owner se lo)"
                    else -> "Apna purana code"
                })
            },
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        Button(onClick = {
            try {
                require(name.isNotBlank()) { "Naam likhen" }
                val normalized = Crypto.normalizeCode(code)
                // Create = Owner, join = Staff, recover = wohi khata Owner ban kar wapis.
                saveKhata(normalized, if (step == "join") "Staff" else "Owner")
                h.refresh()
            } catch (e: Exception) { Toast.makeText(context, e.message, Toast.LENGTH_LONG).show() }
        }, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(14.dp)) {
            Text(
                when (step) {
                    "create" -> "Khata banayein"
                    "join" -> "Join karein"
                    else -> "Khata kholo"
                },
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold
            )
        }
        if (step == "join") {
            TextButton(onClick = { step = "recover" }, modifier = Modifier.fillMaxWidth()) {
                Text("Purana khata hai? Backup file se wapis lao", fontSize = 15.sp, color = Teal)
            }
        }
        if (step == "recover") {
            OutlinedButton(
                onClick = {
                    try {
                        require(name.isNotBlank()) { "Pehle naam likhen" }
                        Crypto.normalizeCode(code) // code ka format pehle check ho jaye
                        recoverLauncher.launch(arrayOf("*/*"))
                    } catch (e: Exception) {
                        Toast.makeText(context, e.message, Toast.LENGTH_LONG).show()
                    }
                },
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(14.dp)
            ) { Text("Backup file se wapis lao", fontSize = 16.sp) }
            Text("Backup file (.mkbackup) usi code se khulegi jo khata banate waqt rakha tha. " +
                "Ghalat code par file nahi khulegi aur kuch change nahi hoga.",
                fontSize = 13.sp, lineHeight = 18.sp, color = GrayText)
        }
    }
}

@Composable
fun SectionCard(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

@Composable
fun BalanceText(balance: Long) {
    Text(balanceLabel(balance), fontWeight = FontWeight.Bold,
        color = when { balance > 0 -> RedPay; balance < 0 -> Teal; else -> Navy })
}

fun syncConfig(h: Holder): SyncConfig = SyncConfig(
    h.store.meta("ghOwner") ?: "", h.store.meta("ghRepo") ?: "",
    h.store.meta("ghBranch")?.ifBlank { "main" } ?: "main",
    h.secrets.get("ghToken")?.toString(Charsets.UTF_8) ?: ""
)

fun doSync(h: Holder) {
    val key = h.workspaceKey() ?: run { h.message = "Workspace key nahi hai"; return }
    h.runAsync("sync") {
        try { GitHubSync(h.store, key, syncConfig(h)).syncNow(h.workspaceId) }
        catch (e: Exception) { h.store.setMeta("lastSyncError", e.message ?: ""); throw e }
    }
}

@Composable
fun HomeScreen(h: Holder, openParty: (String) -> Unit, goParties: () -> Unit) {
    val state = h.state()
    val todayVisits = state.schedules.values.filter { it.status == "PENDING" && it.date == today() }
    var showParty by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Navy)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Kul dene hain (Payable)", color = Color(0xFFD2E1EB))
                    Text(fmt(state.grossPayable()), color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    Text("Kul lene hain (Receivable): ${fmt(state.grossReceivable())}", color = Color.White)
                    Text("Active parties: ${state.parties.values.count { !it.deleted && !it.archived }}", color = Color(0xFFD2E1EB), fontSize = 13.sp)
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { showParty = true }, Modifier.weight(1f).height(50.dp)) { Text("+ Naya Supplier") }
                OutlinedButton(onClick = goParties, Modifier.weight(1f).height(50.dp)) { Text("Sab Parties") }
                OutlinedButton(onClick = { doSync(h) }, Modifier.height(50.dp)) { Icon(Icons.Default.Sync, "Sync") }
            }
        }
        item { Text("Aaj aane walay (${todayVisits.size})", fontWeight = FontWeight.Bold, fontSize = 18.sp) }
        if (todayVisits.isEmpty()) item { Text("Aaj koi visit schedule nahi hai.", color = Color.Gray) }
        items(todayVisits) { s ->
            val party = state.parties[s.partyId]
            SectionCard {
                Row(Modifier.clickable { party?.let { openParty(it.id) } }) {
                    Column(Modifier.weight(1f)) {
                        Text(party?.name ?: "Party", fontWeight = FontWeight.Bold)
                        Text(s.note.ifBlank { "Visit" } + (s.amount?.let { " · ${fmt(it)}" } ?: ""))
                    }
                    party?.let { BalanceText(state.balance(it.id)) }
                }
            }
        }
        item { Text("Sab se zyada dene hain", fontWeight = FontWeight.Bold, fontSize = 18.sp) }
        val top = state.parties.values.filter { !it.deleted && state.balance(it.id) > 0 }
            .sortedByDescending { state.balance(it.id) }.take(5)
        if (top.isEmpty()) item { Text("Kisi ke paise dene nahi hain.", color = Color.Gray) }
        items(top) { p ->
            SectionCard {
                Row(Modifier.clickable { openParty(p.id) }) {
                    Text(p.name, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    BalanceText(state.balance(p.id))
                }
            }
        }
    }
    if (showParty) PartyDialog(h, null) { showParty = false }
}

@Composable
fun PartyDialog(h: Holder, existing: Party?, onClose: () -> Unit) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var phone by remember { mutableStateOf(existing?.phone ?: "") }
    var address by remember { mutableStateOf(existing?.address ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    var opening by remember { mutableStateOf("") }
    var openingType by remember { mutableStateOf(EntryType.OPENING_PAYABLE) }
    val context = LocalContext.current
    AlertDialog(onDismissRequest = onClose,
        title = { Text(if (existing == null) "Naya Supplier" else "Supplier edit karo") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Naam *") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(phone, { phone = it }, label = { Text("Phone (optional)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(address, { address = it }, label = { Text("Address (optional)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(notes, { notes = it }, label = { Text("Notes (optional)") }, modifier = Modifier.fillMaxWidth())
                if (existing == null) {
                    Text("Opening balance (optional)", fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(openingType == EntryType.OPENING_PAYABLE, { openingType = EntryType.OPENING_PAYABLE }, label = { Text("Dene hain") })
                        FilterChip(openingType == EntryType.OPENING_RECEIVABLE, { openingType = EntryType.OPENING_RECEIVABLE }, label = { Text("Lene hain") })
                    }
                    OutlinedTextField(opening, { opening = it }, label = { Text("Amount Rs") }, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (name.isBlank()) { Toast.makeText(context, "Naam likhen", Toast.LENGTH_SHORT).show(); return@Button }
                val id = existing?.id ?: uid()
                h.emit("party_upsert", id, today(), JSONObject()
                    .put("name", name.trim()).put("phone", phone.trim())
                    .put("address", address.trim()).put("notes", notes.trim()))
                if (existing == null && opening.isNotBlank()) {
                    val amt = parsePaisa(opening)
                    if (amt == null || amt <= 0) { Toast.makeText(context, "Opening amount ghalat hai", Toast.LENGTH_SHORT).show(); return@Button }
                    h.emit("entry", id, today(), JSONObject().put("entryType", openingType.name).put("amount", amt))
                }
                onClose()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } })
}

data class PendingFile(val name: String, val mime: String, val bytes: ByteArray)

fun readUri(context: android.content.Context, uri: Uri): PendingFile? {
    val resolver = context.contentResolver
    var name = "bill"; var mime = resolver.getType(uri) ?: "application/octet-stream"
    resolver.query(uri, null, null, null, null)?.use { c ->
        if (c.moveToFirst()) {
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) name = c.getString(idx) ?: name
        }
    }
    var bytes = resolver.openInputStream(uri)?.readBytes() ?: return null
    if (mime.startsWith("image/")) {
        // Compress large photos; keep readable bill quality.
        try {
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            if (bmp != null && (bmp.width > 1800 || bmp.height > 1800 || bytes.size > 900_000)) {
                val scale = minOf(1800f / bmp.width, 1800f / bmp.height, 1f)
                val scaled = Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1),
                    (bmp.height * scale).toInt().coerceAtLeast(1), true)
                val bos = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 82, bos)
                bytes = bos.toByteArray(); mime = "image/jpeg"
                if (!name.endsWith(".jpg", true)) name += ".jpg"
            }
        } catch (_: Exception) {}
    }
    return PendingFile(name, mime, bytes)
}

@Composable
fun EntryDialog(h: Holder, party: Party, presetType: EntryType? = null, presetAmount: Long? = null, onClose: () -> Unit) {
    var type by remember { mutableStateOf(presetType ?: EntryType.PURCHASE) }
    var amount by remember { mutableStateOf(presetAmount?.let { (it / 100.0).toString() } ?: "") }
    var date by remember { mutableStateOf(today()) }
    var ref by remember { mutableStateOf("") }
    var method by remember { mutableStateOf("Cash") }
    var note by remember { mutableStateOf("") }
    var files by remember { mutableStateOf<List<PendingFile>>(emptyList()) }
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val read = uris.mapNotNull { readUri(context, it) }
        files = files + read
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) {
            val bos = ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.JPEG, 88, bos)
            files = files + PendingFile("bill-${System.currentTimeMillis()}.jpg", "image/jpeg", bos.toByteArray())
        }
    }
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) camera.launch(null) else Toast.makeText(context, "Camera permission nahi mili", Toast.LENGTH_SHORT).show()
    }
    AlertDialog(onDismissRequest = onClose, title = { Text("${party.name} — Nayi entry") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EntryType.entries.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { t ->
                            FilterChip(type == t, { type = t }, label = { Text(t.label.substringBefore(" ("), fontSize = 12.sp) })
                        }
                    }
                }
                OutlinedTextField(amount, { amount = it }, label = { Text("Amount Rs *") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(date, { date = it }, label = { Text("Date (YYYY-MM-DD)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(ref, { ref = it }, label = { Text("Bill reference (optional)") }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Cash", "Bank", "JazzCash", "EasyPaisa", "Cheque").forEach { m ->
                        FilterChip(method == m, { method = m }, label = { Text(m, fontSize = 12.sp) })
                    }
                }
                OutlinedTextField(note, { note = it }, label = { Text("Note / wajah (adjustment par lazmi)") }, modifier = Modifier.fillMaxWidth())
                Text("Bill pictures / PDF (${files.size})", fontWeight = FontWeight.Bold)
                files.forEachIndexed { idx, f ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${idx + 1}. ${f.name} (${f.bytes.size / 1024} KB)", Modifier.weight(1f), fontSize = 13.sp)
                        IconButton(onClick = { if (idx > 0) files = files.toMutableList().also { it.add(idx - 1, it.removeAt(idx)) } }) {
                            Icon(Icons.Default.ArrowUpward, "Upar")
                        }
                        IconButton(onClick = { files = files.filterIndexed { i, _ -> i != idx } }) {
                            Icon(Icons.Default.Delete, "Hatao", tint = RedPay)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { camPerm.launch(Manifest.permission.CAMERA) }) { Text("📷 Photo") }
                    OutlinedButton(onClick = { picker.launch(arrayOf("image/*", "application/pdf")) }) { Text("Gallery / PDF") }
                }
                val billImage = files.firstOrNull { it.mime.startsWith("image/") }
                if (billImage != null) {
                    OutlinedButton(onClick = {
                        ocrBill(billImage.bytes) { result, error ->
                            when {
                                error != null -> Toast.makeText(context, error, Toast.LENGTH_LONG).show()
                                result?.amountPaisa != null -> {
                                    amount = (result.amountPaisa / 100.0).toString()
                                    if (ref.isBlank() && result.billRef != null) ref = result.billRef
                                    Toast.makeText(context, "Bill se amount mil gaya — check karke Save karen", Toast.LENGTH_LONG).show()
                                }
                                else -> Toast.makeText(context, "Bill par amount saaf nahi mila, khud likhen", Toast.LENGTH_LONG).show()
                            }
                        }
                    }) { Text("🔍 Bill parho (OCR)") }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val amt = parsePaisa(amount)
                if (amt == null || (type != EntryType.ADJUSTMENT && amt <= 0) || amt == 0L) {
                    Toast.makeText(context, "Amount sahi likhen", Toast.LENGTH_SHORT).show(); return@Button
                }
                try { LocalDate.parse(date) } catch (e: Exception) {
                    Toast.makeText(context, "Date YYYY-MM-DD likhen", Toast.LENGTH_SHORT).show(); return@Button
                }
                if (type == EntryType.ADJUSTMENT && note.isBlank()) {
                    Toast.makeText(context, "Adjustment ki wajah likhen", Toast.LENGTH_SHORT).show(); return@Button
                }
                val entryId = uid()
                val attArr = JSONArray()
                files.forEach { f ->
                    val attId = uid()
                    val refObj = AttachmentRef(attId, f.name, f.mime, sha256Hex(f.bytes), f.bytes.size.toLong())
                    h.store.saveAttachment(refObj, entryId, f.bytes)
                    attArr.put(refObj.toJson())
                }
                val e = Event(entryId, h.workspaceId, h.authorId, h.authorName, h.deviceId, "entry",
                    party.id, date, System.currentTimeMillis(), JSONObject()
                        .put("entryType", type.name).put("amount", amt).put("ref", ref.trim())
                        .put("method", method).put("note", note.trim()).put("attachments", attArr))
                h.store.insertEvent(e, synced = false); h.refresh()
                onClose()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } })
}

@Composable
fun PartiesScreen(h: Holder, selectedId: String?, select: (String?) -> Unit) {
    val state = h.state()
    val selected = selectedId?.let { state.parties[it] }
    if (selected != null) { PartyDetail(h, selected) { select(null) }; return }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("Sab") }
    var showAdd by remember { mutableStateOf(false) }
    val parties = state.parties.values.filter { !it.deleted }
        .filter { it.name.contains(query, true) || it.phone.contains(query) }
        .filter {
            val b = state.balance(it.id)
            when (filter) {
                "Dene hain" -> b > 0; "Lene hain" -> b < 0; "Clear" -> b == 0L
                "Archive" -> it.archived; else -> !it.archived
            }
        }.sortedBy { it.name.lowercase() }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Parties / Suppliers", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Button(onClick = { showAdd = true }) { Text("+ Add") }
        }
        OutlinedTextField(query, { query = it }, label = { Text("Search naam ya phone") }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Sab", "Dene hain", "Lene hain", "Clear", "Archive").forEach { f ->
                FilterChip(filter == f, { filter = f }, label = { Text(f, fontSize = 12.sp) })
            }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (parties.isEmpty()) item { Text("Koi party nahi mili.", color = Color.Gray) }
            items(parties) { p ->
                SectionCard {
                    Row(Modifier.clickable { select(p.id) }, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.name, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            if (p.phone.isNotBlank()) Text(p.phone, color = Color.Gray, fontSize = 13.sp)
                            if (p.archived) Text("Archived", color = Color.Gray, fontSize = 12.sp)
                        }
                        BalanceText(state.balance(p.id))
                        Icon(Icons.Default.ChevronRight, null)
                    }
                }
            }
        }
    }
    if (showAdd) PartyDialog(h, null) { showAdd = false }
}

@Composable
fun PartyDetail(h: Holder, party: Party, back: () -> Unit) {
    val state = h.state()
    val context = LocalContext.current
    var showEntry by remember { mutableStateOf<EntryType?>(null) }
    var showEdit by remember { mutableStateOf(false) }
    var showSchedule by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var receiptEntry by remember { mutableStateOf<Triple<Entry, Long, Long>?>(null) }
    val running = state.running(party.id).reversed()
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            TextButton(onClick = back) { Text("‹ Sab parties") }
            Text(party.name, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            if (party.phone.isNotBlank()) Text(party.phone, color = Color.Gray)
            if (party.address.isNotBlank()) Text(party.address, color = Color.Gray)
            if (party.notes.isNotBlank()) Text(party.notes, color = Color.Gray)
            SectionCard {
                Text("Ab balance", color = Color.Gray)
                Text(balanceLabel(state.balance(party.id)), fontSize = 24.sp, fontWeight = FontWeight.Bold,
                    color = if (state.balance(party.id) > 0) RedPay else Teal)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { showEntry = EntryType.PURCHASE }, Modifier.weight(1f)) { Text("Maal aya") }
                    Button(onClick = { showEntry = EntryType.PAYMENT }, Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = Navy)) { Text("Paise diye") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showEntry = EntryType.RETURN }) { Text("Return") }
                    OutlinedButton(onClick = { showSchedule = true }) { Text("Visit schedule") }
                    OutlinedButton(onClick = { showEdit = true }) { Text("Edit") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val lines = statementLines(state, party, "2000-01-01", today())
                        shareBytes(context, makePdf(lines, "Statement — ${party.name}"),
                            "statement-${party.name}.pdf", "application/pdf", "Statement bhejen")
                    }) { Text("Statement PDF") }
                    OutlinedButton(onClick = {
                        h.emit("party_upsert", party.id, today(), JSONObject().put("archived", !party.archived))
                    }) { Text(if (party.archived) "Archive se nikalo" else "Archive") }
                    if (h.role == "Owner") OutlinedButton(onClick = { confirmDelete = true }) {
                        Text("Delete", color = RedPay)
                    }
                }
            }
            Text("Ledger (${running.size})", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
        if (running.isEmpty()) item { Text("Abhi koi entry nahi hai.", color = Color.Gray) }
        items(running) { (e, prev, result) ->
            SectionCard {
                Row {
                    Column(Modifier.weight(1f)) {
                        Text(e.type.label, fontWeight = FontWeight.Bold)
                        Text("${e.date} · ${e.author}" + (if (e.ref.isNotBlank()) " · ${e.ref}" else "") +
                            (if (e.method.isNotBlank()) " · ${e.method}" else ""), color = Color.Gray, fontSize = 13.sp)
                        if (e.note.isNotBlank()) Text(e.note, fontSize = 13.sp)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(fmtAbs(e.amount), fontWeight = FontWeight.Bold)
                        BalanceText(result)
                    }
                }
                if (e.attachments.isNotEmpty()) {
                    Text("Bill files: ${e.attachments.size}", fontSize = 13.sp, color = Color.Gray)
                    e.attachments.forEach { att ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("📎 ${att.name}", Modifier.weight(1f), fontSize = 13.sp)
                            TextButton(onClick = { openAttachment(h, context, att) }) { Text("Dekhen") }
                            TextButton(onClick = {
                                h.emit("attachment_remove", party.id, today(), JSONObject()
                                    .put("entryId", e.id).put("attachmentId", att.id))
                            }) { Text("Hataen", color = RedPay) }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { receiptEntry = Triple(e, prev, result) }) { Text("Receipt") }
                    OutlinedButton(onClick = {
                        h.emit("entry_void", party.id, today(), JSONObject()
                            .put("targetId", e.id).put("reason", "Correction by ${h.authorName}"))
                        Toast.makeText(context, "Entry void ho gayi, audit mein record hai. Sahi entry dobara dalen.", Toast.LENGTH_LONG).show()
                    }) { Text("Correction (Void)") }
                }
            }
        }
        item {
            Text("Audit history", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            state.audit.filter { it.partyId == party.id }.reversed().take(30).forEach {
                Text("• ${it.type} · ${it.authorName} · ${java.util.Date(it.createdAt)}", fontSize = 12.sp, color = Color.Gray)
            }
        }
    }
    showEntry?.let { EntryDialog(h, party, it) { showEntry = null } }
    if (showEdit) PartyDialog(h, party) { showEdit = false }
    if (showSchedule) ScheduleDialog(h, party.id) { showSchedule = false }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false },
        title = { Text("Party delete karen?") },
        text = { Text("Record audit/sync history mein rahega, party list se hat jayegi. Ye sirf owner kar sakta hai.") },
        confirmButton = { Button(onClick = {
            h.emit("party_upsert", party.id, today(), JSONObject().put("deleted", true))
            confirmDelete = false; back()
        }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } })
    receiptEntry?.let { (e, prev, result) ->
        ReceiptDialog(h, state, party, e, prev, result) { receiptEntry = null }
    }
}

fun openAttachment(h: Holder, context: android.content.Context, att: AttachmentRef) {
    val bytes = h.store.attachmentBytes(att.id) ?: h.store.attachmentBytes(att.sha256)
    if (bytes == null) { Toast.makeText(context, "Bill file is phone par nahi hai, pehle sync karen", Toast.LENGTH_LONG).show(); return }
    val dir = File(context.cacheDir, "shared").apply { mkdirs() }
    val file = File(dir, att.name.ifBlank { "bill" })
    file.writeBytes(bytes)
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, att.mime); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try { context.startActivity(intent) } catch (e: Exception) {
        Toast.makeText(context, "File kholne wali app nahi mili", Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun ReceiptDialog(h: Holder, state: LedgerState, party: Party, entry: Entry, prev: Long, result: Long, onClose: () -> Unit) {
    val context = LocalContext.current
    val lines = receiptLines(state.shop, party, entry, prev, result)
    AlertDialog(onDismissRequest = onClose, title = { Text("Receipt") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { lines.forEach { Text(it, fontSize = 14.sp) } } },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = {
                    shareBytes(context, makePdf(lines, "Receipt — ${party.name}"),
                        "receipt-${entry.id.take(8)}.pdf", "application/pdf", "Receipt bhejen (WhatsApp)")
                }, Modifier.fillMaxWidth()) { Text("PDF share / WhatsApp") }
                OutlinedButton(onClick = { printLines(h, context, lines) }, Modifier.fillMaxWidth()) {
                    Text("Thermal print")
                }
                TextButton(onClick = onClose, Modifier.fillMaxWidth()) { Text("Band karen") }
            }
        }, dismissButton = {})
}

fun printLines(h: Holder, context: android.content.Context, lines: List<String>) {
    val transport = h.store.meta("printerTransport") ?: "Bluetooth"
    val width = (h.store.meta("printerWidth") ?: "80").toIntOrNull() ?: 80
    val feed = (h.store.meta("printerFeed") ?: "2").toIntOrNull() ?: 2
    val cut = h.store.meta("printerCut") == "1"
    val data = ThermalPrinter.escPos(lines, width, feed, cut)
    h.runAsync("print") {
        when (transport) {
            "Wi-Fi" -> ThermalPrinter.printWifi(h.store.meta("printerIp") ?: throw IllegalStateException("Printer IP Settings mein likhen"), 9100, data)
            "USB" -> ThermalPrinter.printUsb(context, data)
            else -> ThermalPrinter.printBluetooth(context,
                h.store.meta("printerAddress") ?: throw IllegalStateException("Bluetooth printer Settings mein chunen"), data)
        }
        "Print ho gaya"
    }
}

@Composable
fun ScheduleDialog(h: Holder, presetPartyId: String?, existing: Schedule? = null, onClose: () -> Unit) {
    val state = h.state()
    var partyId by remember { mutableStateOf(existing?.partyId ?: presetPartyId ?: state.parties.values.firstOrNull { !it.deleted }?.id ?: "") }
    var date by remember { mutableStateOf(existing?.date ?: today()) }
    var amount by remember { mutableStateOf(existing?.amount?.let { (it / 100.0).toString() } ?: "") }
    var note by remember { mutableStateOf(existing?.note ?: "") }
    var recurrence by remember { mutableStateOf(existing?.recurrence ?: "NONE") }
    val context = LocalContext.current
    AlertDialog(onDismissRequest = onClose, title = { Text("Visit schedule") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Party chunen", fontWeight = FontWeight.Bold)
                state.parties.values.filter { !it.deleted && !it.archived }.forEach { p ->
                    Row(Modifier.clickable { partyId = p.id }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(partyId == p.id, { partyId = p.id }); Text(p.name)
                    }
                }
                OutlinedTextField(date, { date = it }, label = { Text("Date (YYYY-MM-DD) *") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(amount, { amount = it }, label = { Text("Expected amount Rs (optional)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it }, label = { Text("Note") }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("NONE" to "Ek dafa", "WEEKLY" to "Har hafta", "MONTHLY" to "Har mahina").forEach { (v, label) ->
                        FilterChip(recurrence == v, { recurrence = v }, label = { Text(label, fontSize = 12.sp) })
                    }
                }
                Text("Schedule sirf reminder hai — balance nahi badlega.", color = Color.Gray, fontSize = 13.sp)
            }
        },
        confirmButton = {
            Button(onClick = {
                if (partyId.isBlank()) { Toast.makeText(context, "Party chunen", Toast.LENGTH_SHORT).show(); return@Button }
                try { LocalDate.parse(date) } catch (e: Exception) {
                    Toast.makeText(context, "Date sahi likhen", Toast.LENGTH_SHORT).show(); return@Button
                }
                val amt = if (amount.isBlank()) null else parsePaisa(amount)
                if (amount.isNotBlank() && (amt == null || amt < 0)) {
                    Toast.makeText(context, "Amount ghalat hai", Toast.LENGTH_SHORT).show(); return@Button
                }
                val payload = JSONObject().put("scheduleId", existing?.id ?: uid())
                    .put("date", date).put("note", note.trim()).put("recurrence", recurrence)
                    .put("status", "PENDING")
                if (amt == null) payload.put("amount", JSONObject.NULL) else payload.put("amount", amt)
                h.emit("schedule_upsert", partyId, date, payload)
                onClose()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } })
}

@Composable
fun ScheduleScreen(h: Holder, openParty: (String) -> Unit) {
    val state = h.state()
    var showAdd by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<Schedule?>(null) }
    var payFor by remember { mutableStateOf<Schedule?>(null) }
    val list = state.schedules.values.filter { it.status == "PENDING" }
        .sortedWith(compareBy<Schedule>({ it.date }, { state.parties[it.partyId]?.name ?: "" }))
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Schedule / Visits", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Button(onClick = { showAdd = true }) { Text("+ Schedule") }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (list.isEmpty()) item { Text("Koi visit schedule nahi hai.", color = Color.Gray) }
            items(list) { s ->
                val party = state.parties[s.partyId]
                SectionCard {
                    Row(Modifier.clickable { party?.let { openParty(it.id) } }) {
                        Column(Modifier.weight(1f)) {
                            Text(party?.name ?: "Party", fontWeight = FontWeight.Bold)
                            Text(s.date + (if (s.date < today()) " · guzar gaya" else if (s.date == today()) " · AAJ" else "") +
                                (s.amount?.let { " · ${fmt(it)}" } ?: "") +
                                (if (s.recurrence != "NONE") " · ${s.recurrence}" else ""),
                                color = if (s.date <= today()) RedPay else Color.Gray)
                            if (s.note.isNotBlank()) Text(s.note, fontSize = 13.sp)
                        }
                        party?.let { BalanceText(state.balance(it.id)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { payFor = s }) { Text("Paise diye") }
                        OutlinedButton(onClick = { finishSchedule(h, s, "VISITED") }) { Text("Aa gaya") }
                        OutlinedButton(onClick = { edit = s }) { Text("Date badlen") }
                        OutlinedButton(onClick = { finishSchedule(h, s, "DISMISSED") }) { Text("Dismiss") }
                    }
                }
            }
        }
    }
    if (showAdd) ScheduleDialog(h, null) { showAdd = false }
    edit?.let { ScheduleDialog(h, it.partyId, it) { edit = null } }
    payFor?.let { s ->
        val party = state.parties[s.partyId]
        if (party != null) EntryDialog(h, party, EntryType.PAYMENT, s.amount) { payFor = null }
        else payFor = null
    }
}

fun finishSchedule(h: Holder, s: Schedule, status: String) {
    h.emit("schedule_upsert", s.partyId, s.date, JSONObject()
        .put("scheduleId", s.id).put("status", status))
    if (s.recurrence != "NONE") {
        val next = try {
            val d = LocalDate.parse(s.date)
            if (s.recurrence == "WEEKLY") d.plusWeeks(1) else d.plusMonths(1)
        } catch (e: Exception) { null }
        if (next != null) {
            val payload = JSONObject().put("scheduleId", uid()).put("date", next.toString())
                .put("note", s.note).put("recurrence", s.recurrence).put("status", "PENDING")
            if (s.amount == null) payload.put("amount", JSONObject.NULL) else payload.put("amount", s.amount)
            h.emit("schedule_upsert", s.partyId, next.toString(), payload)
        }
    }
}

@Composable
fun ReportsScreen(h: Holder) {
    val state = h.state()
    val context = LocalContext.current
    var from by remember { mutableStateOf(today().substring(0, 8) + "01") }
    var to by remember { mutableStateOf(today()) }
    val valid = try { LocalDate.parse(from); LocalDate.parse(to); from <= to } catch (e: Exception) { false }
    Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Reports", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(from, { from = it }, label = { Text("From date") }, modifier = Modifier.weight(1f))
            OutlinedTextField(to, { to = it }, label = { Text("To date") }, modifier = Modifier.weight(1f))
        }
        if (!valid) Text("Date sahi likhen (From, To se pehle ho).", color = RedPay)
        else {
            SectionCard { reportLines(state, from, to).forEach { Text(it, fontSize = 14.sp) } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    shareBytes(context, makePdf(reportLines(state, from, to), "Moosa Khata Report"),
                        "moosa-khata-report-$from-$to.pdf", "application/pdf", "Report PDF bhejen")
                }, Modifier.weight(1f)) { Text("PDF share") }
                OutlinedButton(onClick = {
                    shareBytes(context, reportCsv(state, from, to).toByteArray(Charsets.UTF_8),
                        "moosa-khata-$from-$to.csv", "text/csv", "CSV share")
                }, Modifier.weight(1f)) { Text("CSV share") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    shareBytes(context, makeXlsx(reportRows(state, from, to)),
                        "moosa-khata-$from-$to.xlsx",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "Excel share")
                }, Modifier.weight(1f)) { Text("Excel (.xlsx) share") }
            }
        }
    }
}

@Composable
fun SettingsScreen(h: Holder) {
    val state = h.state()
    val context = LocalContext.current
    var shopName by remember { mutableStateOf(state.shop.name) }
    var shopAddress by remember { mutableStateOf(state.shop.address) }
    var shopPhone by remember { mutableStateOf(state.shop.phone) }
    var userName by remember { mutableStateOf(h.authorName) }
    var ghOwner by remember { mutableStateOf(h.store.meta("ghOwner") ?: "OWESISTUDIO") }
    var ghRepo by remember { mutableStateOf(h.store.meta("ghRepo") ?: "moosa-khata-data") }
    var ghBranch by remember { mutableStateOf(h.store.meta("ghBranch") ?: "main") }
    var ghToken by remember { mutableStateOf("") }
    var transport by remember { mutableStateOf(h.store.meta("printerTransport") ?: "Bluetooth") }
    var width by remember { mutableStateOf(h.store.meta("printerWidth") ?: "80") }
    var feed by remember { mutableStateOf(h.store.meta("printerFeed") ?: "2") }
    var cut by remember { mutableStateOf(h.store.meta("printerCut") == "1") }
    var printerIp by remember { mutableStateOf(h.store.meta("printerIp") ?: "") }
    val btPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            val key = h.workspaceKey()
            if (key == null) Toast.makeText(context, "Workspace key nahi hai", Toast.LENGTH_SHORT).show()
            else h.runAsync("backup") {
                val bytes = Backup.export(h.store, key, h.workspaceId)
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                h.store.setMeta("lastBackup", System.currentTimeMillis().toString())
                "Encrypted backup save ho gaya"
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val key = h.workspaceKey()
            if (key == null) Toast.makeText(context, "Workspace key nahi hai", Toast.LENGTH_SHORT).show()
            else h.runAsync("restore") {
                val bytes = context.contentResolver.openInputStream(uri)?.readBytes()
                    ?: throw IllegalStateException("File parhi nahi gayi")
                val preview = Backup.preview(bytes, key)
                Backup.restoreMerge(h.store, bytes, key) +
                    " (backup mein ${preview.eventCount} records thay)"
            }
        }
    }
    Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Settings", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        SectionCard {
            Text("Dokan (optional — khali ho to receipt par jagah nahi legi)", fontWeight = FontWeight.Bold)
            OutlinedTextField(shopName, { shopName = it }, label = { Text("Shop name") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(shopAddress, { shopAddress = it }, label = { Text("Address") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(shopPhone, { shopPhone = it }, label = { Text("Phone") }, modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                h.emit("shop_settings", "", today(), JSONObject().put("name", shopName.trim())
                    .put("address", shopAddress.trim()).put("phone", shopPhone.trim()))
                Toast.makeText(context, "Save ho gaya", Toast.LENGTH_SHORT).show()
            }) { Text("Save") }
        }
        SectionCard {
            Text("User", fontWeight = FontWeight.Bold)
            OutlinedTextField(userName, { userName = it }, label = { Text("Aap ka naam (har entry par ayega)") }, modifier = Modifier.fillMaxWidth())
            Text("Role: ${h.role} · Device: ${h.deviceId.take(8)}", color = Color.Gray, fontSize = 13.sp)
            Button(onClick = { h.store.setMeta("authorName", userName.trim()); h.refresh() }) { Text("Naam save karo") }
        }
        SectionCard {
            Text("GitHub encrypted sync", fontWeight = FontWeight.Bold)
            Text("Private data repo mein sirf encrypted files jati hain. Har user apna fine-grained token lagaye (sirf data repo, Contents read/write). Token phone mein encrypted save hota hai, APK mein nahi.",
                color = Color.Gray, fontSize = 13.sp)
            OutlinedTextField(ghOwner, { ghOwner = it }, label = { Text("GitHub owner") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(ghRepo, { ghRepo = it }, label = { Text("Private data repo") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(ghBranch, { ghBranch = it }, label = { Text("Branch") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(ghToken, { ghToken = it }, label = { Text("Apna GitHub token (naya likhen to badlega)") }, modifier = Modifier.fillMaxWidth())
            val pending = remember(h.tick) { h.store.pendingEvents().size }
            val lastSync = h.store.meta("lastSync")?.toLongOrNull()
            Text("Pending: $pending · Last sync: ${lastSync?.let { java.util.Date(it).toString() } ?: "kabhi nahi"}",
                fontSize = 13.sp)
            h.store.meta("lastSyncError")?.takeIf { it.isNotBlank() }?.let {
                Text("Last error: $it", color = RedPay, fontSize = 13.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    h.store.setMeta("ghOwner", ghOwner.trim()); h.store.setMeta("ghRepo", ghRepo.trim())
                    h.store.setMeta("ghBranch", ghBranch.trim().ifBlank { "main" })
                    if (ghToken.isNotBlank()) { h.secrets.put("ghToken", ghToken.trim().toByteArray(Charsets.UTF_8)); ghToken = "" }
                    Toast.makeText(context, "Sync settings save ho gayin", Toast.LENGTH_SHORT).show(); h.refresh()
                }) { Text("Save") }
                OutlinedButton(onClick = { doSync(h) }) { Text("Abhi sync karo") }
            }
            if (h.khataCode.isNotBlank()) {
                Text("Khata code: ${h.khataCode}", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Navy)
                Text("Doosre bande ko yehi code do — woh app mein \"Maujooda khata join karein\" par ye code likhega to wohi khata khul jayega. Ghair ko na do, code hi chabi hai.",
                    color = Color.Gray, fontSize = 13.sp)
                OutlinedButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT,
                            "Moosa Khata join karo. App kholo, \"Maujooda khata join karein\" dabao aur ye code likho: ${h.khataCode}")
                    }
                    context.startActivity(Intent.createChooser(send, "Khata code bhejen"))
                }) { Text("Code share karo") }
            }
        }
        SectionCard {
            Text("Encrypted backup (GitHub se alag)", fontWeight = FontWeight.Bold)
            Text("Backup file encrypted hai; wohi khata code chahye hoga jo khata banate waqt rakha tha. Phone se bahar bhi copy rakhen.", color = Color.Gray, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { exportLauncher.launch("moosa-khata-backup-${today()}.mkbackup") }) { Text("Backup export") }
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) { Text("Restore (merge)") }
            }
        }
        SectionCard {
            Text("Thermal printer (58 / 80 mm)", fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Bluetooth", "Wi-Fi", "USB").forEach { t ->
                    FilterChip(transport == t, { transport = t }, label = { Text(t, fontSize = 12.sp) })
                }
                listOf("58", "80").forEach { w ->
                    FilterChip(width == w, { width = w }, label = { Text("$w mm", fontSize = 12.sp) })
                }
            }
            if (transport == "Bluetooth") {
                OutlinedButton(onClick = { btPerm.launch(Manifest.permission.BLUETOOTH_CONNECT); h.refresh() }) {
                    Text("Bluetooth permission / list refresh")
                }
                ThermalPrinter.pairedBluetooth(context).forEach { (name, address) ->
                    Row(Modifier.clickable {
                        h.store.setMeta("printerAddress", address); h.refresh()
                        Toast.makeText(context, "$name select ho gaya", Toast.LENGTH_SHORT).show()
                    }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(h.store.meta("printerAddress") == address, null)
                        Text("$name ($address)", fontSize = 13.sp)
                    }
                }
                Text("Printer pehle phone ki Bluetooth settings se pair karen.", color = Color.Gray, fontSize = 12.sp)
            }
            if (transport == "Wi-Fi") OutlinedTextField(printerIp, { printerIp = it },
                label = { Text("Printer IP (port 9100)") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(feed, { feed = it }, label = { Text("Aakhir mein feed lines (kam rakhen, masalan 2)") }, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(cut, { cut = it }); Text("Auto-cut (sirf cutter walay printer par)")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    h.store.setMeta("printerTransport", transport); h.store.setMeta("printerWidth", width)
                    h.store.setMeta("printerFeed", feed); h.store.setMeta("printerCut", if (cut) "1" else "0")
                    h.store.setMeta("printerIp", printerIp.trim())
                    Toast.makeText(context, "Printer settings save ho gayin", Toast.LENGTH_SHORT).show()
                }) { Text("Save") }
                OutlinedButton(onClick = {
                    h.store.setMeta("printerTransport", transport); h.store.setMeta("printerWidth", width)
                    h.store.setMeta("printerFeed", feed); h.store.setMeta("printerCut", if (cut) "1" else "0")
                    h.store.setMeta("printerIp", printerIp.trim())
                    printLines(h, context, listOf("Moosa Khata", "Test print", "Width: $width mm", "Roll yahin rukna chahye."))
                }) { Text("Test print") }
            }
        }
        SectionCard {
            Text("Fingerprint lock", fontWeight = FontWeight.Bold)
            var bioLock by remember { mutableStateOf(h.store.meta("biometricLock") == "1") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(bioLock, { on ->
                    if (on && !biometricAvailable(context)) {
                        Toast.makeText(context, "Phone par fingerprint/PIN set nahi hai", Toast.LENGTH_LONG).show()
                    } else { bioLock = on; h.store.setMeta("biometricLock", if (on) "1" else "0") }
                })
                Spacer(Modifier.width(8.dp)); Text("App khulte hi fingerprint mange")
            }
            var autoBk by remember { mutableStateOf(h.store.meta("autoBackup") != "0") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(autoBk, { autoBk = it; h.store.setMeta("autoBackup", if (it) "1" else "0") })
                Spacer(Modifier.width(8.dp)); Text("Rozana encrypted auto-backup (phone ke andar)")
            }
            h.store.meta("lastAutoBackup")?.toLongOrNull()?.let {
                Text("Aakhri auto-backup: ${java.util.Date(it)}", color = Color.Gray, fontSize = 13.sp)
            }
        }
        SectionCard {
            Text("Audit history (aakhri 50 tabdeeliyan)", fontWeight = FontWeight.Bold)
            val events = remember(h.tick) { h.store.allEvents().sortedByDescending { it.createdAt }.take(50) }
            if (events.isEmpty()) Text("Abhi kuch nahi.", color = Color.Gray, fontSize = 13.sp)
            events.forEach { e ->
                Text("${java.util.Date(e.createdAt)} · ${e.type} · ${e.authorName.ifBlank { "?" }} · ${e.effectiveDate}",
                    fontSize = 12.sp, color = Navy)
            }
        }
        Text("Moosa Khata v1.1.0 · Bright mode · Data phone mein SQLite, sync encrypted.", color = Color.Gray, fontSize = 12.sp)
    }
}
