package com.owesistudio.moosakhata

import android.Manifest
import android.content.Intent
import android.os.Bundle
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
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
    fun state(): LedgerState { tick; return store.state(workspaceId) }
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
                val pending = remember(h.tick) { store.pendingEvents(h.workspaceId).size }
                if (pending > 0) Text("$pending pending", color = RedPay, fontSize = 13.sp)
                if (h.busy) { Spacer(Modifier.width(8.dp)); CircularProgressIndicator(Modifier.size(18.dp)) }
                // Settings tab nahi hai — ooper right, naram gole ke andar saaf gear.
                // Gola is liye ke icon akela latka hua na lage, professional lage.
                val settingsOn = tab == "Settings"
                Box(
                    Modifier.size(42.dp)
                        .background(if (settingsOn) Color(0xFFDFF3F0) else Color(0xFFF0F4F5), CircleShape)
                        .border(1.dp, if (settingsOn) Teal.copy(alpha = 0.35f) else BorderLight, CircleShape)
                        .clickable { tab = "Settings"; selectedParty = null },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(if (settingsOn) Icons.Filled.Settings else Icons.Outlined.Settings,
                        contentDescription = "Settings",
                        tint = if (settingsOn) Teal else Navy,
                        modifier = Modifier.size(22.dp))
                }
            }
        },
        bottomBar = {
            // Professional tab icons (2026-12-24): chuna hua tab bhara hua icon +
            // halka sabz gola, baqi saaf outline icon. Naam ek line, kabhi nahi katega.
            NavigationBar(containerColor = Color.White, tonalElevation = 0.dp) {
                listOf(
                    Triple("Home", Icons.Filled.Home, Icons.Outlined.Home),
                    Triple("Suppliers", Icons.Filled.Storefront, Icons.Outlined.Storefront),
                    Triple("Reports", Icons.Filled.Assessment, Icons.Outlined.Assessment)
                ).forEach { (name, filled, outlined) ->
                    val selected = tab == name
                    NavigationBarItem(
                        selected = selected,
                        onClick = { tab = name; if (name != "Suppliers") selectedParty = null },
                        icon = {
                            Icon(if (selected) filled else outlined, contentDescription = name,
                                modifier = Modifier.size(26.dp))
                        },
                        label = {
                            Text(name, fontSize = 11.sp, maxLines = 1, softWrap = false,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Teal,
                            selectedTextColor = Navy,
                            indicatorColor = Color(0xFFDFF3F0),
                            unselectedIconColor = GrayText,
                            unselectedTextColor = GrayText
                        )
                    )
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
          AnimatedContent(tab, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "tab") { currentTab ->
            when (currentTab) {
                "Home" -> HomeScreen(h, goSuppliers = { tab = "Suppliers" })
                "Suppliers" -> PartiesScreen(h, selectedParty, { selectedParty = it })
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
            icon = Icons.Outlined.Storefront,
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
                "create" -> "Yehi code doosre bandon ko dena hai."
                "join" -> "Owner ka code likho, wohi khata khul jayega."
                else -> "Apna purana code likho."
            },
            fontSize = 15.sp, lineHeight = 21.sp, color = GrayText
        )
        OutlinedTextField(name, { name = it }, label = { Text("Aap ka naam") },
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(code, { code = it },
            label = {
                Text(when (step) {
                    "create" -> "Apna code banao"
                    "join" -> "Khata code (owner se lo)"
                    else -> "Apna purana code"
                })
            },
            placeholder = { if (step == "create") Text("masalan moosa-store") },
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
    h.store.meta("ghOwner")?.ifBlank { "dev-faisal-aziz" } ?: "dev-faisal-aziz",
    h.store.meta("ghRepo")?.ifBlank { "moosa-khata-data" } ?: "moosa-khata-data",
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


// ---- Redesign 2026-12-24: proper empty states, minimal bright ----
// Khaali screen par sirf gray text nahi: icon gola + saaf title + ek line + button.
@Composable
fun EmptyState(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(
        Modifier.fillMaxWidth()
            .background(Color.White, RoundedCornerShape(20.dp))
            .border(1.dp, BorderLight, RoundedCornerShape(20.dp))
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(Modifier.size(64.dp).background(Color(0xFFE0F2F0), CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = Teal, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Navy, textAlign = TextAlign.Center)
        Text(subtitle, fontSize = 14.sp, lineHeight = 19.sp, color = GrayText, textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(8.dp))
            Button(onClick = onAction, Modifier.height(48.dp), shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 22.dp)) {
                Text(actionLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
fun SectionTitle(title: String, count: Int? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Navy, modifier = Modifier.weight(1f))
        if (count != null) {
            Box(Modifier.background(Color(0xFFE0F2F0), RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 3.dp)) {
                Text("$count", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Teal)
            }
        }
    }
}

@Composable
fun SupplierAvatar(name: String) {
    Box(Modifier.size(46.dp).background(Color(0xFFE0F2F0), CircleShape),
        contentAlignment = Alignment.Center) {
        Text(name.trim().take(1).uppercase().ifBlank { "?" },
            fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Teal)
    }
}

@Composable
fun SupplierRow(name: String, subtitle: String, balance: Long, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .background(Color.White, RoundedCornerShape(16.dp))
            .border(1.dp, BorderLight, RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SupplierAvatar(name)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Ink,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, fontSize = 13.sp, lineHeight = 17.sp, color = GrayText,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(fmtAbs(balance), fontSize = 15.sp, fontWeight = FontWeight.Bold,
                color = when { balance > 0 -> RedPay; balance < 0 -> Teal; else -> GrayText }, maxLines = 1, softWrap = false)
            Text(when { balance > 0 -> "Dene hain"; balance < 0 -> "Lene hain"; else -> "Clear" },
                fontSize = 12.sp, color = GrayText)
        }
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = GrayText)
    }
}


// ---- Date choose karna hai, likhna nahi (2026-12-24) ----
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(label: String, value: String, modifier: Modifier = Modifier, onChange: (String) -> Unit) {
    var show by remember { mutableStateOf(false) }
    Column(modifier) {
        Text(label, fontSize = 12.sp, color = GrayText)
        Spacer(Modifier.height(4.dp))
        Row(
            Modifier.fillMaxWidth().height(54.dp)
                .border(1.dp, Color(0xFFB9C4CC), RoundedCornerShape(14.dp))
                .clickable { show = true }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(prettyDate(value), fontSize = 15.sp, color = Ink, modifier = Modifier.weight(1f),
                maxLines = 1, softWrap = false)
            Icon(Icons.Outlined.CalendarMonth, contentDescription = "Date chunen", tint = Teal)
        }
    }
    if (show) {
        val initial = try {
            LocalDate.parse(value).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        } catch (e: Exception) { System.currentTimeMillis() }
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = initial)
        DatePickerDialog(
            onDismissRequest = { show = false },
            confirmButton = {
                Button(onClick = {
                    pickerState.selectedDateMillis?.let { ms ->
                        onChange(Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString())
                    }
                    show = false
                }) { Text("Theek hai") }
            },
            dismissButton = { TextButton(onClick = { show = false }) { Text("Cancel") } }
        ) { DatePicker(state = pickerState, showModeToggle = false) }
    }
}

/** Audit history user ki zaban mein — schedule_upsert jaisi technical baat nahi. */
fun auditLabel(type: String): String = when (type) {
    "party_upsert" -> "Supplier ki tafseel badli"
    "entry" -> "Nayi entry dali"
    "entry_void" -> "Entry correction (void)"
    "attachment_remove" -> "Bill file hatayi"
    "schedule_upsert" -> "Aane ka din set kiya"
    "shop_settings" -> "Dokan ki tafseel badli"
    else -> "Tabdeeli"
}

fun auditTime(createdAt: Long): String {
    val f = java.text.SimpleDateFormat("d MMM, h:mm a", java.util.Locale.ENGLISH)
    return f.format(java.util.Date(createdAt))
}

/** Paise den: party par click, amount likho, bas. */
@Composable
fun PayDialog(h: Holder, party: Party, presetAmount: Long?, onClose: () -> Unit) {
    val state = h.state()
    val balance = state.balance(party.id)
    var amount by remember {
        mutableStateOf(presetAmount?.takeIf { it > 0 }?.let { (it / 100.0).toString() } ?: "")
    }
    var info by remember { mutableStateOf("") }
    val context = LocalContext.current
    AlertDialog(onDismissRequest = onClose,
        title = { Text("Paise den — ${party.name}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Ab dene hain: ${fmtAbs(balance)}", fontSize = 15.sp, color = Navy,
                    fontWeight = FontWeight.SemiBold)
                OutlinedTextField(amount, { amount = it }, label = { Text("Kitne paise diye? Rs") },
                    singleLine = true, shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(info, { info = it },
                    label = { Text("Additional info (optional)") },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth())
                val amt = parsePaisa(amount)
                if (amt != null && amt > balance && balance > 0) {
                    Text("Zyada diye to baqi lene hain mein chala jayega.",
                        fontSize = 13.sp, color = GrayText)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val amt = parsePaisa(amount)
                if (amt == null || amt <= 0) {
                    Toast.makeText(context, "Amount sahi likhen", Toast.LENGTH_SHORT).show(); return@Button
                }
                h.emit("entry", party.id, today(), JSONObject()
                    .put("entryType", EntryType.PAYMENT.name).put("amount", amt)
                    .put("note", info.trim()))
                Toast.makeText(context, "${party.name} ko ${fmt(amt)} de diye", Toast.LENGTH_SHORT).show()
                onClose()
            }, shape = RoundedCornerShape(14.dp)) {
                Text("Paise de diye", maxLines = 1, softWrap = false)
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } })
}

/** Compact pill search — pehle wala bada dabba lagta tha (2026-12-24). */
@Composable
fun SupplierSearchField(query: String, onQuery: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(query, onQuery,
        placeholder = { Text("Supplier search karein", fontSize = 14.sp, color = GrayText) },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null,
            tint = GrayText, modifier = Modifier.size(20.dp)) },
        trailingIcon = if (query.isNotEmpty()) {
            { IconButton(onClick = { onQuery("") }, Modifier.size(36.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Saaf karo",
                    tint = GrayText, modifier = Modifier.size(18.dp)) } }
        } else null,
        singleLine = true, shape = RoundedCornerShape(50),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
            focusedBorderColor = Teal, unfocusedBorderColor = BorderLight,
            focusedTextColor = Ink, unfocusedTextColor = Ink),
        modifier = modifier.height(52.dp))
}

@Composable
fun HomeScreen(h: Holder, goSuppliers: () -> Unit) {
    // Home spec (2026-12-24): ooper kul dene/lene, search bar, neeche nazdeeq
    // aane walay supplier (naam + us din kitne dene + chota total).
    // Party par click -> amount likho -> bas.
    val state = h.state()
    val active = state.parties.values.filter { !it.deleted && !it.archived }
    var query by remember { mutableStateOf("") }
    var showParty by remember { mutableStateOf(false) }
    var payFor by remember { mutableStateOf<Pair<Party, Long?>?>(null) }

    data class Upcoming(val party: Party, val date: LocalDate, val amount: Long)
    val upcoming = active.mapNotNull { party ->
        val visit = nextVisitDate(party)
        val sched = state.schedules.values
            .filter { it.partyId == party.id && it.status == "PENDING" }
            .minByOrNull { it.date }
        val schedDate = sched?.let { try { LocalDate.parse(it.date) } catch (e: Exception) { null } }
        val date = listOfNotNull(visit, schedDate).minOrNull() ?: return@mapNotNull null
        val bal = state.balance(party.id)
        val amount = if (bal > 0) bal else (sched?.amount ?: 0L)
        Upcoming(party, date, amount)
    }.sortedWith(compareBy<Upcoming>({ it.date }, { -it.amount }))
    val upcomingTotal = upcoming.sumOf { it.amount }
    val searchResults = if (query.isBlank()) emptyList() else active
        .filter { it.name.contains(query, true) || it.phone.contains(query) || it.notes.contains(query, true) }
        .sortedBy { it.name.lowercase() }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = Navy)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Kul dene hain", color = Color(0xFFB9CFDE), fontSize = 14.sp)
                    Text(fmt(state.grossPayable()), color = Color.White, fontSize = 34.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f)
                            .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text("Kul lene hain", color = Color(0xFFB9CFDE), fontSize = 12.sp, maxLines = 1)
                            Text(fmt(state.grossReceivable()), color = Color.White, fontSize = 16.sp,
                                fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                        Column(Modifier.weight(1f)
                            .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text("Suppliers", color = Color(0xFFB9CFDE), fontSize = 12.sp, maxLines = 1)
                            Text("${active.size}", color = Color.White, fontSize = 16.sp,
                                fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                SupplierSearchField(query, { query = it }, Modifier.weight(1f))
                Button(onClick = { showParty = true }, Modifier.size(52.dp),
                    shape = RoundedCornerShape(50), contentPadding = PaddingValues(0.dp)) {
                    Icon(Icons.Default.Add, contentDescription = "Naya Supplier")
                }
            }
        }
        if (query.isNotBlank()) {
            item { SectionTitle("Search ka result", searchResults.size) }
            if (searchResults.isEmpty()) item {
                EmptyState(Icons.Outlined.Search, "Kuch nahi mila",
                    "\"$query\" naam wala koi supplier nahi hai.",
                    "Search saaf karo") { query = "" }
            }
            items(searchResults) { party ->
                SupplierRow(party.name,
                    listOf(visitLabel(party), party.phone, party.notes)
                        .firstOrNull { it.isNotBlank() } ?: "Paise dene ke liye dabayen",
                    state.balance(party.id)) {
                    payFor = party to state.balance(party.id).takeIf { it > 0 }
                }
            }
        } else if (active.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Outlined.Storefront,
                    title = "Abhi koi supplier nahi hai",
                    subtitle = "Pehla supplier add karein, hisaab yahin se shuru hoga.",
                    actionLabel = "+ Naya Supplier",
                    onAction = { showParty = true }
                )
            }
        } else {
            item { SectionTitle("Nazdeeq aane walay", upcoming.size) }
            if (upcoming.isEmpty()) {
                item {
                    EmptyState(Icons.Outlined.CalendarMonth, "Kisi ka din set nahi hai",
                        "Supplier banate waqt us ke aane ka din choose karein, woh yahan nazdeeq ke hisaab se dikhega.",
                        "Sab Suppliers") { goSuppliers() }
                }
            } else {
                item {
                    Row(Modifier.fillMaxWidth()
                        .background(Color(0xFFFFF3E0), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("In sab ko kul dene hain", fontSize = 14.sp, color = Navy,
                            modifier = Modifier.weight(1f), maxLines = 1, softWrap = false)
                        Text(fmt(upcomingTotal), fontSize = 15.sp, fontWeight = FontWeight.Bold,
                            color = RedPay, maxLines = 1, softWrap = false)
                    }
                }
                items(upcoming) { up ->
                    Row(
                        Modifier.fillMaxWidth()
                            .background(Color.White, RoundedCornerShape(16.dp))
                            .border(1.dp, BorderLight, RoundedCornerShape(16.dp))
                            .clickable { payFor = up.party to up.amount.takeIf { it > 0 } }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SupplierAvatar(up.party.name)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(up.party.name, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                                color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(relativeDateLabel(up.date) +
                                if (visitLabel(up.party).isNotBlank()) " · ${visitLabel(up.party)}" else "",
                                fontSize = 13.sp, color = GrayText,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(fmt(up.amount), fontSize = 15.sp, fontWeight = FontWeight.Bold,
                                color = RedPay, maxLines = 1, softWrap = false)
                            Box(Modifier.background(Color(0xFFE0F2F0), RoundedCornerShape(50))
                                .padding(horizontal = 10.dp, vertical = 3.dp)) {
                                Text("Paise den", fontSize = 12.sp, fontWeight = FontWeight.Bold,
                                    color = Teal, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(4.dp)) }
    }
    if (showParty) PartyDialog(h, null) { showParty = false }
    payFor?.let { (party, preset) -> PayDialog(h, party, preset) { payFor = null } }
}

/**
 * Weekly selector — 7 alag buttons nahi (FAISAL 2026-12-24: sahi nahi lag rahe).
 * Ek hi week-rail: MON..SUN ek line mein, har din ke neeche us din ki agli
 * date bhi, taake choose karte waqt pata ho agli bar kab aayega. Chuna hua
 * din poora teal khana ban jata hai, aaj wale din ke neeche chota nuqta.
 */
@Composable
fun WeekDayRail(selected: Int, onSelect: (Int) -> Unit) {
    val todayDow = LocalDate.now().dayOfWeek.value
    Row(
        Modifier.fillMaxWidth()
            .background(Color(0xFFF0F4F5), RoundedCornerShape(18.dp))
            .border(1.dp, BorderLight, RoundedCornerShape(18.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        WEEK_DAYS_SHORT.forEachIndexed { i, label ->
            val d = i + 1
            val on = selected == d
            Column(
                Modifier.weight(1f)
                    .background(if (on) Teal else Color.Transparent, RoundedCornerShape(14.dp))
                    .clickable { onSelect(d) }
                    .padding(vertical = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(label, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    color = if (on) Color.White.copy(alpha = 0.85f) else GrayText,
                    maxLines = 1, softWrap = false)
                Text("${nextWeeklyDate(d).dayOfMonth}", fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (on) Color.White else Ink, maxLines = 1, softWrap = false)
                Box(Modifier.size(4.dp).background(
                    when { on -> Color.White; d == todayDow -> Teal; else -> Color.Transparent },
                    CircleShape))
            }
        }
    }
}

/**
 * Monthly selector — sirf tareekh 1..31, gol calendar khane. Month/year
 * kabhi nahi likhna; agli date khud neeche dikh jati hai.
 */
@Composable
fun MonthDateCalendar(selected: Int, onSelect: (Int) -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .background(Color(0xFFF7FAFA), RoundedCornerShape(18.dp))
            .border(1.dp, BorderLight, RoundedCornerShape(18.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        (1..31).chunked(7).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { d ->
                    val on = selected == d
                    Box(
                        Modifier.weight(1f).height(40.dp)
                            .background(if (on) Teal else Color.Transparent, CircleShape)
                            .border(if (on) 0.dp else 1.dp,
                                if (on) Color.Transparent else BorderLight, CircleShape)
                            .clickable { onSelect(d) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("$d", fontSize = 14.sp,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                            color = if (on) Color.White else Ink, maxLines = 1, softWrap = false)
                    }
                }
                repeat(7 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
fun PartyDialog(h: Holder, existing: Party?, onClose: () -> Unit) {
    // Supplier spec (2026-12-24), tarteeb: Naam, Amount, Din, Additional info.
    // Weekly aata hai to din choose (Monday-Sunday), monthly aata hai to sirf
    // tareekh choose — month/year user kabhi nahi likhta.
    val state = h.state()
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var amount by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(existing?.visitKind ?: "") } // "" | WEEKLY | MONTHLY
    var day by remember { mutableStateOf(existing?.visitDay ?: 0) }
    var additional by remember { mutableStateOf(existing?.notes ?: "") }
    val context = LocalContext.current
    AlertDialog(onDismissRequest = onClose,
        title = { Text(if (existing == null) "Naya Supplier" else "Supplier edit karo") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Supplier ka naam *") },
                    singleLine = true, shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth())
                if (existing == null) {
                    OutlinedTextField(amount, { amount = it },
                        label = { Text("Amount — kitne dene hain? Rs") },
                        singleLine = true, shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth())
                } else {
                    Text("Ab dene hain: ${fmtAbs(state.balance(existing.id))}",
                        fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Navy)
                }
                Text("Supplier kab aata hai?", fontWeight = FontWeight.Bold, color = Navy)
                // Ek hi segmented track: Weekly / Monthly / No day.
                Row(
                    Modifier.fillMaxWidth()
                        .background(Color(0xFFF0F4F5), RoundedCornerShape(50))
                        .border(1.dp, BorderLight, RoundedCornerShape(50))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    listOf("WEEKLY" to "Weekly", "MONTHLY" to "Monthly", "" to "No day")
                        .forEach { (v, label) ->
                            val on = kind == v
                            Box(
                                Modifier.weight(1f)
                                    .background(if (on) Teal else Color.Transparent, RoundedCornerShape(50))
                                    .clickable { kind = v; if (v.isEmpty()) day = 0 }
                                    .padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(label, fontSize = 13.sp,
                                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                    color = if (on) Color.White else GrayText,
                                    maxLines = 1, softWrap = false)
                            }
                        }
                }
                if (kind == "WEEKLY") {
                    WeekDayRail(day) { day = it }
                    if (day in 1..7) Text("Every ${WEEK_DAYS[day - 1]} · agli bar " +
                        "${relativeDateLabel(nextWeeklyDate(day))} (${prettyDate(nextWeeklyDate(day))})",
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Teal)
                }
                if (kind == "MONTHLY") {
                    Text("Sirf tareekh choose karein.", fontSize = 13.sp, color = GrayText)
                    MonthDateCalendar(day) { day = it }
                    if (day in 1..31) Text("Monthly · ${ordinal(day)} · agli bar " +
                        "${relativeDateLabel(nextMonthlyDate(day))} (${prettyDate(nextMonthlyDate(day))})",
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Teal)
                }
                OutlinedTextField(additional, { additional = it },
                    label = { Text("Additional info (phone, address waghera)") },
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = {
                if (name.isBlank()) {
                    Toast.makeText(context, "Naam likhen", Toast.LENGTH_SHORT).show(); return@Button
                }
                if (kind == "WEEKLY" && day !in 1..7) {
                    Toast.makeText(context, "Din choose karein", Toast.LENGTH_SHORT).show(); return@Button
                }
                if (kind == "MONTHLY" && day !in 1..31) {
                    Toast.makeText(context, "Tareekh choose karein", Toast.LENGTH_SHORT).show(); return@Button
                }
                val opening = if (existing == null && amount.isNotBlank()) parsePaisa(amount) else 0L
                if (opening == null || opening < 0) {
                    Toast.makeText(context, "Amount sahi likhen", Toast.LENGTH_SHORT).show(); return@Button
                }
                val id = existing?.id ?: uid()
                h.emit("party_upsert", id, today(), JSONObject()
                    .put("name", name.trim()).put("notes", additional.trim())
                    .put("visitKind", kind).put("visitDay", if (kind.isEmpty()) 0 else day))
                if (existing == null && opening > 0) {
                    h.emit("entry", id, today(), JSONObject()
                        .put("entryType", EntryType.OPENING_PAYABLE.name).put("amount", opening))
                }
                // Schedule bhi wohi din par set — Schedule tab aur Home ek hi baat kahen.
                val pending = state.schedules.values
                    .filter { it.partyId == id && it.status == "PENDING" }
                if (kind.isEmpty()) {
                    pending.forEach { sch ->
                        h.emit("schedule_upsert", id, sch.date, JSONObject()
                            .put("scheduleId", sch.id).put("status", "DISMISSED"))
                    }
                } else {
                    val next = if (kind == "WEEKLY") nextWeeklyDate(day) else nextMonthlyDate(day)
                    val plan = when {
                        existing == null -> opening.takeIf { it > 0 }
                        else -> state.balance(id).takeIf { it > 0 }
                    }
                    val payload = JSONObject()
                        .put("scheduleId", pending.firstOrNull()?.id ?: uid())
                        .put("date", next.toString()).put("note", "")
                        .put("recurrence", kind).put("status", "PENDING")
                    if (plan == null) payload.put("amount", JSONObject.NULL)
                    else payload.put("amount", plan)
                    h.emit("schedule_upsert", id, next.toString(), payload)
                    pending.drop(1).forEach { sch ->
                        h.emit("schedule_upsert", id, sch.date, JSONObject()
                            .put("scheduleId", sch.id).put("status", "DISMISSED"))
                    }
                }
                onClose()
            }, shape = RoundedCornerShape(14.dp)) {
                Text("Save", maxLines = 1, softWrap = false)
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } })
}

// Simple entry (2026-12-24 ruling): Maal aya / Paise diye / Return par
// sirf amount + additional info. Type button se tay hai, date aaj ki khud
// lagti hai. Maal aya se is supplier ke dene hain barhte hain, Paise diye
// aur Return se usi supplier ke dene hain kam hote hain.
@Composable
fun EntryDialog(h: Holder, party: Party, type: EntryType, onClose: () -> Unit) {
    var amount by remember { mutableStateOf("") }
    var info by remember { mutableStateOf("") }
    val context = LocalContext.current
    val title = when (type) {
        EntryType.PURCHASE -> "Maal aya"
        EntryType.PAYMENT -> "Paise diye"
        EntryType.RETURN -> "Return"
        else -> type.label.substringBefore(" (")
    }
    val question = when (type) {
        EntryType.PURCHASE -> "Kitne amount ka maal aaya?"
        EntryType.PAYMENT -> "Kitne paise diye?"
        EntryType.RETURN -> "Kitne amount ka maal wapas kiya?"
        else -> "Amount"
    }
    AlertDialog(onDismissRequest = onClose,
        title = {
            Column {
                Text(party.name, fontSize = 13.sp, color = GrayText, fontWeight = FontWeight.SemiBold)
                Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Navy)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedTextField(amount, { amount = it },
                    label = { Text(question) }, prefix = { Text("Rs  ") },
                    placeholder = { Text("0") },
                    singleLine = true, shape = RoundedCornerShape(16.dp),
                    textStyle = LocalTextStyle.current.copy(fontSize = 22.sp, fontWeight = FontWeight.Bold),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(info, { info = it },
                    label = { Text("Additional info (optional)") },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = {
                val amt = parsePaisa(amount)
                if (amt == null || amt <= 0) {
                    Toast.makeText(context, "Amount sahi likhen", Toast.LENGTH_SHORT).show(); return@Button
                }
                h.emit("entry", party.id, today(), JSONObject()
                    .put("entryType", type.name).put("amount", amt)
                    .put("note", info.trim()))
                onClose()
            }, shape = RoundedCornerShape(14.dp)) { Text("Save", maxLines = 1, softWrap = false) }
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
    val all = state.parties.values.filter { !it.deleted }
    val parties = all
        .filter { it.name.contains(query, true) || it.phone.contains(query) }
        .filter {
            val b = state.balance(it.id)
            when (filter) {
                "Dene hain" -> b > 0; "Lene hain" -> b < 0; "Clear" -> b == 0L
                "Archive" -> it.archived; else -> !it.archived
            }
        }.sortedBy { it.name.lowercase() }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Suppliers", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Navy)
                Text("${all.count { !it.archived }} supplier", fontSize = 13.sp, color = GrayText)
            }
            Button(onClick = { showAdd = true }, Modifier.height(46.dp), shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 16.dp)) {
                Icon(Icons.Default.Add, contentDescription = null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Naya", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            }
        }
        SupplierSearchField(query, { query = it }, Modifier.fillMaxWidth())
        // Chips ek line mein scroll hongay — right wala chip kabhi katega/dabega nahi.
        Row(Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Sab", "Dene hain", "Lene hain", "Clear", "Archive").forEach { f ->
                FilterChip(filter == f, { filter = f },
                    label = { Text(when (f) { "Dene hain" -> "Dene"; "Lene hain" -> "Lene"; else -> f }, fontSize = 13.sp, maxLines = 1, softWrap = false) })
            }
        }
        if (parties.isEmpty()) {
            // Proper empty state: pehli bar alag, search/filter par alag.
            when {
                all.none { !it.archived } && query.isBlank() -> EmptyState(
                    Icons.Outlined.Storefront, "Abhi koi supplier nahi hai",
                    "Pehla supplier add karein, phir us ka poora hisaab yahan dikhega.",
                    "+ Naya Supplier") { showAdd = true }
                query.isNotBlank() -> EmptyState(
                    Icons.Outlined.Search, "Kuch nahi mila",
                    "\"$query\" naam ya phone wala koi supplier nahi hai.",
                    "Search saaf karo") { query = "" }
                else -> EmptyState(
                    Icons.Outlined.FilterList, "Is filter mein koi nahi",
                    "Doosra filter chunein ya naya supplier add karein.",
                    "Sab dikhao") { filter = "Sab" }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(parties) { p ->
                    SupplierRow(p.name,
                        when {
                            p.archived -> "Archive mein hai"
                            visitLabel(p).isNotBlank() -> visitLabel(p) +
                                (nextVisitDate(p)?.let { " · ${relativeDateLabel(it)}" } ?: "")
                            p.phone.isNotBlank() -> p.phone
                            p.notes.isNotBlank() -> p.notes
                            else -> "Din set nahi hai"
                        },
                        state.balance(p.id)) { select(p.id) }
                }
                item { Spacer(Modifier.height(4.dp)) }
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
    var showMenu by remember { mutableStateOf(false) }
    var showEdit by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var receiptEntry by remember { mutableStateOf<Triple<Entry, Long, Long>?>(null) }
    val running = state.running(party.id).reversed()
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            TextButton(onClick = back) { Text("‹ Sab suppliers") }
            // Naam ke saath ⋯ menu: Return / Edit / Statement PDF / Archive /
            // Delete yahan hain, taake card mein sirf 2 bade buttons rahen.
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(party.name, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Navy)
                    if (visitLabel(party).isNotBlank()) Text(
                        visitLabel(party) + (nextVisitDate(party)?.let {
                            " · agli bar ${relativeDateLabel(it)} (${prettyDate(it)})" } ?: ""),
                        color = Teal, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    if (party.phone.isNotBlank()) Text(party.phone, color = GrayText)
                    if (party.address.isNotBlank()) Text(party.address, color = GrayText)
                    if (party.notes.isNotBlank()) Text(party.notes, color = GrayText)
                }
                Box {
                    Box(
                        Modifier.size(42.dp)
                            .background(if (showMenu) Color(0xFFDFF3F0) else Color(0xFFF0F4F5), CircleShape)
                            .border(1.dp, if (showMenu) Color(0xFFBFE3DE) else BorderLight, CircleShape)
                            .clickable { showMenu = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Aur options",
                            tint = if (showMenu) Teal else Navy, modifier = Modifier.size(22.dp))
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Return", fontWeight = FontWeight.SemiBold, color = Navy) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, tint = Teal) },
                            onClick = { showMenu = false; showEntry = EntryType.RETURN })
                        DropdownMenuItem(
                            text = { Text("Edit", fontWeight = FontWeight.SemiBold, color = Navy) },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, tint = Teal) },
                            onClick = { showMenu = false; showEdit = true })
                        DropdownMenuItem(
                            text = { Text("Statement PDF", fontWeight = FontWeight.SemiBold, color = Navy) },
                            leadingIcon = { Icon(Icons.Default.Description, contentDescription = null, tint = Teal) },
                            onClick = {
                                showMenu = false
                                val lines = statementLines(state, party, "2000-01-01", today())
                                shareBytes(context, makePdf(lines, "Statement — ${party.name}"),
                                    "statement-${party.name}.pdf", "application/pdf", "Statement bhejen")
                            })
                        DropdownMenuItem(
                            text = { Text(if (party.archived) "Archive se nikalo" else "Archive",
                                fontWeight = FontWeight.SemiBold, color = Navy) },
                            leadingIcon = { Icon(Icons.Default.Archive, contentDescription = null, tint = Teal) },
                            onClick = {
                                showMenu = false
                                h.emit("party_upsert", party.id, today(),
                                    JSONObject().put("archived", !party.archived))
                                Toast.makeText(context,
                                    if (party.archived) "${party.name} archive se nikal gaya"
                                    else "${party.name} archive ho gaya — list se hat gaya, hisaab mehfooz hai",
                                    Toast.LENGTH_LONG).show()
                            })
                        if (h.role == "Owner") {
                            HorizontalDivider(color = Color(0xFFEEF2F4))
                            DropdownMenuItem(
                                text = { Text("Supplier delete karo", fontWeight = FontWeight.SemiBold, color = RedPay) },
                                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = RedPay) },
                                onClick = { showMenu = false; confirmDelete = true })
                        }
                    }
                }
            }
            SectionCard {
                Text("Ab balance", color = Color.Gray)
                Text(balanceLabel(state.balance(party.id)), fontSize = 24.sp, fontWeight = FontWeight.Bold,
                    color = if (state.balance(party.id) > 0) RedPay else Teal)
                // Sirf 2 bade buttons — roz ka kaam. Baaqi sab ⋯ menu mein hai.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { showEntry = EntryType.PURCHASE },
                        Modifier.weight(1f).height(54.dp), shape = RoundedCornerShape(14.dp)) {
                        Text("Maal aya", fontSize = 16.sp, maxLines = 1, softWrap = false) }
                    Button(onClick = { showEntry = EntryType.PAYMENT },
                        Modifier.weight(1f).height(54.dp), shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Navy)) {
                        Text("Paise diye", fontSize = 16.sp, maxLines = 1, softWrap = false) }
                }
            }
            Text("Hisaab (${running.size})", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Navy)
        }
        if (running.isEmpty()) item {
            EmptyState(Icons.Outlined.ReceiptLong, "Abhi koi entry nahi hai",
                "Maal aaye ya paise den, entry yahan dikhegi.")
        }
        items(running) { (e, prev, result) ->
            SectionCard {
                Row {
                    Column(Modifier.weight(1f)) {
                        Text(e.type.label, fontWeight = FontWeight.Bold)
                        Text("${prettyDate(e.date)} · ${e.author}" + (if (e.ref.isNotBlank()) " · ${e.ref}" else "") +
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { receiptEntry = Triple(e, prev, result) },
                        Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(12.dp)) {
                        Text("Receipt", maxLines = 1, softWrap = false) }
                    OutlinedButton(onClick = {
                        h.emit("entry_void", party.id, today(), JSONObject()
                            .put("targetId", e.id).put("reason", "Correction by ${h.authorName}"))
                        Toast.makeText(context, "Entry correction ho gayi, record mehfooz hai. Sahi entry dobara dalen.", Toast.LENGTH_LONG).show()
                    }, Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(12.dp)) {
                        Text("Correction", maxLines = 1, softWrap = false) }
                }
            }
        }
        item {
            Text("Tabdeeli ki history", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Navy)
            state.audit.filter { it.partyId == party.id }.reversed().take(30).forEach {
                Text("• ${auditLabel(it.type)} · ${it.authorName} · ${auditTime(it.createdAt)}",
                    fontSize = 12.sp, color = GrayText)
            }
        }
    }
    showEntry?.let { EntryDialog(h, party, it) { showEntry = null } }
    if (showEdit) PartyDialog(h, party) { showEdit = false }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false },
        title = { Text("Supplier delete karen?") },
        text = { Text("Record history mein rahega, supplier list se hat jayega. Ye sirf owner kar sakta hai.") },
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
    val shop = state.shop
    AlertDialog(onDismissRequest = onClose, title = { Text("Receipt", color = Navy, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Header: dukaan ka naam ho tabhi dikhe — warna "Receipt" title hi kaafi hai,
                // khaali naam ki jagah bhi nahi banti aur naam dobara bhi nahi aata
                if (shop.name.isNotBlank()) {
                    Text(shop.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Navy)
                    Text("Moosa Khata", fontSize = 12.sp, color = GrayText)
                    HorizontalDivider(color = BorderLight)
                }
                Text("SUPPLIER", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = GrayText)
                Text(party.name, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Navy)
                // Type wala gola
                Box(Modifier.background(Color(0xFFDFF3F0), RoundedCornerShape(50))
                    .padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Text(receiptTypeEn(entry),
                        fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Teal,
                        maxLines = 1, softWrap = false)
                }
                Text(prettyDate(entry.date), fontSize = 13.sp, color = GrayText)
                Text(fmtAbs(entry.amount), fontSize = 30.sp, fontWeight = FontWeight.Bold,
                    color = Navy, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                // Balance wala dabba: pehla -> amount -> ab balance
                Column(Modifier.fillMaxWidth().background(Bg, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReceiptRow("Previous balance", balanceLabelEn(prev), GrayText, Navy, false)
                    ReceiptRow(receiptTypeEn(entry),
                        (if (entry.signed < 0) "− " else "+ ") + fmtAbs(entry.amount),
                        GrayText, Navy, true)
                    HorizontalDivider(color = BorderLight)
                    ReceiptRow("Balance now", balanceLabelEn(result), Navy,
                        if (result > 0) RedPay else Teal, true)
                }
            }
        },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = {
                    shareBytes(context, makeReceiptPdf(shop, party, entry, prev, result),
                        "receipt-${entry.id.take(8)}.pdf", "application/pdf", "Share receipt")
                }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
                    Text("PDF share / WhatsApp", maxLines = 1, softWrap = false) }
                OutlinedButton(onClick = { printReceipt(h, context, shop, party, entry, prev, result) },
                    Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
                    Text("Print receipt", maxLines = 1, softWrap = false)
                }
                TextButton(onClick = onClose, Modifier.fillMaxWidth()) { Text("Close") }
            }
        }, dismissButton = {})
}

@Composable
fun ReceiptRow(label: String, value: String, labelColor: Color, valueColor: Color, bold: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, color = labelColor,
            fontWeight = if (bold && labelColor == Navy) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1, softWrap = false)
        Spacer(Modifier.width(12.dp))
        Text(value, fontSize = if (label == "Balance now") 15.sp else 13.sp, color = valueColor,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
}

/** Parchi print: Settings wali width (58/80) ke hisab se styled lines. */
fun printReceipt(h: Holder, context: android.content.Context, shop: Shop, party: Party,
                 entry: Entry, prev: Long, result: Long) {
    val width = (h.store.meta("printerWidth") ?: "80").toIntOrNull() ?: 80
    val lines = receiptPrintLines(shop, party, entry, prev, result, width)
    printStyled(h, context, lines)
}

fun printStyled(h: Holder, context: android.content.Context, lines: List<PrintLine>) {
    val transport = h.store.meta("printerTransport") ?: "Bluetooth"
    val width = (h.store.meta("printerWidth") ?: "80").toIntOrNull() ?: 80
    val feed = (h.store.meta("printerFeed") ?: "2").toIntOrNull() ?: 2
    val cut = h.store.meta("printerCut") == "1"
    val data = ThermalPrinter.escPosStyled(lines, width, feed, cut)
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
fun ReportsScreen(h: Holder) {
    val state = h.state()
    val context = LocalContext.current
    var from by remember { mutableStateOf(today().substring(0, 8) + "01") }
    var to by remember { mutableStateOf(today()) }
    val valid = try { LocalDate.parse(from); LocalDate.parse(to); from <= to } catch (e: Exception) { false }
    val inPeriod = if (valid) state.entries.values.filter { !it.voided && it.date in from..to } else emptyList()
    val typeTotals = EntryType.entries.map { t ->
        t to inPeriod.filter { it.type == t }.sumOf { kotlin.math.abs(it.amount) }
    }.filter { it.second != 0L }
    val suppliers = state.parties.values.filter { !it.deleted }.sortedBy { it.name.lowercase() }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)
        .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column {
            Text("Reports", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Navy)
            Text("Hisaab dekhein aur PDF / Excel share karein", fontSize = 13.sp, color = GrayText)
        }
        // Date card
        Column(Modifier.fillMaxWidth()
            .background(Color.White, RoundedCornerShape(16.dp))
            .border(1.dp, BorderLight, RoundedCornerShape(16.dp))
            .padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Is mahina", "Pichla mahina", "Aaj").forEach { label ->
                    FilterChip(
                        selected = when (label) {
                            "Aaj" -> from == today() && to == today()
                            "Is mahina" -> from == today().substring(0, 8) + "01" && to == today()
                            else -> false
                        },
                        onClick = {
                            val now = LocalDate.now()
                            when (label) {
                                "Aaj" -> { from = today(); to = today() }
                                "Is mahina" -> { from = now.withDayOfMonth(1).toString(); to = today() }
                                else -> {
                                    val prev = now.minusMonths(1)
                                    from = prev.withDayOfMonth(1).toString()
                                    to = prev.withDayOfMonth(prev.lengthOfMonth()).toString()
                                }
                            }
                        },
                        label = { Text(label, fontSize = 13.sp, maxLines = 1, softWrap = false) })
                }
            }
            // Date choose karni hai, likhni nahi.
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DateField("Shuru date", from, Modifier.weight(1f)) { from = it }
                DateField("Aakhri date", to, Modifier.weight(1f)) { to = it }
            }
            if (!valid) Text("Shuru date, aakhri date se pehle choose karein.", color = RedPay, fontSize = 13.sp)
        }
        if (valid) {
            // Summary — Home wale card jaisa
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = Navy)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Kul dene hain", color = Color(0xFFB9CFDE), fontSize = 14.sp)
                    Text(fmt(state.grossPayable()), color = Color.White, fontSize = 32.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f)
                            .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text("Kul lene hain", color = Color(0xFFB9CFDE), fontSize = 12.sp, maxLines = 1)
                            Text(fmt(state.grossReceivable()), color = Color.White, fontSize = 16.sp,
                                fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                        Column(Modifier.weight(1f)
                            .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text("Is period ki entries", color = Color(0xFFB9CFDE), fontSize = 12.sp, maxLines = 1)
                            Text("${inPeriod.size}", color = Color.White, fontSize = 16.sp,
                                fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }
            SectionTitle("Is period mein kya hua")
            if (typeTotals.isEmpty()) {
                EmptyState(Icons.Outlined.Assessment, "Is period mein koi entry nahi",
                    "Date badal kar dekhein, ya pehle koi entry add karein.")
            } else {
                Column(Modifier.fillMaxWidth()
                    .background(Color.White, RoundedCornerShape(16.dp))
                    .border(1.dp, BorderLight, RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 6.dp)) {
                    typeTotals.forEachIndexed { i, (t, sum) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(t.label.substringBefore(" ("), fontSize = 15.sp, color = Ink,
                                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(fmt(sum), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Navy,
                                maxLines = 1, softWrap = false)
                        }
                        if (i < typeTotals.lastIndex)
                            Box(Modifier.fillMaxWidth().height(1.dp).background(BorderLight))
                    }
                }
            }
            SectionTitle("Supplier-wise hisaab", suppliers.size)
            if (suppliers.isEmpty()) {
                EmptyState(Icons.Outlined.Storefront, "Abhi koi supplier nahi hai",
                    "Supplier add hoga to us ka hisaab yahan dikhega.")
            } else {
                suppliers.forEach { p ->
                    val opening = state.sortedEntries(p.id).filter { it.date < from }.sumOf { it.signed }
                    val closing = state.balanceAt(p.id, to)
                    SupplierRow(p.name,
                        "Shuru: ${fmtAbs(opening)}  →  Ab: ${fmtAbs(closing)}", closing) { }
                }
            }
            Button(onClick = {
                shareBytes(context, makePdf(reportLines(state, from, to), "Moosa Khata Report"),
                    "moosa-khata-report-$from-$to.pdf", "application/pdf", "Report PDF bhejen")
            }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(16.dp)) {
                Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("PDF share karein", fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, softWrap = false)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = {
                    shareBytes(context, makeXlsx(reportRows(state, from, to)),
                        "moosa-khata-$from-$to.xlsx",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "Excel share")
                }, Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(16.dp)) {
                    Text("Excel share", fontSize = 15.sp, maxLines = 1, softWrap = false)
                }
                OutlinedButton(onClick = {
                    shareBytes(context, reportCsv(state, from, to).toByteArray(Charsets.UTF_8),
                        "moosa-khata-$from-$to.csv", "text/csv", "CSV share")
                }, Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(16.dp)) {
                    Text("CSV share", fontSize = 15.sp, maxLines = 1, softWrap = false)
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
fun SettingsScreen(h: Holder) {
    // Settings spec (2026-12-24): code banayen / code lagayen, local PDF backup.
    // Ek khate ka code ek bar ban jaye to wohi rehta hai, change nahi hota.
    // Naya code banayenge to naya khali khata khulega; apna purana code
    // lagayenge to purana data wapis aa jayega. GitHub ki tafseel user ko
    // nahi dikhti — sync hamari taraf se set hai.
    val state = h.state()
    val context = LocalContext.current
    var shopName by remember { mutableStateOf(state.shop.name) }
    var userName by remember { mutableStateOf(h.authorName) }
    var newCode by remember { mutableStateOf("") }
    var joinCode by remember { mutableStateOf("") }
    var confirmSwitch by remember { mutableStateOf<Pair<String, String>?>(null) } // code to role
    var transport by remember { mutableStateOf(h.store.meta("printerTransport") ?: "Bluetooth") }
    var width by remember { mutableStateOf(h.store.meta("printerWidth") ?: "80") }
    var feed by remember { mutableStateOf(h.store.meta("printerFeed") ?: "2") }
    var cut by remember { mutableStateOf(h.store.meta("printerCut") == "1") }
    var printerIp by remember { mutableStateOf(h.store.meta("printerIp") ?: "") }
    val btPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            val key = h.workspaceKey()
            if (key == null) Toast.makeText(context, "Khata code set nahi hai", Toast.LENGTH_SHORT).show()
            else h.runAsync("backup") {
                val bytes = Backup.export(h.store, key, h.workspaceId)
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                h.store.setMeta("lastBackup", System.currentTimeMillis().toString())
                "Backup file save ho gayi"
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val key = h.workspaceKey()
            if (key == null) Toast.makeText(context, "Khata code set nahi hai", Toast.LENGTH_SHORT).show()
            else h.runAsync("restore") {
                val bytes = context.contentResolver.openInputStream(uri)?.readBytes()
                    ?: throw IllegalStateException("File parhi nahi gayi")
                val preview = Backup.preview(bytes, key)
                require(preview.workspaceId == h.workspaceId) {
                    "Ye backup is khate ka nahi hai — pehle wohi code lagayen"
                }
                Backup.restoreMerge(h.store, bytes, key)
            }
        }
    }
    fun switchKhata(code: String, role: String) {
        h.secrets.put("workspaceKey", Crypto.keyForCode(code))
        h.secrets.put("khataCode", code.toByteArray(Charsets.UTF_8))
        h.store.setMeta("workspaceId", Crypto.workspaceIdForCode(code))
        h.store.setMeta("role", role)
        h.refresh()
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)
        .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Settings", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Navy)

        // Khata code
        SectionCard {
            Text("Khata code", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Navy)
            if (h.khataCode.isNotBlank()) {
                Text(h.khataCode, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Teal,
                    maxLines = 1, softWrap = false)
                Text("Yehi code doosre bandon ko dena hai, wohi khata khul jayega.",
                    color = GrayText, fontSize = 13.sp)
                OutlinedButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT,
                            "Moosa Khata join karo. App kholo, \"Maujooda khata join karein\" dabao aur ye code likho: ${h.khataCode}")
                    }
                    context.startActivity(Intent.createChooser(send, "Khata code bhejen"))
                }, Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp)) {
                    Icon(Icons.Outlined.Share, contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Code share karo", maxLines = 1, softWrap = false)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text("Naya code banayen", fontWeight = FontWeight.SemiBold, color = Navy)
            Text("Naya code matlab naya khali khata. Is khate ka code change nahi hoga; " +
                "purana code lagayenge to purana data wapis aa jayega.",
                color = GrayText, fontSize = 13.sp)
            OutlinedTextField(newCode, { newCode = it }, label = { Text("Naya code, masalan moosa-store-2") },
                singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                try {
                    val code = Crypto.normalizeCode(newCode)
                    require(code != h.khataCode) { "Ye to wohi code hai jo laga hua hai" }
                    confirmSwitch = code to "Owner"
                } catch (e: Exception) { Toast.makeText(context, e.message, Toast.LENGTH_LONG).show() }
            }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
                Text("Naya khata banayen", maxLines = 1, softWrap = false)
            }
            Spacer(Modifier.height(4.dp))
            Text("Code lagayen", fontWeight = FontWeight.SemiBold, color = Navy)
            Text("Doosre khate ka code likhen, wohi khata khul jayega.",
                color = GrayText, fontSize = 13.sp)
            OutlinedTextField(joinCode, { joinCode = it }, label = { Text("Khata code") },
                singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = {
                try {
                    val code = Crypto.normalizeCode(joinCode)
                    require(code != h.khataCode) { "Ye code pehle se laga hua hai" }
                    confirmSwitch = code to "Staff"
                } catch (e: Exception) { Toast.makeText(context, e.message, Toast.LENGTH_LONG).show() }
            }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
                Text("Ye code lagayen", maxLines = 1, softWrap = false)
            }
        }

        // Backup
        SectionCard {
            Text("Backup", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Navy)
            Button(onClick = {
                shareBytes(context, makePdf(backupPdfLines(state), "Moosa Khata — Poora hisaab"),
                    "moosa-khata-backup-${today()}.pdf", "application/pdf", "PDF backup bhejen")
            }, Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp)) {
                Icon(Icons.Outlined.PictureAsPdf, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Local backup (PDF)", maxLines = 1, softWrap = false)
            }
            Text("PDF mein poora hisaab hoga. Data wapis lane ke liye backup file hai, wohi code chahye hoga.",
                color = GrayText, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { exportLauncher.launch("moosa-khata-backup-${today()}.mkbackup") },
                    Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(14.dp)) {
                    Text("Backup file save", maxLines = 1, softWrap = false) }
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) },
                    Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(14.dp)) {
                    Text("Backup wapis lao", maxLines = 1, softWrap = false) }
            }
            val pending = remember(h.tick) { h.store.pendingEvents(h.workspaceId).size }
            val lastSync = h.store.meta("lastSync")?.toLongOrNull()
            Text("Sync: " + when {
                pending > 0 -> "$pending cheezen bhejni baqi hain"
                lastSync != null -> "ho gaya, ${auditTime(lastSync)}"
                else -> "abhi setup baqi hai"
            }, fontSize = 13.sp, color = GrayText)
            OutlinedButton(onClick = { doSync(h) },
                Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp)) {
                Icon(Icons.Outlined.Sync, contentDescription = null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Abhi sync karo", maxLines = 1, softWrap = false)
            }
        }

        // Naam
        SectionCard {
            Text("Naam", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Navy)
            OutlinedTextField(shopName, { shopName = it }, label = { Text("Dokan ka naam (optional)") },
                singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(userName, { userName = it }, label = { Text("Aap ka naam") },
                singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                h.emit("shop_settings", "", today(), JSONObject().put("name", shopName.trim())
                    .put("address", state.shop.address).put("phone", state.shop.phone))
                if (userName.isNotBlank()) h.store.setMeta("authorName", userName.trim())
                Toast.makeText(context, "Save ho gaya", Toast.LENGTH_SHORT).show(); h.refresh()
            }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
                Text("Save", maxLines = 1, softWrap = false)
            }
        }

        // Mehfooz
        SectionCard {
            Text("Mehfooz", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Navy)
            var bioLock by remember { mutableStateOf(h.store.meta("biometricLock") == "1") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(bioLock, { on ->
                    if (on && !biometricAvailable(context)) {
                        Toast.makeText(context, "Phone par fingerprint/PIN set nahi hai", Toast.LENGTH_LONG).show()
                    } else { bioLock = on; h.store.setMeta("biometricLock", if (on) "1" else "0") }
                })
                Spacer(Modifier.width(8.dp)); Text("Fingerprint lock", color = Ink)
            }
            var autoBk by remember { mutableStateOf(h.store.meta("autoBackup") != "0") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(autoBk, { autoBk = it; h.store.setMeta("autoBackup", if (it) "1" else "0") })
                Spacer(Modifier.width(8.dp)); Text("Rozana auto-backup", color = Ink)
            }
            h.store.meta("lastAutoBackup")?.toLongOrNull()?.let {
                Text("Aakhri auto-backup: ${auditTime(it)}", color = GrayText, fontSize = 13.sp)
            }
        }

        // Printer
        SectionCard {
            Text("Thermal printer (58 / 80 mm)", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Navy)
            Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Bluetooth", "Wi-Fi", "USB").forEach { t ->
                    FilterChip(transport == t, { transport = t },
                        label = { Text(t, fontSize = 12.sp, maxLines = 1, softWrap = false) })
                }
                listOf("58", "80").forEach { w ->
                    FilterChip(width == w, { width = w },
                        label = { Text("$w mm", fontSize = 12.sp, maxLines = 1, softWrap = false) })
                }
            }
            if (transport == "Bluetooth") {
                OutlinedButton(onClick = { btPerm.launch(Manifest.permission.BLUETOOTH_CONNECT); h.refresh() },
                    Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp)) {
                    Text("Bluetooth printer chunen", maxLines = 1, softWrap = false)
                }
                ThermalPrinter.pairedBluetooth(context).forEach { (name, address) ->
                    Row(Modifier.clickable {
                        h.store.setMeta("printerAddress", address); h.refresh()
                        Toast.makeText(context, "$name select ho gaya", Toast.LENGTH_SHORT).show()
                    }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(h.store.meta("printerAddress") == address, null)
                        Text(name, fontSize = 14.sp, color = Ink,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (transport == "Wi-Fi") OutlinedTextField(printerIp, { printerIp = it },
                label = { Text("Printer IP") }, singleLine = true,
                shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(feed, { feed = it }, label = { Text("Aakhir mein khaali lines (2 theek hai)") },
                singleLine = true, shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(cut, { cut = it }); Text("Auto-cut", color = Ink)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    h.store.setMeta("printerTransport", transport); h.store.setMeta("printerWidth", width)
                    h.store.setMeta("printerFeed", feed); h.store.setMeta("printerCut", if (cut) "1" else "0")
                    h.store.setMeta("printerIp", printerIp.trim())
                    Toast.makeText(context, "Printer settings save ho gayin", Toast.LENGTH_SHORT).show()
                }, Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(14.dp)) {
                    Text("Save", maxLines = 1, softWrap = false) }
                OutlinedButton(onClick = {
                    h.store.setMeta("printerTransport", transport); h.store.setMeta("printerWidth", width)
                    h.store.setMeta("printerFeed", feed); h.store.setMeta("printerCut", if (cut) "1" else "0")
                    h.store.setMeta("printerIp", printerIp.trim())
                    printStyled(h, context, listOf(
                        PrintLine("MOOSA KHATA", PrintAlign.CENTER, bold = true, doubleHeight = true),
                        PrintLine("Test print", PrintAlign.CENTER),
                        PrintLine("-".repeat(ThermalPrinter.columns(width.toIntOrNull() ?: 80))),
                        PrintLine("Width: $width mm", PrintAlign.CENTER),
                        PrintLine("Roll stops here.", PrintAlign.CENTER)))
                }, Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(14.dp)) {
                    Text("Test print", maxLines = 1, softWrap = false) }
            }
        }

        // History
        SectionCard {
            Text("Tabdeeli ki history", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Navy)
            val events = remember(h.tick) {
                h.store.allEvents(h.workspaceId).sortedByDescending { it.createdAt }.take(30)
            }
            if (events.isEmpty()) Text("Abhi kuch nahi.", color = GrayText, fontSize = 13.sp)
            events.forEach { e ->
                Text("• ${auditLabel(e.type)} · ${e.authorName.ifBlank { "?" }} · ${auditTime(e.createdAt)}",
                    fontSize = 12.sp, color = GrayText)
            }
        }
        Text("Moosa Khata v1.2.0", color = GrayText, fontSize = 12.sp)
        Spacer(Modifier.height(4.dp))
    }
    confirmSwitch?.let { (code, role) ->
        AlertDialog(onDismissRequest = { confirmSwitch = null },
            title = { Text(if (role == "Owner") "Naya khata banayen?" else "Ye code lagayen?") },
            text = {
                Text(if (role == "Owner")
                    "\"$code\" ka naya khali khata khul jayega. Purana data delete nahi hoga — " +
                    "apna purana code lagayenge to wohi data wapis aa jayega."
                else
                    "\"$code\" wala khata khul jayega. Apna code dobara lagayenge to apna data wapis aa jayega.")
            },
            confirmButton = {
                Button(onClick = {
                    switchKhata(code, role); confirmSwitch = null; newCode = ""; joinCode = ""
                    Toast.makeText(context, "Khata badal gaya — code: $code", Toast.LENGTH_LONG).show()
                }, shape = RoundedCornerShape(14.dp)) {
                    Text(if (role == "Owner") "Naya khata banayen" else "Code lagayen",
                        maxLines = 1, softWrap = false)
                }
            },
            dismissButton = { TextButton(onClick = { confirmSwitch = null }) { Text("Cancel") } })
    }
}
