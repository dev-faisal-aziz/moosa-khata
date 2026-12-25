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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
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
                // Urdu = RTL rukh poori app ka (2026-12-25).
                CompositionLocalProvider(
                    LocalLayoutDirection provides
                        if (Lang.urdu) LayoutDirection.Rtl else LayoutDirection.Ltr
                ) {
                    Surface(Modifier.fillMaxSize(), color = Bg) { App(store, secrets) }
                }
            }
        }
    }
}

class Holder(val store: Store, val secrets: SecretStore) {
    var tick by mutableStateOf(0)
    var busy by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    var syncStatus by mutableStateOf(SyncStatus())
    val executor = Executors.newSingleThreadExecutor()
    // Auto sync (2026-12-25): code lagte hi sab khud hota hai — app
    // khulne par, har entry/change ke baad, internet wapis aane par.
    // User ko GitHub/token kuch nazar nahi aata; purana token saaf.
    val autoSync = AutoSyncEngine(store.appContext, store,
        keyProvider = { workspaceKey() },
        workspaceProvider = { workspaceId },
        deviceId = deviceId,
        onChanged = { android.os.Handler(android.os.Looper.getMainLooper()).post { refresh() } },
        onStatus = { st ->
            android.os.Handler(android.os.Looper.getMainLooper()).post { syncStatus = st }
        })
    init {
        secrets.remove("ghToken")
        Lang.urdu = store.meta("language") == "ur"
    }
    fun setLanguage(urdu: Boolean) {
        Lang.urdu = urdu
        store.setMeta("language", if (urdu) "ur" else "en")
        refresh()
    }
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
        autoSync.poke() // entry khud dusre phone par jayegi
    }
    /**
     * Entry + optional bill picture (2026-12-25): picture pehle phone par
     * save hoti hai, phir entry event mein uska ref jata hai — auto sync
     * picture ko chunks mein dusre phone bhejta hai (AutoSync barqarar).
     */
    fun emitEntry(partyId: String, type: EntryType, amount: Long, note: String,
                  picture: ByteArray? = null) {
        val entryId = uid()
        val payload = JSONObject().put("entryType", type.name)
            .put("amount", amount).put("note", note)
        if (picture != null) {
            val ref = AttachmentRef(uid(), "bill.jpg", "image/jpeg",
                sha256Hex(picture), picture.size.toLong())
            store.saveAttachment(ref, entryId, picture, synced = false)
            payload.put("attachments", org.json.JSONArray().put(ref.toJson()))
        }
        val e = Event(entryId, workspaceId, authorId, authorName, deviceId,
            "entry", partyId, today(), System.currentTimeMillis(), payload)
        store.insertEvent(e, synced = false)
        refresh()
        autoSync.poke()
    }
    fun runAsync(label: String, block: () -> String) {
        busy = true
        executor.execute {
            val result = try { block() } catch (e: Exception) { Lang.tf("Problem: %1\$s", e.message ?: e.javaClass.simpleName) }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                busy = false; message = result; refresh(); autoSync.poke()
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
    LaunchedEffect(h.workspaceId, h.authorName) {
        if (h.workspaceId.isNotBlank() && h.authorName.isNotBlank()) h.autoSync.start()
    }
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
            Text(Lang.t("Moosa Khata is locked"), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Navy)
            Spacer(Modifier.height(16.dp))
            Button(onClick = {
                if (activity != null) promptBiometric(activity, { unlocked = true },
                    { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() })
            }) { Text(Lang.t("Open with fingerprint")) }
        }
        return
    }
    // Keyboard khula ho to tab bar HIDE (2026-12-25 phone screenshot):
    // adjustResize se window chhota hota hai aur bottomBar keyboard ke
    // OOPER chipak kar aa jata tha, supplier list keyboard ke peeche
    // chhup jati thi aur search result nazar hi nahi aata tha. Ab
    // keyboard khulte hi tabs gayab, list keyboard ke upar wali jagah
    // mein scroll hoti hai, search field nazar aata rehta hai.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val keyboardOpen = WindowInsets.ime.getBottom(density) > 0
    Scaffold(
        topBar = {
            Row(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(Lang.t("Moosa Khata"), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Navy)
                Spacer(Modifier.weight(1f))
                // Pending/sync count header par NAHI (2026-12-25): user ko ye
                // technical cheez har screen par nahi dikhni chahye. Sync status
                // sirf Settings ke andar ek chhoti row mein hai.
                // Ooper right gear NAHI hai (2026-12-25): Settings ab neeche
                // teesra tab hai, duplicate gear jagah bhi leta tha.
                if (h.busy) { Spacer(Modifier.width(8.dp)); CircularProgressIndicator(Modifier.size(18.dp)) }
            }
        },
        bottomBar = {
            // 3 tabs (2026-12-25): Home, Suppliers, Settings — 2 tabs theek
            // nahi lag rahe thay. Reports tab nahi hai — report Settings ke
            // andar ek row se khulti hai. Ooper wala gear hata diya hai.
            // Tab icons FAISAL ne generated sheet se choose kiye: Home 5th
            // (duotone sabz ghar, chimney, gol darwaza), Suppliers 1st
            // (awning wali dukaan). Image chipki nahi — neeche vector Canvas
            // icons hain, har size par saaf. Chuna hua: halka sabz gol-kona
            // dabba peeche + bold sabz label. Naam ek line, kabhi nahi katega.
            // Material NavigationBarItem NAHI use karte (2026-12-25 phone
            // screenshot): us ka apna press ripple/indicator bahar ek bara
            // gray pill banata tha aur hamara sabz dabba us ke andar dusri
            // highlight lagta tha. Apni tab row hai, indication null hai —
            // click ke waqt bhi sirf EK hi highlight: sabz dabba.
            // Icon 44x36 — chaudai khaas taur par bari (FAISAL 2026-12-25),
            // sirf unchai nahi. Dabba 96x48, label 13sp. Har tab ke beech
            // halki boundary hai taake tabs alag saaf dikhen; line
            // ooper-neeche gap ke sath hai aur selected dabbe se nahi takrati.
            if (!keyboardOpen) Column(Modifier.fillMaxWidth().background(Color.White).navigationBarsPadding()) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(BorderLight))
                Row(Modifier.fillMaxWidth().height(70.dp)) {
                    listOf("Home", "Suppliers", "Settings").forEachIndexed { index, name ->
                        if (index > 0) {
                            Box(
                                Modifier.width(1.dp).height(44.dp)
                                    .align(Alignment.CenterVertically)
                                    .background(Color(0xFFD0DBD6))
                            )
                        }
                        val selected = tab == name
                        Column(
                            Modifier.weight(1f).fillMaxHeight()
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { tab = name; selectedParty = null } // tab badlo to record band, ajeeb history nahi
                                .padding(vertical = 3.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            // Reference image jaisa (2026-12-25): selected
                            // dabba icon+label DONO ke gird hai, sirf icon
                            // ke peeche nahi. Bar patli compact (~53dp,
                            // pehle 88dp se 40% chhoti), icon 31x25.
                            // 2026-12-25: dabba bohat halka tha (E3F2E8) aur
                            // screenshot render mein tha hi nahi — FAISAL ne
                            // crop bhej kar poochha. Ab C4E8D2 + sabz kinara,
                            // saaf nazar aata hai. Unselected sab gray.
                            Column(
                                Modifier.width(108.dp)
                                    .background(
                                        if (selected) Color(0xFFDFF2E5) else Color.Transparent,
                                        RoundedCornerShape(20.dp)
                                    )
                                    .border(
                                        1.dp,
                                        if (selected) Color(0xFFBFE3CC) else Color.Transparent,
                                        RoundedCornerShape(20.dp)
                                    )
                                    .padding(vertical = 5.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                when (name) {
                                    "Home" -> HomeTabIcon(selected)
                                    "Suppliers" -> SuppliersTabIcon(selected)
                                    else -> SettingsTabIcon(selected)
                                }
                                Text(
                                    Lang.t(name), fontSize = 13.sp, lineHeight = 15.sp, maxLines = 1, softWrap = false,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selected) Color(0xFF0B6B4F) else GrayText
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
          AnimatedContent(tab, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "tab") { currentTab ->
            when (currentTab) {
                "Suppliers" -> PartiesScreen(h, selectedParty, { selectedParty = it })
                "Settings" -> SettingsScreen(h)
                // Home default hai — purani/anjaan tab value (masalan update
                // se pehle Reports par tha) par bhi app Home par khulega,
                // blank/crash nahi hoga. Home se supplier khule to back
                // Home par hi aata hai.
                else -> {
                    val homeParty = selectedParty?.let { h.state().parties[it] }
                    if (homeParty != null) PartyDetail(h, homeParty) { selectedParty = null }
                    else HomeScreen(h, openSupplier = { selectedParty = it })
                }
            }
          }
        }
    }
}

// Tab icons (2026-12-25, FAISAL ki pasand generated sheet se): Home 5th
// duotone ghar, Suppliers 1st awning dukaan. Vector Canvas — image nahi,
// har size par saaf. Dono 28dp, barabar size.
@Composable
fun HomeTabIcon(selected: Boolean) {
    val roof = if (selected) Color(0xFF0B6B4F) else Color(0xFF33506B)
    val body = if (selected) Color(0xFF8FD0B2) else Color(0xFFD1D5DB)
    val bodyLow = if (selected) Color(0xFF5FB894) else Color(0xFF9CA3AF)
    Canvas(Modifier.size(width = 36.dp, height = 29.dp)) {
        val w = size.width; val h = size.height
        fun x(f: Float) = w * f
        fun y(f: Float) = h * f
        // Chimney — chhat ke peeche, right side chhoti si.
        drawRoundRect(roof, topLeft = Offset(x(0.70f), y(0.12f)),
            size = Size(x(0.11f), y(0.30f)), cornerRadius = CornerRadius(x(0.03f), y(0.03f)))
        // Jism — halka rang, neeche gol kone.
        drawRoundRect(body, topLeft = Offset(x(0.16f), y(0.40f)),
            size = Size(x(0.68f), y(0.52f)), cornerRadius = CornerRadius(x(0.07f), y(0.07f)))
        // Neeche wala hissa thoda gehra — duotone ehsaas.
        drawRoundRect(bodyLow, topLeft = Offset(x(0.16f), y(0.68f)),
            size = Size(x(0.68f), y(0.24f)), cornerRadius = CornerRadius(x(0.07f), y(0.07f)))
        // Chhat — moti gehri line, gol sirre, jism se bahar nikli hui.
        val roofPath = Path().apply {
            moveTo(x(0.04f), y(0.46f)); lineTo(x(0.50f), y(0.10f)); lineTo(x(0.96f), y(0.46f))
        }
        drawPath(roofPath, roof, style = Stroke(width = x(0.12f),
            cap = StrokeCap.Round, join = StrokeJoin.Round))
        // Gol darwaza — safed arch beech mein.
        val door = Path().apply {
            moveTo(x(0.42f), y(0.92f)); lineTo(x(0.42f), y(0.66f))
            quadraticBezierTo(x(0.42f), y(0.55f), x(0.50f), y(0.55f))
            quadraticBezierTo(x(0.58f), y(0.55f), x(0.58f), y(0.66f))
            lineTo(x(0.58f), y(0.92f)); close()
        }
        drawPath(door, Color.White)
    }
}

@Composable
fun SuppliersTabIcon(selected: Boolean) {
    val ink = if (selected) Color(0xFF0B6B4F) else Color(0xFF33506B)
    val awningFill = if (selected) Color(0xFF0B6B4F) else Color.White
    val awningLine = if (selected) Color.White else ink
    Canvas(Modifier.size(width = 36.dp, height = 29.dp)) {
        val w = size.width; val h = size.height
        fun x(f: Float) = w * f
        fun y(f: Float) = h * f
        val sw = x(0.055f)
        // Dukaan ka jism — awning ke neeche.
        drawRoundRect(ink, topLeft = Offset(x(0.17f), y(0.38f)),
            size = Size(x(0.66f), y(0.56f)), cornerRadius = CornerRadius(x(0.04f), y(0.04f)),
            style = Stroke(width = sw, join = StrokeJoin.Round))
        // Darwaza left, khirki right.
        drawRoundRect(ink, topLeft = Offset(x(0.27f), y(0.60f)),
            size = Size(x(0.18f), y(0.34f)), cornerRadius = CornerRadius(x(0.03f), y(0.03f)),
            style = Stroke(width = sw * 0.85f, join = StrokeJoin.Round))
        drawRoundRect(ink, topLeft = Offset(x(0.56f), y(0.56f)),
            size = Size(x(0.17f), y(0.20f)), cornerRadius = CornerRadius(x(0.03f), y(0.03f)),
            style = Stroke(width = sw * 0.85f, join = StrokeJoin.Round))
        // Awning — ooper seedhi patti, neeche 4 gol scallops.
        val awning = Path().apply {
            moveTo(x(0.14f), y(0.10f)); lineTo(x(0.86f), y(0.10f))
            lineTo(x(0.94f), y(0.32f))
            // 4 scallops right se left: har ek aadha gola neeche.
            val seg = 0.88f / 4f
            for (i in 0 until 4) {
                val x1 = 0.94f - seg * i
                val x0 = x1 - seg
                quadraticBezierTo(x((x1 + x0) / 2f), y(0.49f), x(x0), y(0.32f))
            }
            close()
        }
        drawPath(awning, awningFill)
        drawPath(awning, ink, style = Stroke(width = sw,
            cap = StrokeCap.Round, join = StrokeJoin.Round))
        // Awning ki khari lakeerein — scallops ke jod par.
        for (i in 1 until 4) {
            val fx = 0.14f + 0.72f * i / 4f
            val bx = 0.06f + 0.88f * i / 4f
            drawLine(awningLine, Offset(x(fx), y(0.12f)), Offset(x(bx), y(0.33f)),
                strokeWidth = sw * 0.8f, cap = StrokeCap.Round)
        }
    }
}

// Settings tab icon: chaura gear, baqi tabs jaisa 44x36 canvas, selected
// par gehra sabz bhara hua, warna navy outline jaisa.
@Composable
fun SettingsTabIcon(selected: Boolean) {
    val ink = if (selected) Color(0xFF0B6B4F) else Color(0xFF33506B)
    Canvas(Modifier.size(width = 36.dp, height = 29.dp)) {
        val cx = size.width / 2f; val cy = size.height / 2f
        val rOut = size.height * 0.46f
        val rIn = size.height * 0.34f
        // Gear ke 8 daant
        for (i in 0 until 8) {
            val a = Math.toRadians(i * 45.0)
            drawLine(
                ink,
                Offset(cx + (rIn * kotlin.math.cos(a)).toFloat(),
                    cy + (rIn * kotlin.math.sin(a)).toFloat()),
                Offset(cx + (rOut * kotlin.math.cos(a)).toFloat(),
                    cy + (rOut * kotlin.math.sin(a)).toFloat()),
                strokeWidth = size.width * 0.11f, cap = StrokeCap.Round
            )
        }
        drawCircle(ink, radius = rIn, center = Offset(cx, cy))
        drawCircle(Color.White, radius = size.height * 0.15f, center = Offset(cx, cy))
        if (!selected) drawCircle(ink, radius = size.height * 0.15f,
            center = Offset(cx, cy), style = Stroke(width = size.width * 0.045f))
    }
}

// First screen BRIGHT (FAISAL choose 2026-12-25): safed/cream background,
// navy MK shield gold border, "Moosa" navy + "Khata" orange/gold, Welcome
// navy. Language button NAHI, Terms & Privacy line NAHI, "Existing account"
// EK line mein. Recovery option first screen par NAHI (join step ke andar).
val DeepGreen = Color(0xFF06382B)
val DeepGreenDark = Color(0xFF03231B)
val CardGreen = Color(0xFF0A4A38)
val Gold = Color(0xFFD9A441)
val LightGold = Color(0xFFF2D38A)
val Cream = Color(0xFFFFF8E7)
val OrangeGold = Color(0xFFE07B24)

@Composable
fun GoldDivider() {
    Row(Modifier.fillMaxWidth(0.72f), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(1.dp).background(Gold.copy(alpha = 0.65f)))
        Text("  \u25c6  ", color = Gold, fontSize = 11.sp)
        Box(Modifier.weight(1f).height(1.dp).background(Gold.copy(alpha = 0.65f)))
    }
}

/** Bright card: safed/cream, icon gola, chhota tag, teer button. Poora card button hai. */
@Composable
fun KhataCard(
    cream: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tag: String,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 104.dp)
            .background(if (cream) Cream else Color.White, RoundedCornerShape(24.dp))
            .border(1.dp, if (cream) Gold.copy(alpha = 0.55f) else BorderLight, RoundedCornerShape(24.dp))
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(58.dp)
                .background(
                    if (cream) Brush.verticalGradient(listOf(LightGold, Gold))
                    else Brush.verticalGradient(listOf(Color(0xFF24507A), Navy)),
                    CircleShape
                )
                .border(2.dp, Gold, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null,
                tint = if (cream) Navy else LightGold, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(tag, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                color = OrangeGold, letterSpacing = 1.5.sp, maxLines = 1, softWrap = false)
            Text(title, fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold,
                color = Navy, maxLines = 1, softWrap = false)
            Text(subtitle, fontSize = 13.sp, lineHeight = 18.sp, color = GrayText)
        }
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier.size(40.dp).background(Navy, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null,
                tint = LightGold, modifier = Modifier.size(26.dp))
        }
    }
}

/** English / اردو select — first screen aur Settings dono par yehi hai. */
@Composable
fun LanguageSelect(h: Holder, modifier: Modifier = Modifier) {
    Row(
        modifier.background(Color(0xFFF0F4F5), RoundedCornerShape(50))
            .border(1.dp, BorderLight, RoundedCornerShape(50))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        listOf(false to "English", true to "اردو").forEach { (urdu, label) ->
            val on = Lang.urdu == urdu
            Box(
                Modifier.weight(1f)
                    .background(if (on) Teal else Color.Transparent, RoundedCornerShape(50))
                    .clickable { h.setLanguage(urdu) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, fontSize = 15.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (on) Color.White else GrayText,
                    maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
fun WelcomeScreen(h: Holder, onCreate: () -> Unit, onJoin: () -> Unit) {
    Box(Modifier.fillMaxSize()
        .background(Brush.verticalGradient(listOf(Color.White, Cream)))) {
        // Halki geometric lines — zyada fancy nahi.
        Canvas(Modifier.fillMaxSize()) {
            val line = Gold.copy(alpha = 0.13f)
            for (i in -2..8) {
                drawLine(line, Offset(size.width * i / 6f, 0f),
                    Offset(size.width * (i + 2) / 6f, size.height), strokeWidth = 1.5f)
            }
            drawCircle(Gold.copy(alpha = 0.10f), radius = size.width * 0.42f,
                center = Offset(size.width * 1.02f, size.height * 0.06f),
                style = Stroke(width = 2f))
            drawCircle(Navy.copy(alpha = 0.06f), radius = size.width * 0.30f,
                center = Offset(size.width * -0.05f, size.height * 0.96f),
                style = Stroke(width = 2f))
        }
        Column(
            Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(14.dp))
            // MK shield logo: navy, gold border
            Box(
                Modifier.size(width = 128.dp, height = 128.dp)
                    .background(Brush.verticalGradient(listOf(Color(0xFF24507A), Navy)),
                        RoundedCornerShape(topStart = 62.dp, topEnd = 62.dp, bottomStart = 24.dp, bottomEnd = 24.dp))
                    .border(2.dp, Gold,
                        RoundedCornerShape(topStart = 62.dp, topEnd = 62.dp, bottomStart = 24.dp, bottomEnd = 24.dp)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("MK", fontSize = 46.sp, lineHeight = 50.sp, fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Serif, color = LightGold)
                    Icon(Icons.Default.MenuBook, contentDescription = null,
                        tint = Gold, modifier = Modifier.size(32.dp))
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Moosa ", fontSize = 40.sp, fontFamily = FontFamily.Serif, color = Navy)
                Text("Khata", fontSize = 40.sp, fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Bold, color = OrangeGold)
            }
            Spacer(Modifier.height(8.dp))
            GoldDivider()
            Spacer(Modifier.height(8.dp))
            Text(Lang.t("Welcome"), fontSize = 34.sp, lineHeight = 42.sp, fontFamily = FontFamily.Serif,
                fontWeight = FontWeight.Bold, color = Navy, textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Text(Lang.t("Supplier accounts, one place."), fontSize = 14.sp, color = GrayText)
            Spacer(Modifier.height(16.dp))
            LanguageSelect(h, Modifier.fillMaxWidth(0.72f))
            Spacer(Modifier.height(20.dp))
            KhataCard(
                cream = false,
                icon = Icons.Default.LibraryAdd,
                tag = Lang.t("GET STARTED"),
                title = Lang.t("New account"),
                subtitle = Lang.t("Start your shop supplier account"),
                onClick = onCreate
            )
            Spacer(Modifier.height(14.dp))
            KhataCard(
                cream = true,
                icon = Icons.Outlined.Storefront,
                tag = Lang.t("LOG IN"),
                title = Lang.t("Existing account"),
                subtitle = Lang.t("Join your partner's account"),
                onClick = onJoin
            )
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
fun Onboarding(h: Holder) {
    var name by remember { mutableStateOf("") }
    // Pehli screen sirf welcome hai; naam + simple code agle step mein manga jata hai.
    // Recovery key / Workspace ID user ko kahin nahi dikhta — sirf ek code hai.
    var step by remember { mutableStateOf("welcome") } // welcome | create | join | recover
    var code by remember { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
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
                require(name.isNotBlank()) { Lang.t("Please write your name") }
                val normalized = Crypto.normalizeCode(code)
                val key = Crypto.keyForCode(normalized)
                h.runAsync("recover") {
                    val bytes = context.contentResolver.openInputStream(uri)?.readBytes()
                        ?: throw IllegalStateException(Lang.t("Could not read the file"))
                    val preview = Backup.preview(bytes, key) // ghalat code / corrupt file yahin ruk jayegi
                    require(preview.workspaceId == Crypto.workspaceIdForCode(normalized)) {
                        Lang.t("This backup is not for this code")
                    }
                    val result = Backup.restoreMerge(h.store, bytes, key)
                    saveKhata(normalized, "Owner")
                    Lang.tf("Account restored — %1\$s", result)
                }
            } catch (e: Exception) { Toast.makeText(context, e.message, Toast.LENGTH_LONG).show() }
        }
    }

    if (step == "welcome") {
        WelcomeScreen(h, onCreate = { step = "create" }, onJoin = { step = "join" })
        return
    }

    // Agla step: naam yahan manga jata hai, pehli screen par nahi.
    Column(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color.White, Cream)))
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 28.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { step = "welcome" }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = Lang.t("Back"), tint = Navy)
            }
            Text(
                when (step) {
                    "create" -> Lang.t("Create new account")
                    "join" -> Lang.t("Join existing account")
                    else -> Lang.t("Restore old account")
                },
                fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Navy
            )
        }
        Text(
            when (step) {
                "create" -> Lang.t("Give this same code to your people.")
                "join" -> Lang.t("Write the owner's code, the same account will open.")
                else -> Lang.t("Write your old code.")
            },
            fontSize = 15.sp, lineHeight = 21.sp, color = GrayText
        )
        OutlinedTextField(name, { name = it }, label = { Text(Lang.t("Your name")) },
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        OutlinedTextField(code, { code = it },
            label = {
                Text(when (step) {
                    "create" -> Lang.t("Make your code")
                    "join" -> Lang.t("Account code (ask the owner)")
                    else -> Lang.t("Your old code")
                })
            },
            placeholder = { if (step == "create") Text(Lang.t("for example moosa-store")) },
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        Button(onClick = {
            try {
                require(name.isNotBlank()) { Lang.t("Please write your name") }
                val normalized = Crypto.normalizeCode(code)
                val joining = step == "join"
                // Code check (2026-12-25): do dukaan galti se ek code na
                // le len. Create par code pehle se ho to roko; join par
                // code ka account hi na ho to saaf batao. Internet na ho
                // to aage badho — data internet aate hi khud sync hoga.
                checking = true
                Thread {
                    val result = checkAccountCode(normalized)
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        checking = false
                        when {
                            !joining && result == CodeCheck.IN_USE -> Toast.makeText(context,
                                Lang.t("This code is already in use. Join it, or make another code."),
                                Toast.LENGTH_LONG).show()
                            joining && result == CodeCheck.FREE -> Toast.makeText(context,
                                Lang.t("No account found for this code. Check the code, or make a new account."),
                                Toast.LENGTH_LONG).show()
                            else -> {
                                if (result == CodeCheck.OFFLINE) Toast.makeText(context,
                                    Lang.t("No internet — sync will start by itself when internet comes."),
                                    Toast.LENGTH_LONG).show()
                                saveKhata(normalized, if (joining) "Staff" else "Owner")
                                h.refresh()
                                h.autoSync.start()
                            }
                        }
                    }
                }.apply { isDaemon = true; start() }
            } catch (e: Exception) { Toast.makeText(context, e.message, Toast.LENGTH_LONG).show() }
        }, enabled = !checking,
            modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(14.dp)) {
            Text(
                if (checking) Lang.t("Checking code...") else when (step) {
                    "create" -> Lang.t("Create account")
                    "join" -> Lang.t("Join")
                    else -> Lang.t("Open account")
                },
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold
            )
        }
        if (step == "join") {
            TextButton(onClick = { step = "recover" }, modifier = Modifier.fillMaxWidth()) {
                Text(Lang.t("Have an old account? Restore from backup file"), fontSize = 15.sp, color = Teal)
            }
        }
        if (step == "recover") {
            OutlinedButton(
                onClick = {
                    try {
                        require(name.isNotBlank()) { Lang.t("Please write your name first") }
                        Crypto.normalizeCode(code) // code ka format pehle check ho jaye
                        recoverLauncher.launch(arrayOf("*/*"))
                    } catch (e: Exception) {
                        Toast.makeText(context, e.message, Toast.LENGTH_LONG).show()
                    }
                },
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(14.dp)
            ) { Text(Lang.t("Restore from backup file"), fontSize = 16.sp) }
            Text(Lang.t("The backup file (.mkbackup) opens with the same code you set when creating the account. With a wrong code the file will not open and nothing will change."),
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

/** Settings wala Sync now — auto sync waise bhi chalta hai, ye foran cycle hai. */
fun doSync(h: Holder) {
    if (h.workspaceKey() == null) { h.message = Lang.t("Account code is not set"); return }
    h.autoSync.syncNow { result ->
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            h.message = result; h.refresh()
        }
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
fun SupplierRow(name: String, subtitle: String, balance: Long, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .background(Color.White, RoundedCornerShape(14.dp))
            .border(1.dp, BorderLight, RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(3.dp).height(36.dp)
            .background(Color(0xFFBFE3DE), RoundedCornerShape(50)))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Navy,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, fontSize = 12.sp, lineHeight = 16.sp,
                color = GrayText, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(fmtAbs(balance), fontSize = 15.sp, fontWeight = FontWeight.Bold,
                color = when { balance > 0 -> RedPay; balance < 0 -> Teal; else -> GrayText },
                maxLines = 1, softWrap = false)
            Text(when { balance > 0 -> Lang.t("To pay"); balance < 0 -> Lang.t("To receive"); else -> Lang.t("Clear") },
                fontSize = 12.sp, color = GrayText)
        }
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
            Icon(Icons.Outlined.CalendarMonth, contentDescription = Lang.t("Choose date"), tint = Teal)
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
                }) { Text(Lang.t("OK")) }
            },
            dismissButton = { TextButton(onClick = { show = false }) { Text(Lang.t("Cancel")) } }
        ) { DatePicker(state = pickerState, showModeToggle = false) }
    }
}


fun auditTime(createdAt: Long): String {
    val dt = Instant.ofEpochMilli(createdAt).atZone(java.time.ZoneId.systemDefault())
    return "${entryDateLabel(dt.toLocalDate().toString())}, ${auditClock(createdAt)}"
}

// ---- Tabdeeli ki history timeline (2026-12-25) ----
// Purani bullet text lines khatam: din ke groups, left icon gola + line,
// title ek line mein (supplier + amount), neeche chhota "MOOSA · 10:18 PM".
@Composable
fun auditIcon(kind: String): Pair<androidx.compose.ui.graphics.vector.ImageVector, Pair<Color, Color>> =
    when (kind) {
        "payment" -> Icons.Outlined.Payments to (Color(0xFFDFF3F0) to Teal)
        "purchase" -> Icons.Outlined.ShoppingCart to (Color(0xFFE3ECF3) to Navy)
        "return" -> Icons.AutoMirrored.Filled.Undo to (Color(0xFFFFF3D6) to Color(0xFF9A6B14))
        "supplier" -> Icons.Outlined.Storefront to (Color(0xFFDFF3F0) to Teal)
        "calendar" -> Icons.Outlined.CalendarMonth to (Color(0xFFE3ECF3) to Navy)
        "archive" -> Icons.Outlined.Archive to (Color(0xFFEEF2F4) to GrayText)
        "delete", "void" -> Icons.Outlined.Delete to (Color(0xFFFBE9E9) to RedPay)
        "attachment" -> Icons.Outlined.AttachFile to (Color(0xFFEEF2F4) to GrayText)
        "shop" -> Icons.Outlined.Store to (Color(0xFFE3ECF3) to Navy)
        else -> Icons.Outlined.History to (Color(0xFFEEF2F4) to GrayText)
    }

@Composable
fun HistoryTimeline(groups: List<Pair<String, List<AuditRow>>>) {
    Column(
        Modifier.fillMaxWidth()
            .background(Color.White, RoundedCornerShape(20.dp))
            .border(1.dp, BorderLight, RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        groups.forEach { (day, rows) ->
            Text(day, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = GrayText,
                modifier = Modifier.padding(top = 14.dp, bottom = 10.dp),
                maxLines = 1, softWrap = false)
            rows.forEachIndexed { i, row ->
                val (icon, colors) = auditIcon(row.kind)
                Row(Modifier.fillMaxWidth()) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(38.dp).background(colors.first, CircleShape),
                            contentAlignment = Alignment.Center) {
                            Icon(icon, contentDescription = null, tint = colors.second,
                                modifier = Modifier.size(20.dp))
                        }
                        if (i < rows.lastIndex) {
                            Box(Modifier.width(2.dp).height(26.dp)
                                .background(BorderLight))
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f).padding(top = 2.dp, bottom = 14.dp)) {
                        Text(row.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${row.event.authorName.ifBlank { "?" }} · ${auditClock(row.event.createdAt)}",
                            fontSize = 13.sp, color = GrayText,
                            maxLines = 1, softWrap = false)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
fun HistoryScreen(h: Holder, back: () -> Unit) {
    val state = h.state()
    val rows = remember(h.tick) { auditRows(h.store.allEvents(h.workspaceId), state) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)
        .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).background(Color.White, CircleShape)
                .border(1.dp, BorderLight, CircleShape).clickable { back() },
                contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = Lang.t("Back"),
                    tint = Navy, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(Lang.t("Change history"), fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    color = Navy, maxLines = 1, softWrap = false)
                Text(Lang.t("Who changed what, and when"), fontSize = 13.sp, color = GrayText,
                    maxLines = 1, softWrap = false)
            }
            if (rows.isNotEmpty()) {
                Box(Modifier.background(Color(0xFFE0F2F0), RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 3.dp)) {
                    Text("${rows.size}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Teal)
                }
            }
        }
        if (rows.isEmpty()) {
            EmptyState(Icons.Outlined.History, Lang.t("No changes yet"),
                Lang.t("When a supplier or entry changes, it will show here."))
        } else {
            HistoryTimeline(auditGroups(rows))
        }
        Spacer(Modifier.height(4.dp))
    }
}



/**
 * Delete supplier rule (2026-12-25): delete SIRF balance zero par.
 * Dene baqi hon to "Pay now" button payment box kholta hai; lene hon to
 * bhi delete nahi, pehle hisaab barabar. Owner-only menu se hi aata hai.
 */
@Composable
fun DeleteSupplierDialog(
    party: Party, balance: Long,
    onPayNow: () -> Unit, onConfirm: () -> Unit, onClose: () -> Unit
) {
    AlertDialog(onDismissRequest = onClose,
        title = { Text(Lang.t("Delete supplier?"), color = Navy, fontWeight = FontWeight.Bold) },
        text = {
            Text(
                when {
                    balance > 0 -> Lang.tf(
                        "%1\$s still to pay. Pay now to delete this supplier.", fmtAbs(balance))
                    balance < 0 -> Lang.tf(
                        "%1\$s still to receive. Settle the account to delete this supplier.",
                        fmtAbs(balance))
                    else -> Lang.t(
                        "The record will stay in history, the supplier will leave the list. Only the owner can do this.")
                },
                fontSize = 15.sp, lineHeight = 21.sp, color = Ink)
        },
        confirmButton = {
            when {
                balance > 0 -> Button(onClick = onPayNow, shape = RoundedCornerShape(14.dp)) {
                    Text(Lang.t("Pay now"), maxLines = 1, softWrap = false) }
                balance < 0 -> Button(onClick = onClose, shape = RoundedCornerShape(14.dp)) {
                    Text(Lang.t("OK"), maxLines = 1, softWrap = false) }
                else -> Button(onClick = onConfirm, shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = RedPay)) {
                    Text(Lang.t("Delete"), maxLines = 1, softWrap = false) }
            }
        },
        dismissButton = {
            if (balance >= 0) TextButton(onClick = onClose) { Text(Lang.t("Cancel")) }
        })
}

/** Bill picture chhoti kar ke JPEG — sync chunks halke rahen, parhna saaf rahe. */
fun compressBillPicture(bytes: ByteArray): ByteArray? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
        BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val scale = minOf(1f, 1600f / maxOf(bmp.width, bmp.height))
    val scaled = if (scale < 1f) Bitmap.createScaledBitmap(
        bmp, (bmp.width * scale).toInt().coerceAtLeast(1),
        (bmp.height * scale).toInt().coerceAtLeast(1), true) else bmp
    val out = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, 80, out)
    return out.toByteArray()
}

/**
 * Entry box mein bill picture (2026-12-25): chhota sa optional button,
 * camera ya gallery, thumbnail + remove. Digital receipt barqarar hai.
 */
@Composable
fun BillPictureRow(picture: ByteArray?, onPicture: (ByteArray?) -> Unit) {
    val context = LocalContext.current
    var showChoice by remember { mutableStateOf(false) }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    fun take(bytes: ByteArray?) {
        val small = bytes?.let { compressBillPicture(it) }
        if (small == null) Toast.makeText(context,
            Lang.t("Could not read the picture"), Toast.LENGTH_SHORT).show()
        else onPicture(small)
    }
    val gallery = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) take(try {
            context.contentResolver.openInputStream(uri)?.readBytes()
        } catch (e: Exception) { null })
    }
    val camera = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()) { ok ->
        val uri = cameraUri
        if (ok && uri != null) take(try {
            context.contentResolver.openInputStream(uri)?.readBytes()
        } catch (e: Exception) { null })
    }
    if (picture == null) {
        OutlinedButton(onClick = { showChoice = true },
            Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp)) {
            Icon(Icons.Outlined.PhotoCamera, contentDescription = null, Modifier.size(19.dp))
            Spacer(Modifier.width(7.dp))
            Text(Lang.t("Add bill picture"), fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
    } else {
        val bmp = remember(picture) {
            BitmapFactory.decodeByteArray(picture, 0, picture.size)
        }
        Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (bmp != null) Image(bmp.asImageBitmap(), contentDescription = Lang.t("Bill picture"),
                Modifier.size(56.dp).background(Color(0xFFF0F4F5), RoundedCornerShape(12.dp))
                    .border(1.dp, BorderLight, RoundedCornerShape(12.dp)),
                contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f)) {
                Text(Lang.t("Bill picture"), fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold, color = Navy,
                    maxLines = 1, softWrap = false)
                Text("${picture.size / 1024} KB", fontSize = 12.sp, color = GrayText)
            }
            TextButton(onClick = { onPicture(null) }) {
                Text(Lang.t("Remove picture"), color = RedPay, fontSize = 13.sp,
                    maxLines = 1, softWrap = false)
            }
        }
    }
    if (showChoice) AlertDialog(onDismissRequest = { showChoice = false },
        title = { Text(Lang.t("Add bill picture"), color = Navy, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    showChoice = false
                    val dir = File(context.cacheDir, "shared").apply { mkdirs() }
                    val file = File(dir, "bill-camera.jpg")
                    val uri = FileProvider.getUriForFile(
                        context, context.packageName + ".files", file)
                    cameraUri = uri
                    camera.launch(uri)
                }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
                    Icon(Icons.Outlined.PhotoCamera, contentDescription = null, Modifier.size(19.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(Lang.t("Take photo"), maxLines = 1, softWrap = false)
                }
                OutlinedButton(onClick = {
                    showChoice = false; gallery.launch("image/*")
                }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
                    Icon(Icons.Outlined.PhotoLibrary, contentDescription = null, Modifier.size(19.dp))
                    Spacer(Modifier.width(7.dp))
                    Text(Lang.t("Choose from gallery"), maxLines = 1, softWrap = false)
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { showChoice = false }) { Text(Lang.t("Cancel")) } })
}

/** Record row mein bill thumbnail — tap par bari picture khulti hai. */
@Composable
fun BillThumb(h: Holder, att: AttachmentRef, onClick: () -> Unit) {
    val bmp = remember(att.id, h.tick) {
        val bytes = h.store.attachmentBytes(att.id) ?: h.store.attachmentBytes(att.sha256)
        bytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
    }
    if (bmp != null) {
        Image(bmp.asImageBitmap(), contentDescription = Lang.t("Bill picture"),
            Modifier.size(44.dp).background(Color(0xFFF0F4F5), RoundedCornerShape(10.dp))
                .border(1.dp, BorderLight, RoundedCornerShape(10.dp))
                .clickable { onClick() },
            contentScale = ContentScale.Crop)
    } else {
        Box(Modifier.size(44.dp).background(Color(0xFFF0F4F5), RoundedCornerShape(10.dp))
            .border(1.dp, BorderLight, RoundedCornerShape(10.dp))
            .clickable { onClick() }, contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.AttachFile, contentDescription = Lang.t("Bill picture"),
                tint = GrayText, modifier = Modifier.size(20.dp))
        }
    }
}

/** Paise den: party par click, amount likho, bas. */
@Composable
fun PayDialog(h: Holder, party: Party, presetAmount: Long?, onClose: () -> Unit) {
    val state = h.state()
    val balance = state.balance(party.id)
    // Amount field KHALI khulta hai (2026-12-25 phone screenshot):
    // poora balance pehle se likha nahi aayega, user jitna likhe utna.
    // "To pay now" ooper maloomat ke liye rehta hai.
    var amount by remember { mutableStateOf("") }
    var info by remember { mutableStateOf("") }
    var picture by remember { mutableStateOf<ByteArray?>(null) }
    val context = LocalContext.current
    AlertDialog(onDismissRequest = onClose,
        title = { Text(Lang.tf("Pay — %1\$s", party.name), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(Lang.tf("To pay now: %1\$s", fmtAbs(balance)), fontSize = 15.sp, color = Navy,
                    fontWeight = FontWeight.SemiBold)
                OutlinedTextField(amount, { amount = it }, label = { Text(Lang.t("Amount")) },
                    singleLine = true, shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(info, { info = it },
                    label = { Text(Lang.t("Additional info (optional)")) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth())
                BillPictureRow(picture) { picture = it }
                val amt = parsePaisa(amount)
                if (amt != null && amt > balance && balance > 0) {
                    Text(Lang.t("If you pay extra, the extra will become to receive."),
                        fontSize = 13.sp, color = GrayText)
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val amt = parsePaisa(amount)
                if (amt == null || amt <= 0) {
                    Toast.makeText(context, Lang.t("Please write a correct amount"), Toast.LENGTH_SHORT).show(); return@Button
                }
                h.emitEntry(party.id, EntryType.PAYMENT, amt, info.trim(), picture)
                Toast.makeText(context, Lang.tf("Paid %1\$s to %2\$s", fmt(amt), party.name), Toast.LENGTH_SHORT).show()
                onClose()
            }, shape = RoundedCornerShape(14.dp)) {
                Text(Lang.t("Paid"), maxLines = 1, softWrap = false)
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(Lang.t("Cancel")) } })
}

/** Compact pill search — pehle wala bada dabba lagta tha (2026-12-24). */
@Composable
fun SupplierSearchField(query: String, onQuery: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(query, onQuery,
        placeholder = { Text(Lang.t("Search supplier"), fontSize = 14.sp, color = GrayText) },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null,
            tint = GrayText, modifier = Modifier.size(20.dp)) },
        trailingIcon = if (query.isNotEmpty()) {
            { IconButton(onClick = { onQuery("") }, Modifier.size(36.dp)) {
                Icon(Icons.Default.Close, contentDescription = Lang.t("Clear search"),
                    tint = GrayText, modifier = Modifier.size(18.dp)) } }
        } else null,
        singleLine = true, shape = RoundedCornerShape(50),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
            focusedBorderColor = Teal, unfocusedBorderColor = BorderLight,
            focusedTextColor = Ink, unfocusedTextColor = Ink),
        modifier = modifier.height(48.dp))
}

/**
 * Home (2026-12-25, dost ki ruling): SAB suppliers, agle aane wale din ki
 * tarteeb mein — aaj wala ooper, jiska din guzar gaya woh apne agle din ke
 * hisaab se neeche, bina din wala sab se neeche. Upar Total to pay, Today
 * to pay (aaj jinko dene hain unka kul baqi) aur chhota suppliers count.
 * To receive sirf tab jab lene hon. Row compact hai (jagah bachani hai):
 * profile gola NAHI, sirf name highlighted bara bold, neeche Today/din +
 * Total, right par ek green Pay button + ⋯ menu (Goods received / Return
 * goods / Edit supplier / View account) — jagah bachani hai (2026-12-25).
 * Left timeline line NAHI hai — din ka section heading simple hai.
 * Row tap = supplier detail.
 */
@Composable
fun HomeScreen(h: Holder, openSupplier: (String) -> Unit) {
    val state = h.state()
    val active = state.parties.values.filter { !it.deleted && !it.archived }
    var query by remember { mutableStateOf("") }
    var showParty by remember { mutableStateOf(false) }
    var payFor by remember { mutableStateOf<Party?>(null) }
    var goodsFor by remember { mutableStateOf<Party?>(null) }
    var returnFor by remember { mutableStateOf<Party?>(null) }
    var editFor by remember { mutableStateOf<Party?>(null) }
    var deleteFor by remember { mutableStateOf<Party?>(null) }

    val today = LocalDate.now()
    val home = homeSuppliers(active, { state.balance(it) }, today)
    val shown = if (query.isBlank()) home else home.filter {
        it.party.name.contains(query, true) || it.party.phone.contains(query) ||
            it.party.notes.contains(query, true)
    }
    val sections = shown.groupBy { homeSectionLabel(it.nextDate, today) }
    val toReceive = state.grossReceivable()

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            // Compact summary card: Total bara, neeche cream strip mein
            // Today to pay, side mein chhota To receive sirf jab lene hon.
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = Navy)) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column {
                        // Label ooper se kata na ho (purane version ke phone
                        // screenshot mein kata tha): top padding + lineHeight.
                        Text(Lang.t("Total to pay"), color = Color(0xFFB9CFDE), fontSize = 12.sp,
                            lineHeight = 16.sp, maxLines = 1, softWrap = false)
                        Text(fmt(state.grossPayable()), color = Color.White, fontSize = 27.sp,
                            lineHeight = 32.sp,
                            fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }
                    Row(
                        Modifier.fillMaxWidth()
                            .background(Color(0xFFFFF6E3), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(Modifier.size(34.dp).background(Color(0xFFDFF3F0), CircleShape),
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.CalendarMonth, contentDescription = null,
                                tint = Teal, modifier = Modifier.size(19.dp))
                        }
                        Spacer(Modifier.width(9.dp))
                        Column(Modifier.weight(1f)) {
                            Text(Lang.t("Today to pay"), color = GrayText, fontSize = 11.sp,
                                maxLines = 1, softWrap = false)
                            Text(fmt(todayToPay(home, today)), color = Color(0xFF0B6B4F),
                                fontSize = 18.sp, fontWeight = FontWeight.Bold,
                                maxLines = 1, softWrap = false)
                        }
                        if (toReceive > 0) {
                            Column(
                                Modifier.background(Color(0xFF0B6B4F), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text(Lang.t("To receive"), color = Color(0xFFCFE3DA), fontSize = 10.sp,
                                    maxLines = 1, softWrap = false)
                                Text(fmt(toReceive), color = Color.White, fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                SupplierSearchField(query, { query = it }, Modifier.weight(1f))
                Button(onClick = { showParty = true }, Modifier.size(48.dp),
                    shape = RoundedCornerShape(50), contentPadding = PaddingValues(0.dp)) {
                    Icon(Icons.Default.Add, contentDescription = Lang.t("New supplier"))
                }
            }
        }
        if (active.isNotEmpty()) {
            item {
                Text(Lang.tf("Suppliers (%1\$s)", active.size), fontSize = 15.sp,
                    fontWeight = FontWeight.Bold, color = Navy,
                    maxLines = 1, softWrap = false,
                    modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (active.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Outlined.Storefront,
                    title = Lang.t("No suppliers yet"),
                    subtitle = Lang.t("Add your first supplier, the account will start here."),
                    actionLabel = Lang.t("+ Add supplier"),
                    onAction = { showParty = true }
                )
            }
        } else if (shown.isEmpty()) {
            item {
                EmptyState(Icons.Outlined.Search, Lang.t("Nothing found"),
                    Lang.tf("No supplier with name \"%1\$s\".", query),
                    Lang.t("Clear search")) { query = "" }
            }
        } else {
            sections.forEach { (label, rows) ->
                item(key = "section-$label") {
                    Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        color = if (label == Lang.t("Today")) Color(0xFF0B6B4F) else GrayText,
                        maxLines = 1, softWrap = false,
                        modifier = Modifier.padding(top = 2.dp))
                }
                items(rows, key = { it.party.id }) { row ->
                    HomeSupplierRow(
                        row = row,
                        isToday = row.nextDate == today,
                        dayLabel = homeSectionLabel(row.nextDate, today),
                        onOpen = { openSupplier(row.party.id) },
                        onPay = { payFor = row.party },
                        onGoods = { goodsFor = row.party },
                        onReturn = { returnFor = row.party },
                        onEdit = { editFor = row.party },
                        canDelete = h.role == "Owner",
                        onDelete = { deleteFor = row.party }
                    )
                }
            }
        }
        item { Spacer(Modifier.height(2.dp)) }
    }
    if (showParty) PartyDialog(h, null) { showParty = false }
    payFor?.let { party ->
        PayDialog(h, party, h.state().balance(party.id).takeIf { it > 0 }) { payFor = null }
    }
    goodsFor?.let { party -> EntryDialog(h, party, EntryType.PURCHASE) { goodsFor = null } }
    returnFor?.let { party -> EntryDialog(h, party, EntryType.RETURN) { returnFor = null } }
    editFor?.let { party -> PartyDialog(h, party) { editFor = null } }
    deleteFor?.let { party ->
        DeleteSupplierDialog(party, h.state().balance(party.id),
            onPayNow = { deleteFor = null; payFor = party },
            onConfirm = {
                h.emit("party_upsert", party.id, today(), JSONObject().put("deleted", true))
                deleteFor = null
            },
            onClose = { deleteFor = null })
    }
}

/**
 * Compact Home row: avatar gola nahi, name highlighted, right par ek
 * green Pay button + ⋯ menu — baqi sab menu mein (jagah bachani hai).
 */
@Composable
fun HomeSupplierRow(
    row: HomeSupplier,
    isToday: Boolean,
    dayLabel: String,
    onOpen: () -> Unit,
    onPay: () -> Unit,
    onGoods: () -> Unit,
    onReturn: () -> Unit,
    onEdit: () -> Unit,
    canDelete: Boolean = false,
    onDelete: () -> Unit = {}
) {
    var showMenu by remember(row.party.id) { mutableStateOf(false) }
    val bal = row.balance
    Row(
        Modifier.fillMaxWidth()
            .background(Color.White, RoundedCornerShape(14.dp))
            .border(1.dp, BorderLight, RoundedCornerShape(14.dp))
            .clickable { onOpen() }
            .padding(start = 10.dp, end = 4.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Name ke left halki highlight patti — gola avatar nahi (jagah bachani hai).
        Box(Modifier.width(3.dp).height(38.dp)
            .background(if (isToday) Color(0xFF0B6B4F) else Color(0xFFBFE3DE),
                RoundedCornerShape(50)))
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(row.party.name, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                color = Navy, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Aaj walay ki dono rakamain alag line par — ek line mein
            // "Today: Rs ... · Total: Rs ..." chhoti screen par icons se
            // takrata tha. Baqi sab ek hi line, compact.
            if (isToday && bal > 0) {
                Text(Lang.tf("Today: %1\$s", fmt(bal)), fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    color = Color(0xFF0B6B4F), maxLines = 1, softWrap = false)
                Text(Lang.tf("Total: %1\$s", fmt(bal)), fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    color = Navy, maxLines = 1, softWrap = false)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!isToday) {
                        Text(dayLabel, fontSize = 11.sp, color = GrayText,
                            maxLines = 1, softWrap = false)
                        Text("  ·  ", fontSize = 11.sp, color = GrayText)
                    }
                    Text(
                        when {
                            bal > 0 -> Lang.tf("Total: %1\$s", fmt(bal))
                            bal < 0 -> Lang.tf("To receive: %1\$s", fmtAbs(bal))
                            else -> Lang.t("Clear")
                        },
                        fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                        color = when { bal > 0 -> Navy; bal < 0 -> Color(0xFF0B6B4F); else -> GrayText },
                        maxLines = 1, softWrap = false)
                }
            }
        }
        // Ek saaf green Pay button — roz ka kaam samne, baqi ⋯ menu mein.
        Button(onClick = onPay, Modifier.height(38.dp),
            shape = RoundedCornerShape(10.dp),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0B6B4F))) {
            Text(Lang.t("Pay"), fontSize = 14.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, softWrap = false)
        }
        Box {
            Box(
                Modifier.size(38.dp)
                    .background(if (showMenu) Color(0xFFDFF3F0) else Color.Transparent, CircleShape)
                    .clickable { showMenu = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.MoreVert, contentDescription = Lang.t("More options"),
                    tint = if (showMenu) Teal else GrayText, modifier = Modifier.size(22.dp))
            }
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                DropdownMenuItem(
                    text = { Text(Lang.t("Goods received"), fontWeight = FontWeight.SemiBold, color = Navy) },
                    leadingIcon = { Icon(Icons.Outlined.Inventory2, contentDescription = null, tint = Teal) },
                    onClick = { showMenu = false; onGoods() })
                DropdownMenuItem(
                    text = { Text(Lang.t("Return goods"), fontWeight = FontWeight.SemiBold, color = Navy) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, tint = Teal) },
                    onClick = { showMenu = false; onReturn() })
                DropdownMenuItem(
                    text = { Text(Lang.t("Edit supplier"), fontWeight = FontWeight.SemiBold, color = Navy) },
                    leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, tint = Teal) },
                    onClick = { showMenu = false; onEdit() })
                DropdownMenuItem(
                    text = { Text(Lang.t("View account"), fontWeight = FontWeight.SemiBold, color = Navy) },
                    leadingIcon = { Icon(Icons.Default.MenuBook, contentDescription = null, tint = Teal) },
                    onClick = { showMenu = false; onOpen() })
                if (canDelete) {
                    HorizontalDivider(color = Color(0xFFEEF2F4))
                    DropdownMenuItem(
                        text = { Text(Lang.t("Delete supplier"), fontWeight = FontWeight.SemiBold, color = RedPay) },
                        leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = RedPay) },
                        onClick = { showMenu = false; onDelete() })
                }
            }
        }
    }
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
                // Din ka naam dominating hai, date sirf chhoti madad hai
                // (2026-12-25): MON bara bold, neeche date halki chhoti.
                Text(Lang.t(label), fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    color = if (on) Color.White else Ink,
                    maxLines = 1, softWrap = false)
                Text("${nextWeeklyDate(d).dayOfMonth}", fontSize = 11.sp,
                    color = if (on) Color.White.copy(alpha = 0.8f) else GrayText,
                    maxLines = 1, softWrap = false)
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
        title = { Text(if (existing == null) Lang.t("New supplier") else Lang.t("Edit supplier")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(Lang.t("Supplier name *")) },
                    singleLine = true, shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth())
                if (existing == null) {
                    OutlinedTextField(amount, { amount = it },
                        label = { Text(Lang.t("Amount")) },
                        singleLine = true, shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth())
                } else {
                    Text(Lang.tf("To pay now: %1\$s", fmtAbs(state.balance(existing.id))),
                        fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Navy)
                }
                Text(Lang.t("When does the supplier come?"), fontWeight = FontWeight.Bold, color = Navy)
                // Ek hi segmented track: Weekly / Monthly / No day.
                Row(
                    Modifier.fillMaxWidth()
                        .background(Color(0xFFF0F4F5), RoundedCornerShape(50))
                        .border(1.dp, BorderLight, RoundedCornerShape(50))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    listOf("WEEKLY" to Lang.t("Weekly"), "MONTHLY" to Lang.t("Monthly"), "" to Lang.t("No day"))
                        .forEach { (v, label) ->
                            val on = kind == v
                            Box(
                                Modifier.weight(1f)
                                    .background(if (on) Teal else Color.Transparent, RoundedCornerShape(50))
                                    .clickable { kind = v; if (v.isEmpty()) day = 0 }
                                    .padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(Lang.t(label), fontSize = 13.sp,
                                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                    color = if (on) Color.White else GrayText,
                                    maxLines = 1, softWrap = false)
                            }
                        }
                }
                if (kind == "WEEKLY") {
                    WeekDayRail(day) { day = it }
                    if (day in 1..7) Text(Lang.tf("Every %1\$s · next %2\$s (%3\$s)", Lang.t(WEEK_DAYS[day - 1]), relativeDateLabel(nextWeeklyDate(day)), prettyDate(nextWeeklyDate(day))),
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Teal)
                }
                if (kind == "MONTHLY") {
                    Text(Lang.t("Choose only the date."), fontSize = 13.sp, color = GrayText)
                    MonthDateCalendar(day) { day = it }
                    if (day in 1..31) Text(Lang.tf("Monthly · %1\$s · next %2\$s (%3\$s)", if (Lang.urdu) day.toString() else ordinal(day), relativeDateLabel(nextMonthlyDate(day)), prettyDate(nextMonthlyDate(day))),
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Teal)
                }
                OutlinedTextField(additional, { additional = it },
                    label = { Text(Lang.t("Additional info (phone, address etc.)")) },
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(onClick = {
                if (name.isBlank()) {
                    Toast.makeText(context, Lang.t("Please write the name"), Toast.LENGTH_SHORT).show(); return@Button
                }
                if (kind == "WEEKLY" && day !in 1..7) {
                    Toast.makeText(context, Lang.t("Please choose a day"), Toast.LENGTH_SHORT).show(); return@Button
                }
                if (kind == "MONTHLY" && day !in 1..31) {
                    Toast.makeText(context, Lang.t("Please choose a date"), Toast.LENGTH_SHORT).show(); return@Button
                }
                val opening = if (existing == null && amount.isNotBlank()) parsePaisa(amount) else 0L
                if (opening == null || opening < 0) {
                    Toast.makeText(context, Lang.t("Please write a correct amount"), Toast.LENGTH_SHORT).show(); return@Button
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
                Text(Lang.t("Save"), maxLines = 1, softWrap = false)
            }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(Lang.t("Cancel")) } })
}

// Simple entry (2026-12-24 ruling): Maal aya / Paise diye / Return par
// sirf amount + additional info. Type button se tay hai, date aaj ki khud
// lagti hai. Maal aya se is supplier ke dene hain barhte hain, Paise diye
// aur Return se usi supplier ke dene hain kam hote hain.
@Composable
fun EntryDialog(h: Holder, party: Party, type: EntryType, onClose: () -> Unit) {
    var amount by remember { mutableStateOf("") }
    var info by remember { mutableStateOf("") }
    var picture by remember { mutableStateOf<ByteArray?>(null) }
    val context = LocalContext.current
    val title = when (type) {
        EntryType.PURCHASE -> Lang.t("Goods received")
        EntryType.PAYMENT -> Lang.t("Payment paid")
        EntryType.RETURN -> Lang.t("Return")
        else -> type.label
    }
    // Label sirf "Amount" / "رقم" har entry box mein (2026-12-25).
    val question = Lang.t("Amount")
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
                    label = { Text(Lang.t("Additional info (optional)")) },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth())
                BillPictureRow(picture) { picture = it }
            }
        },
        confirmButton = {
            Button(onClick = {
                val amt = parsePaisa(amount)
                if (amt == null || amt <= 0) {
                    Toast.makeText(context, Lang.t("Please write a correct amount"), Toast.LENGTH_SHORT).show(); return@Button
                }
                h.emitEntry(party.id, type, amt, info.trim(), picture)
                onClose()
            }, shape = RoundedCornerShape(14.dp)) { Text(Lang.t("Save"), maxLines = 1, softWrap = false) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(Lang.t("Cancel")) } })
}

@Composable
fun PartiesScreen(h: Holder, selectedId: String?, select: (String?) -> Unit) {
    val state = h.state()
    val selected = selectedId?.let { state.parties[it] }
    if (selected != null) { PartyDetail(h, selected) { select(null) }; return }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("All") }
    var showAdd by remember { mutableStateOf(false) }
    var payFor by remember { mutableStateOf<Party?>(null) }
    var goodsFor by remember { mutableStateOf<Party?>(null) }
    var returnFor by remember { mutableStateOf<Party?>(null) }
    var editFor by remember { mutableStateOf<Party?>(null) }
    var deleteFor by remember { mutableStateOf<Party?>(null) }
    val all = state.parties.values.filter { !it.deleted }
    val parties = all
        .filter { it.name.contains(query, true) || it.phone.contains(query) }
        .filter {
            val b = state.balance(it.id)
            when (filter) {
                "To pay" -> b > 0; "To receive" -> b < 0; "Clear" -> b == 0L
                "Archive" -> it.archived; else -> !it.archived
            }
        }.sortedBy { it.name.lowercase() }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(Lang.t("Suppliers"), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Navy)
                Text(Lang.tf("%1\$s suppliers", all.count { !it.archived }), fontSize = 13.sp, color = GrayText)
            }
            Button(onClick = { showAdd = true }, Modifier.height(46.dp), shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 16.dp)) {
                Icon(Icons.Default.Add, contentDescription = null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(Lang.t("New"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            }
        }
        SupplierSearchField(query, { query = it }, Modifier.fillMaxWidth())
        // Chips ek line mein scroll hongay — right wala chip kabhi katega/dabega nahi.
        Row(Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("All", "To pay", "To receive", "Clear", "Archive").forEach { f ->
                FilterChip(filter == f, { filter = f },
                    label = { Text(Lang.t(f), fontSize = 13.sp, maxLines = 1, softWrap = false) })
            }
        }
        if (parties.isEmpty()) {
            // Proper empty state: pehli bar alag, search/filter par alag.
            when {
                all.none { !it.archived } && query.isBlank() -> EmptyState(
                    Icons.Outlined.Storefront, Lang.t("No suppliers yet"),
                    Lang.t("Add your first supplier, then the full account will show here."),
                    Lang.t("+ New supplier")) { showAdd = true }
                query.isNotBlank() -> EmptyState(
                    Icons.Outlined.Search, Lang.t("Nothing found"),
                    Lang.tf("No supplier with name or phone \"%1\$s\".", query),
                    Lang.t("Clear search")) { query = "" }
                else -> EmptyState(
                    Icons.Outlined.FilterList, Lang.t("Nobody in this filter"),
                    Lang.t("Choose another filter or add a new supplier."),
                    Lang.t("Show all")) { filter = "All" }
            }
        } else {
            // weight(1f): list sirf bachi hui jagah le — keyboard khula
            // ho to keyboard ke OOPER wali jagah mein scroll ho, search
            // field aur chips nazar aate rahen.
            // Suppliers bhi Home jaisi compact (2026-12-25): avatar gola
            // nahi, highlighted name, din + Total, Pay button + \u22ef menu.
            // Tarteeb A-Z hi hai — ye directory hai, Home din wali hai.
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(parties, key = { it.id }) { p ->
                    val next = nextVisitDate(p)
                    HomeSupplierRow(
                        row = HomeSupplier(p, next, state.balance(p.id)),
                        isToday = next == LocalDate.now(),
                        dayLabel = if (p.archived) Lang.t("In archive")
                            else homeSectionLabel(next, LocalDate.now()),
                        onOpen = { select(p.id) },
                        onPay = { payFor = p },
                        onGoods = { goodsFor = p },
                        onReturn = { returnFor = p },
                        onEdit = { editFor = p },
                        canDelete = h.role == "Owner",
                        onDelete = { deleteFor = p }
                    )
                }
                item { Spacer(Modifier.height(4.dp)) }
            }
        }
    }
    if (showAdd) PartyDialog(h, null) { showAdd = false }
    payFor?.let { party ->
        PayDialog(h, party, h.state().balance(party.id).takeIf { it > 0 }) { payFor = null }
    }
    goodsFor?.let { party -> EntryDialog(h, party, EntryType.PURCHASE) { goodsFor = null } }
    returnFor?.let { party -> EntryDialog(h, party, EntryType.RETURN) { returnFor = null } }
    editFor?.let { party -> PartyDialog(h, party) { editFor = null } }
    deleteFor?.let { party ->
        DeleteSupplierDialog(party, h.state().balance(party.id),
            onPayNow = { deleteFor = null; payFor = party },
            onConfirm = {
                h.emit("party_upsert", party.id, today(), JSONObject().put("deleted", true))
                deleteFor = null
            },
            onClose = { deleteFor = null })
    }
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
    var actionEntry by remember { mutableStateOf<Triple<Entry, Long, Long>?>(null) }
    var payNow by remember { mutableStateOf(false) }
    var entryQuery by remember(party.id) { mutableStateOf("") }
    // Back (2026-12-25 bug): record par back handler hi nahi tha, is liye
    // gesture/button back se app band ho jati thi. Ab back wohi screen
    // kholta hai jahan se record khula tha (Home ya Suppliers). Dialog/
    // sheet khula ho to pehle woh band hota hai (unka apna dismiss hai).
    BackHandler { back() }
    // Hisaab month navigator (2026-12-25): default current month hai —
    // supplier khulte hi is mahine ki entries + equation summary.
    // ‹ › se mahina badalta hai, naam tap par month/year picker,
    // "Sab hisaab" par poora hisaab, "Range" par date range.
    // Upar Ab balance card hamesha asal kul balance dikhata hai.
    var periodMode by remember(party.id) { mutableStateOf(defaultPeriodMode()) } // sab(All) default, month, range
    var monthOffset by remember(party.id) { mutableStateOf(0L) }
    var showMonthPicker by remember(party.id) { mutableStateOf(false) }
    var showRangeSheet by remember(party.id) { mutableStateOf(false) }
    var rangeFrom by remember(party.id) {
        mutableStateOf(LocalDate.now().withDayOfMonth(1).toString()) }
    var rangeTo by remember(party.id) { mutableStateOf(today()) }
    val (periodFrom, periodTo) = when (periodMode) {
        "month" -> monthRange(monthOffset)
        "range" -> rangeFrom to rangeTo
        else -> "2000-01-01" to today()
    }
    val periodLabel = when (periodMode) {
        "month" -> monthTitle(monthOffset)
        "range" -> Lang.t("Range")
        else -> Lang.t("All")
    }
    val periodValid = periodFrom <= periodTo
    val allRunning = state.running(party.id).reversed()
    val periodRunning = if (periodMode == "sab") allRunning
        else if (periodValid) allRunning.filter { it.first.date in periodFrom..periodTo }
        else emptyList()
    val running = if (entryQuery.isBlank()) periodRunning else periodRunning.filter { (e, _, _) ->
        e.note.contains(entryQuery, true) || e.ref.contains(entryQuery, true) ||
            Lang.t(entryListTitle(e.type)).contains(entryQuery, true) ||
            entryListTitle(e.type).contains(entryQuery, true) ||
            fmtAbs(e.amount).contains(entryQuery)
    }
    val summary = if (periodMode != "sab" && periodValid)
        periodSummary(state.sortedEntries(party.id), periodFrom, periodTo) else null
    Column(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)) {
        item {
            TextButton(onClick = back) { Text(Lang.t("‹ All suppliers")) }
            // Naam ke saath ⋯ menu: Return / Edit / Statement PDF / Archive /
            // Delete yahan hain, taake card mein sirf 2 bade buttons rahen.
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(party.name, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Navy)
                    if (visitLabel(party).isNotBlank()) Text(
                        visitLabel(party) + (nextVisitDate(party)?.let {
                            Lang.tf(" · next %1\$s (%2\$s)", relativeDateLabel(it), prettyDate(it)) } ?: ""),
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
                        Icon(Icons.Default.MoreVert, contentDescription = Lang.t("More options"),
                            tint = if (showMenu) Teal else Navy, modifier = Modifier.size(22.dp))
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(Lang.t("Return"), fontWeight = FontWeight.SemiBold, color = Navy) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = null, tint = Teal) },
                            onClick = { showMenu = false; showEntry = EntryType.RETURN })
                        DropdownMenuItem(
                            text = { Text(Lang.t("Edit"), fontWeight = FontWeight.SemiBold, color = Navy) },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, tint = Teal) },
                            onClick = { showMenu = false; showEdit = true })
                        DropdownMenuItem(
                            // Statement wohi period bhejti hai jo filter mein
                            // chuna hai — Sab par poora hisaab.
                            text = { Text(
                                if (periodMode == "sab") Lang.t("Statement PDF")
                                else Lang.tf("Statement PDF (%1\$s)", periodLabel),
                                fontWeight = FontWeight.SemiBold, color = Navy) },
                            leadingIcon = { Icon(Icons.Default.Description, contentDescription = null, tint = Teal) },
                            onClick = {
                                showMenu = false
                                if (!periodValid) {
                                    Toast.makeText(context,
                                        Lang.t("Choose a start date before the end date"),
                                        Toast.LENGTH_LONG).show()
                                } else {
                                    val lines = statementLines(state, party, periodFrom, periodTo)
                                    val file = if (periodMode == "sab") "statement-${party.name}.pdf"
                                        else "statement-${party.name}-$periodFrom-$periodTo.pdf"
                                    shareBytes(context, makePdf(lines, Lang.tf("Statement — %1\$s", party.name)),
                                        file, "application/pdf", Lang.t("Share statement"))
                                }
                            })
                        DropdownMenuItem(
                            text = { Text(if (party.archived) Lang.t("Remove from archive") else Lang.t("Archive"),
                                fontWeight = FontWeight.SemiBold, color = Navy) },
                            leadingIcon = { Icon(Icons.Default.Archive, contentDescription = null, tint = Teal) },
                            onClick = {
                                showMenu = false
                                h.emit("party_upsert", party.id, today(),
                                    JSONObject().put("archived", !party.archived))
                                Toast.makeText(context,
                                    if (party.archived) Lang.tf("%1\$s removed from archive", party.name)
                                    else Lang.tf("%1\$s archived — removed from list, account is safe", party.name),
                                    Toast.LENGTH_LONG).show()
                            })
                        if (h.role == "Owner") {
                            HorizontalDivider(color = Color(0xFFEEF2F4))
                            DropdownMenuItem(
                                text = { Text(Lang.t("Delete supplier"), fontWeight = FontWeight.SemiBold, color = RedPay) },
                                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = RedPay) },
                                onClick = { showMenu = false; confirmDelete = true })
                        }
                    }
                }
            }
            SectionCard {
                val bal = state.balance(party.id)
                Text(Lang.t("Balance now"), color = Color.Gray, fontSize = 13.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(fmtAbs(bal), fontSize = 26.sp, fontWeight = FontWeight.Bold,
                        color = when { bal > 0 -> RedPay; bal < 0 -> Teal; else -> Navy },
                        maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
                    Box(Modifier.background(
                        when { bal > 0 -> Color(0xFFFBE9E9); bal < 0 -> Color(0xFFDFF3F0)
                               else -> Color(0xFFEEF2F4) }, RoundedCornerShape(50))
                        .padding(horizontal = 12.dp, vertical = 5.dp)) {
                        Text(when { bal > 0 -> Lang.t("To pay"); bal < 0 -> Lang.t("To receive")
                                    else -> Lang.t("Clear") },
                            fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            color = when { bal > 0 -> RedPay; bal < 0 -> Teal
                                           else -> GrayText },
                            maxLines = 1, softWrap = false)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(Lang.tf("Account (%1\$s)", running.size), fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Navy)
            Spacer(Modifier.height(8.dp))
            // Filter (2026-12-25): All DEFAULT | Month | Range.
            // Month = sirf ek month choose, Range = start/end date choose.
            Row(
                Modifier.fillMaxWidth()
                    .background(Color(0xFFF0F4F5), RoundedCornerShape(50))
                    .border(1.dp, BorderLight, RoundedCornerShape(50))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf("sab" to "All", "month" to "Month", "range" to "Range")
                    .forEach { (mode, label) ->
                        val on = periodMode == mode
                        Box(
                            Modifier.weight(1f)
                                .background(if (on) Teal else Color.Transparent, RoundedCornerShape(50))
                                .clickable {
                                    when (mode) {
                                        "month" -> { periodMode = "month"; showMonthPicker = true }
                                        "range" -> showRangeSheet = true
                                        else -> periodMode = "sab"
                                    }
                                }
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(Lang.t(label), fontSize = 14.sp,
                                fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold,
                                color = if (on) Color.White else GrayText,
                                maxLines = 1, softWrap = false)
                        }
                    }
            }
            if (periodMode == "month") {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(38.dp).background(Color(0xFFDFF3F0), CircleShape)
                        .clickable { monthOffset -= 1 }, contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = Lang.t("Previous month"),
                            tint = Teal, modifier = Modifier.size(24.dp))
                    }
                    Text(monthTitle(monthOffset), fontSize = 17.sp, fontWeight = FontWeight.Bold,
                        color = Navy, textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).clickable { showMonthPicker = true },
                        maxLines = 1, softWrap = false)
                    val canNext = monthOffset < 0
                    Box(Modifier.size(38.dp)
                        .background(if (canNext) Color(0xFFDFF3F0) else Color(0xFFF0F4F5), CircleShape)
                        .then(if (canNext) Modifier.clickable { monthOffset += 1 } else Modifier),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = Lang.t("Next month"),
                            tint = if (canNext) Teal else Color(0xFFC3CED4),
                            modifier = Modifier.size(24.dp))
                    }
                }
            }
            if (periodMode == "range") {
                Spacer(Modifier.height(8.dp))
                Text(rangeTitle(periodFrom, periodTo), fontSize = 16.sp,
                    fontWeight = FontWeight.Bold, color = Navy, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().clickable { showRangeSheet = true },
                    maxLines = 1, softWrap = false)
            }
            if (!periodValid) {
                Spacer(Modifier.height(8.dp))
                Text(Lang.t("Choose a start date before the end date."),
                    color = RedPay, fontSize = 13.sp)
            }
            summary?.let { s ->
                Spacer(Modifier.height(10.dp))
                // Equation summary: Pehle baqi -> is mahine ki harkat -> Ab baqi.
                // Dekhte hi samajh aaye hisaab kahan se kahan gaya.
                Column(
                    Modifier.fillMaxWidth()
                        .background(Color(0xFFEAF6F4), RoundedCornerShape(16.dp))
                        .border(1.dp, Color(0xFFBFE3DE), RoundedCornerShape(16.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(Lang.t("Balance before"), fontSize = 12.sp, color = GrayText,
                                maxLines = 1, softWrap = false)
                            Text(fmtAbs(s.opening), fontSize = 16.sp,
                                fontWeight = FontWeight.Bold, color = Navy,
                                maxLines = 1, softWrap = false)
                            Text(when { s.opening > 0 -> Lang.t("To pay")
                                        s.opening < 0 -> Lang.t("To receive") else -> Lang.t("Clear") },
                                fontSize = 12.sp, color = GrayText,
                                maxLines = 1, softWrap = false)
                        }
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null,
                            tint = Teal, modifier = Modifier.size(22.dp))
                        Column(Modifier.weight(1.2f)) {
                            Text(if (periodMode == "month") Lang.t("This month") else Lang.t("In this range"),
                                fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Teal,
                                maxLines = 1, softWrap = false)
                            if (s.movements.isEmpty())
                                Text(Lang.t("No entries"), fontSize = 13.sp, color = GrayText,
                                    maxLines = 1, softWrap = false)
                            s.movements.forEach { (label, sum) ->
                                Text("${if (sum > 0) "+" else "−"} ${Lang.t(label)} ${fmtAbs(sum)}",
                                    fontSize = 12.sp, color = Ink,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFBFE3DE)))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(Lang.t("Balance now"), fontSize = 14.sp, fontWeight = FontWeight.Bold,
                            color = Navy, modifier = Modifier.weight(1f),
                            maxLines = 1, softWrap = false)
                        Text(balanceLabel(s.closing), fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = when { s.closing > 0 -> RedPay
                                           s.closing < 0 -> Teal else -> Navy },
                            maxLines = 1, softWrap = false)
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(12.dp))
            // Entries search — saaf pill, record ke ooper.
            OutlinedTextField(entryQuery, { entryQuery = it },
                placeholder = { Text(Lang.t("Search entries"), fontSize = 14.sp, color = GrayText) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null,
                    tint = GrayText, modifier = Modifier.size(20.dp)) },
                trailingIcon = if (entryQuery.isNotEmpty()) {
                    { IconButton(onClick = { entryQuery = "" }, Modifier.size(36.dp)) {
                        Icon(Icons.Default.Close, contentDescription = Lang.t("Clear search"),
                            tint = GrayText, modifier = Modifier.size(18.dp)) } }
                } else null,
                singleLine = true, shape = RoundedCornerShape(50),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.White, unfocusedContainerColor = Color.White,
                    focusedBorderColor = Teal, unfocusedBorderColor = BorderLight,
                    focusedTextColor = Ink, unfocusedTextColor = Ink),
                modifier = Modifier.fillMaxWidth().height(48.dp))
            Spacer(Modifier.height(10.dp))
            // Teen column header (reference image jaisa, hamari bright UI):
            // Entries | Goods received (laal patti) | Payment paid (hara).
            Row(
                Modifier.fillMaxWidth()
                    .background(Color.White, RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                    .border(1.dp, BorderLight, RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(Lang.t("Entries"), fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    color = GrayText, modifier = Modifier.weight(1.35f),
                    maxLines = 1, softWrap = false)
                Text(Lang.t("Goods received"), fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    color = RedPay, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f), maxLines = 1, softWrap = false)
                Text(Lang.t("Payment paid"), fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    color = Color(0xFF0B6B4F), textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f), maxLines = 1, softWrap = false)
            }
        }
        if (running.isEmpty() && periodValid) item {
            if (entryQuery.isNotBlank()) EmptyState(Icons.Outlined.Search,
                Lang.t("Nothing found"), Lang.t("Search entries"),
                Lang.t("Clear search")) { entryQuery = "" }
            else if (periodMode == "sab") EmptyState(Icons.Outlined.ReceiptLong,
                Lang.t("No entries yet"),
                Lang.t("When goods come or you pay, the entry will show here."))
            else EmptyState(Icons.Outlined.ReceiptLong,
                Lang.t("No entries in this period"),
                Lang.tf("This supplier has no entry from %1\$s to %2\$s. The balance before is shown above, nothing is lost.", prettyDate(periodFrom), prettyDate(periodTo)),
                Lang.t("Show all")) { periodMode = "sab" }
        }
        items(running, key = { it.first.id }) { (e, prev, result) ->
            // Column record row: left date+time, neeche Balance chip,
            // amount sahi column mein bara. Laal column ki halki patti
            // har row mein chalti hai (image jaisi), hamari bright UI mein.
            val goods = recordColumn(e) == RecordColumn.GOODS
            Column(
                Modifier.fillMaxWidth()
                    .background(Color.White)
                    .border(0.5.dp, BorderLight)
                    .clickable { actionEntry = Triple(e, prev, result) }
            ) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(
                        Modifier.weight(1.35f).padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text("${entryDateLabel(e.date)} · ${auditClock(e.createdAt)}",
                            fontSize = 12.sp, color = GrayText,
                            maxLines = 1, softWrap = false)
                        if (e.type != EntryType.PURCHASE && e.type != EntryType.PAYMENT) {
                            Text(Lang.t(entryListTitle(e.type)), fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (goods) RedPay else Color(0xFF0B6B4F),
                                maxLines = 1, softWrap = false)
                        }
                        Box(Modifier.background(
                            if (result > 0) Color(0xFFFBE9E9)
                            else if (result < 0) Color(0xFFDFF3F0) else Color(0xFFEEF2F4),
                            RoundedCornerShape(6.dp))
                            .padding(horizontal = 7.dp, vertical = 2.dp)) {
                            Text("${Lang.t("Balance")} ${fmtAbs(result)}",
                                fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                                color = when { result > 0 -> RedPay
                                               result < 0 -> Color(0xFF0B6B4F)
                                               else -> GrayText },
                                maxLines = 1, softWrap = false)
                        }
                        if (e.note.isNotBlank()) Text(e.note, fontSize = 12.sp, color = Ink,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val meta = listOf(e.author, e.ref, e.method)
                            .filter { it.isNotBlank() }.joinToString(" · ")
                        if (meta.isNotBlank()) Text(meta, fontSize = 11.sp, color = GrayText,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (e.attachments.isNotEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                e.attachments.take(3).forEach { att ->
                                    BillThumb(h, att) { openAttachment(h, context, att) }
                                }
                            }
                        }
                    }
                    Box(
                        Modifier.weight(1f).fillMaxHeight()
                            .background(Color(0xFFFDF0F0)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (goods) Text(fmtAbs(e.amount).removePrefix("Rs "),
                            fontSize = 16.sp, fontWeight = FontWeight.Bold, color = RedPay,
                            maxLines = 1, softWrap = false,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp))
                    }
                    Box(Modifier.weight(1f).fillMaxHeight(),
                        contentAlignment = Alignment.Center) {
                        if (!goods) Text(fmtAbs(e.amount).removePrefix("Rs "),
                            fontSize = 16.sp, fontWeight = FontWeight.Bold,
                            color = Color(0xFF0B6B4F),
                            maxLines = 1, softWrap = false,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp))
                    }
                }
            }
        }
        item {
            val partyRows = auditRows(
                state.audit.filter { it.partyId == party.id }, state).take(10)
            if (partyRows.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(Lang.t("Change history"), fontWeight = FontWeight.Bold,
                        fontSize = 16.sp, color = Navy)
                    HistoryTimeline(auditGroups(partyRows))
                }
            }
        }
    }
    // Do bare button neeche chipke hue (image jaisay): Goods laal, Payment hara.
    Row(
        Modifier.fillMaxWidth().background(Color.White)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Button(onClick = { showEntry = EntryType.PURCHASE },
            Modifier.weight(1f).height(56.dp), shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(containerColor = RedPay)) {
            Text(Lang.t("Goods received"), fontSize = 15.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, softWrap = false)
        }
        Button(onClick = { showEntry = EntryType.PAYMENT },
            Modifier.weight(1f).height(56.dp), shape = RoundedCornerShape(50),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0B6B4F))) {
            Text(Lang.t("Payment paid"), fontSize = 15.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, softWrap = false)
        }
    }
    }
    showEntry?.let { EntryDialog(h, party, it) { showEntry = null } }
    if (showEdit) PartyDialog(h, party) { showEdit = false }
    if (confirmDelete) DeleteSupplierDialog(party, state.balance(party.id),
        onPayNow = { confirmDelete = false; payNow = true },
        onConfirm = {
            h.emit("party_upsert", party.id, today(), JSONObject().put("deleted", true))
            confirmDelete = false; back()
        },
        onClose = { confirmDelete = false })
    if (payNow) PayDialog(h, party, state.balance(party.id).takeIf { it > 0 }) { payNow = false }
    // Entry tap actions: Receipt / Correction / bill picture barqarar.
    actionEntry?.let { (e, prev, result) ->
        AlertDialog(onDismissRequest = { actionEntry = null },
            title = { Text(Lang.t(entryListTitle(e.type)) + " · " + fmtAbs(e.amount),
                color = Navy, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${entryDateLabel(e.date)} · ${auditClock(e.createdAt)}",
                        fontSize = 13.sp, color = GrayText)
                    if (e.note.isNotBlank()) Text(e.note, fontSize = 14.sp, color = Ink)
                    e.attachments.forEach { att ->
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            BillThumb(h, att) { openAttachment(h, context, att) }
                            Text(att.name, Modifier.weight(1f), fontSize = 13.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            TextButton(onClick = {
                                h.emit("attachment_remove", party.id, today(), JSONObject()
                                    .put("entryId", e.id).put("attachmentId", att.id))
                                actionEntry = null
                            }) { Text(Lang.t("Remove"), color = RedPay) }
                        }
                    }
                    Button(onClick = {
                        actionEntry = null; receiptEntry = Triple(e, prev, result)
                    }, Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Outlined.ReceiptLong, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(Lang.t("Receipt"), maxLines = 1, softWrap = false)
                    }
                    OutlinedButton(onClick = {
                        actionEntry = null
                        h.emit("entry_void", party.id, today(), JSONObject()
                            .put("targetId", e.id).put("reason", "Correction by ${h.authorName}"))
                        Toast.makeText(context, Lang.t("Entry corrected, record is safe. Please add the correct entry again."), Toast.LENGTH_LONG).show()
                    }, Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Outlined.Edit, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(Lang.t("Correction"), maxLines = 1, softWrap = false)
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { actionEntry = null }) { Text(Lang.t("Close")) } })
    }
    receiptEntry?.let { (e, prev, result) ->
        ReceiptDialog(h, state, party, e, prev, result) { receiptEntry = null }
    }
    if (showMonthPicker) {
        // Month/year choose karna hai, likhna nahi. Aane wala mahina band hai.
        val now = LocalDate.now()
        var pickerYear by remember {
            mutableStateOf(now.plusMonths(monthOffset).year) }
        AlertDialog(
            onDismissRequest = { showMonthPicker = false },
            title = { Text(Lang.t("Choose month"), color = Navy, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(38.dp).background(Color(0xFFDFF3F0), CircleShape)
                            .clickable { pickerYear -= 1 },
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                contentDescription = Lang.t("Previous year"), tint = Teal)
                        }
                        Text("$pickerYear", fontSize = 18.sp, fontWeight = FontWeight.Bold,
                            color = Navy, textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f))
                        val canNextYear = pickerYear < now.year
                        Box(Modifier.size(38.dp)
                            .background(if (canNextYear) Color(0xFFDFF3F0)
                                        else Color(0xFFF0F4F5), CircleShape)
                            .then(if (canNextYear) Modifier.clickable { pickerYear += 1 }
                                  else Modifier),
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = Lang.t("Next year"),
                                tint = if (canNextYear) Teal else Color(0xFFC3CED4))
                        }
                    }
                    MONTH_FULL.chunked(3).forEach { rowMonths ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            rowMonths.forEach { name ->
                                val month = MONTH_FULL.indexOf(name) + 1
                                val offset = monthOffsetFor(pickerYear, month, now)
                                val future = offset > 0
                                val selected = offset == monthOffset
                                Box(
                                    Modifier.weight(1f)
                                        .background(
                                            when { selected -> Teal
                                                   future -> Color(0xFFF0F4F5)
                                                   else -> Color(0xFFDFF3F0) },
                                            RoundedCornerShape(12.dp))
                                        .then(if (future) Modifier else Modifier.clickable {
                                            monthOffset = offset
                                            periodMode = "month"
                                            showMonthPicker = false
                                        })
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(if (Lang.urdu) Lang.t(name) else name.take(3), fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = when { selected -> Color.White
                                                       future -> Color(0xFFC3CED4)
                                                       else -> Navy },
                                        maxLines = 1, softWrap = false)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showMonthPicker = false }) { Text(Lang.t("Cancel")) }
            })
    }
    if (showRangeSheet) {
        // Range sheet: quick chips + do bare date dabbe, tap par calendar
        // picker. Date likhni bilkul nahi (FAISAL ruling). Apply par card
        // mein range saaf dikhti hai aur equation usi range ki hoti hai.
        var draftFrom by remember { mutableStateOf(rangeFrom) }
        var draftTo by remember { mutableStateOf(rangeTo) }
        val draftValid = draftFrom <= draftTo
        val quick = listOf(
            Lang.t("This month") to (LocalDate.now().withDayOfMonth(1).toString() to today()),
            Lang.t("Last month") to monthRange(-1),
            Lang.t("Last 3 months") to (LocalDate.now().minusMonths(2)
                .withDayOfMonth(1).toString() to today())
        )
        @OptIn(ExperimentalMaterial3Api::class)
        ModalBottomSheet(
            onDismissRequest = { showRangeSheet = false },
            containerColor = Color.White
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(Lang.t("Choose range"), fontSize = 20.sp,
                    fontWeight = FontWeight.Bold, color = Navy)
                // Quick options pill nahi — teen barabar segment dabbe,
                // chuna hua sabz bhara hua.
                Row(
                    Modifier.fillMaxWidth()
                        .background(Color(0xFFF0F4F5), RoundedCornerShape(14.dp))
                        .border(1.dp, BorderLight, RoundedCornerShape(14.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    quick.forEach { (label, range) ->
                        val selected = draftFrom == range.first && draftTo == range.second
                        Box(
                            Modifier.weight(1f)
                                .background(if (selected) Teal else Color.Transparent,
                                    RoundedCornerShape(10.dp))
                                .clickable { draftFrom = range.first; draftTo = range.second }
                                .padding(vertical = 10.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(Lang.t(label), fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold
                                             else FontWeight.SemiBold,
                                color = if (selected) Color.White else GrayText,
                                maxLines = 1, softWrap = false)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DateField(Lang.t("Start date"), draftFrom, Modifier.weight(1f)) { draftFrom = it }
                    DateField(Lang.t("End date"), draftTo, Modifier.weight(1f)) { draftTo = it }
                }
                if (!draftValid) Text(
                    Lang.t("Choose a start date before the end date."),
                    color = RedPay, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Button(
                    onClick = {
                        rangeFrom = draftFrom; rangeTo = draftTo
                        periodMode = "range"; showRangeSheet = false
                    },
                    enabled = draftValid,
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(Lang.t("Show account"), fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                }
                TextButton(
                    onClick = { showRangeSheet = false },
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) { Text(Lang.t("Cancel"), color = GrayText) }
            }
        }
    }
}


fun openAttachment(h: Holder, context: android.content.Context, att: AttachmentRef) {
    val bytes = h.store.attachmentBytes(att.id) ?: h.store.attachmentBytes(att.sha256)
    if (bytes == null) { Toast.makeText(context, Lang.t("Bill file is not on this phone, sync first"), Toast.LENGTH_LONG).show(); return }
    val dir = File(context.cacheDir, "shared").apply { mkdirs() }
    val file = File(dir, att.name.ifBlank { "bill" })
    file.writeBytes(bytes)
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, att.mime); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try { context.startActivity(intent) } catch (e: Exception) {
        Toast.makeText(context, Lang.t("No app found to open this file"), Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun ReceiptDialog(h: Holder, state: LedgerState, party: Party, entry: Entry, prev: Long, result: Long, onClose: () -> Unit) {
    val context = LocalContext.current
    val shop = state.shop
    AlertDialog(onDismissRequest = onClose, title = { Text(Lang.t("Receipt"), color = Navy, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Header: dukaan ka naam ho tabhi dikhe — warna "Receipt" title hi kaafi hai,
                // khaali naam ki jagah bhi nahi banti aur naam dobara bhi nahi aata
                if (shop.name.isNotBlank()) {
                    Text(shop.name, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Navy)
                    Text(Lang.t("Moosa Khata"), fontSize = 12.sp, color = GrayText)
                    HorizontalDivider(color = BorderLight)
                }
                Text(Lang.t("SUPPLIER"), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = GrayText)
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
                    ReceiptRow(Lang.t("Previous balance"), balanceLabelEn(prev), GrayText, Navy, false)
                    ReceiptRow(receiptTypeEn(entry),
                        (if (entry.signed < 0) "− " else "+ ") + fmtAbs(entry.amount),
                        GrayText, Navy, true)
                    HorizontalDivider(color = BorderLight)
                    ReceiptRow(Lang.t("Balance now"), balanceLabelEn(result), Navy,
                        if (result > 0) RedPay else Teal, true)
                }
            }
        },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = {
                    shareBytes(context, makeReceiptPdf(shop, party, entry, prev, result),
                        "receipt-${entry.id.take(8)}.pdf", "application/pdf", Lang.t("Share receipt"))
                }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
                    Text(Lang.t("Share PDF / WhatsApp"), maxLines = 1, softWrap = false) }
                OutlinedButton(onClick = { printReceipt(h, context, shop, party, entry, prev, result) },
                    Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
                    Text(Lang.t("Print receipt"), maxLines = 1, softWrap = false)
                }
                TextButton(onClick = onClose, Modifier.fillMaxWidth()) { Text(Lang.t("Close")) }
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
        Text(value, fontSize = if (bold && labelColor == Navy) 15.sp else 13.sp, color = valueColor,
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
    // Urdu parchi tasveer bana kar chhapti hai, English styled text se.
    val data = if (Lang.urdu) receiptRasterBytes(lines, width, feed, cut)
        else ThermalPrinter.escPosStyled(lines, width, feed, cut)
    h.runAsync("print") {
        when (transport) {
            "Wi-Fi" -> ThermalPrinter.printWifi(h.store.meta("printerIp") ?: throw IllegalStateException(Lang.t("Write the printer IP in Settings")), 9100, data)
            "USB" -> ThermalPrinter.printUsb(context, data)
            else -> ThermalPrinter.printBluetooth(context,
                h.store.meta("printerAddress") ?: throw IllegalStateException(Lang.t("Choose a Bluetooth printer in Settings")), data)
        }
        Lang.t("Printed")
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
            "Wi-Fi" -> ThermalPrinter.printWifi(h.store.meta("printerIp") ?: throw IllegalStateException(Lang.t("Write the printer IP in Settings")), 9100, data)
            "USB" -> ThermalPrinter.printUsb(context, data)
            else -> ThermalPrinter.printBluetooth(context,
                h.store.meta("printerAddress") ?: throw IllegalStateException(Lang.t("Choose a Bluetooth printer in Settings")), data)
        }
        Lang.t("Printed")
    }
}

// Report ab tab nahi hai (2026-12-25) — Settings ke andar "Report" row se
// khulti hai, back parent Settings par. Date choose, period totals,
// supplier-wise Shuru→Ab aur PDF/Excel/CSV share sab waisa hi hai.
@Composable
fun ReportsScreen(h: Holder, back: () -> Unit) {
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).background(Color.White, CircleShape)
                .border(1.dp, BorderLight, CircleShape).clickable { back() },
                contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = Lang.t("Back"),
                    tint = Navy, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(Lang.t("Report"), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Navy)
                Text(Lang.t("See the account and share PDF / Excel"), fontSize = 13.sp, color = GrayText)
            }
        }
        // Date card
        Column(Modifier.fillMaxWidth()
            .background(Color.White, RoundedCornerShape(16.dp))
            .border(1.dp, BorderLight, RoundedCornerShape(16.dp))
            .padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("This month", "Last month", "Today").forEach { label ->
                    FilterChip(
                        selected = when (label) {
                            "Today" -> from == today() && to == today()
                            "This month" -> from == today().substring(0, 8) + "01" && to == today()
                            else -> false
                        },
                        onClick = {
                            val now = LocalDate.now()
                            when (label) {
                                "Today" -> { from = today(); to = today() }
                                "This month" -> { from = now.withDayOfMonth(1).toString(); to = today() }
                                else -> {
                                    val prev = now.minusMonths(1)
                                    from = prev.withDayOfMonth(1).toString()
                                    to = prev.withDayOfMonth(prev.lengthOfMonth()).toString()
                                }
                            }
                        },
                        label = { Text(Lang.t(label), fontSize = 13.sp, maxLines = 1, softWrap = false) })
                }
            }
            // Date choose karni hai, likhni nahi.
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DateField(Lang.t("Start date"), from, Modifier.weight(1f)) { from = it }
                DateField(Lang.t("End date"), to, Modifier.weight(1f)) { to = it }
            }
            if (!valid) Text(Lang.t("Choose a start date before the end date."), color = RedPay, fontSize = 13.sp)
        }
        if (valid) {
            // Summary — Home wale card jaisa
            Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = Navy)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(Lang.t("Total to pay"), color = Color(0xFFB9CFDE), fontSize = 14.sp)
                    Text(fmt(state.grossPayable()), color = Color.White, fontSize = 32.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.weight(1f)
                            .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text(Lang.t("Total to receive"), color = Color(0xFFB9CFDE), fontSize = 12.sp, maxLines = 1)
                            Text(fmt(state.grossReceivable()), color = Color.White, fontSize = 16.sp,
                                fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                        Column(Modifier.weight(1f)
                            .background(Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text(Lang.t("Entries in this period"), color = Color(0xFFB9CFDE), fontSize = 12.sp, maxLines = 1)
                            Text("${inPeriod.size}", color = Color.White, fontSize = 16.sp,
                                fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }
            SectionTitle(Lang.t("What happened in this period"))
            if (typeTotals.isEmpty()) {
                EmptyState(Icons.Outlined.Assessment, Lang.t("No entries in this period"),
                    Lang.t("Change the dates, or add an entry first."))
            } else {
                Column(Modifier.fillMaxWidth()
                    .background(Color.White, RoundedCornerShape(16.dp))
                    .border(1.dp, BorderLight, RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 6.dp)) {
                    typeTotals.forEachIndexed { i, (t, sum) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(t.label, fontSize = 15.sp, color = Ink,
                                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(fmt(sum), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Navy,
                                maxLines = 1, softWrap = false)
                        }
                        if (i < typeTotals.lastIndex)
                            Box(Modifier.fillMaxWidth().height(1.dp).background(BorderLight))
                    }
                }
            }
            SectionTitle(Lang.t("Supplier-wise account"), suppliers.size)
            if (suppliers.isEmpty()) {
                EmptyState(Icons.Outlined.Storefront, Lang.t("No suppliers yet"),
                    Lang.t("When a supplier is added, the account will show here."))
            } else {
                suppliers.forEach { p ->
                    val opening = state.sortedEntries(p.id).filter { it.date < from }.sumOf { it.signed }
                    val closing = state.balanceAt(p.id, to)
                    SupplierRow(p.name,
                        Lang.tf("Start: %1\$s  →  Now: %2\$s", fmtAbs(opening), fmtAbs(closing)), closing) { }
                }
            }
            Button(onClick = {
                shareBytes(context, makePdf(reportLines(state, from, to), Lang.t("Moosa Khata Report")),
                    "moosa-khata-report-$from-$to.pdf", "application/pdf", Lang.t("Share report PDF"))
            }, Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(16.dp)) {
                Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(Lang.t("Share PDF"), fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, softWrap = false)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = {
                    shareBytes(context, makeXlsx(reportRows(state, from, to)),
                        "moosa-khata-$from-$to.xlsx",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", Lang.t("Share Excel"))
                }, Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(16.dp)) {
                    Text(Lang.t("Share Excel"), fontSize = 15.sp, maxLines = 1, softWrap = false)
                }
                OutlinedButton(onClick = {
                    shareBytes(context, reportCsv(state, from, to).toByteArray(Charsets.UTF_8),
                        "moosa-khata-$from-$to.csv", "text/csv", Lang.t("Share CSV"))
                }, Modifier.weight(1f).height(50.dp), shape = RoundedCornerShape(16.dp)) {
                    Text(Lang.t("Share CSV"), fontSize = 15.sp, maxLines = 1, softWrap = false)
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

// ---- Settings redesign (2026-12-25): saaf list-style screen ----
// Upar khata card, phir grouped rows icon + title + ek-line subtitle.
// Har feature andar ke page mein hai, kuch remove nahi hua. History
// alag full screen hai, Settings ko lambi list nahi dabati.
@Composable
fun SettingsRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)? = null,
    pill: String? = null,
    pillGreen: Boolean = true,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(40.dp).background(Color(0xFFDFF3F0), CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = Teal, modifier = Modifier.size(21.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Ink,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, fontSize = 13.sp, color = GrayText,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // Status pill sirf sach par (2026-12-25): asal pending/synced ya
        // asal configured printer ho tabhi dikhta hai, jhoota status nahi.
        if (pill != null) {
            Box(Modifier.background(
                if (pillGreen) Color(0xFFDFF3F0) else Color(0xFFFFF3D6),
                RoundedCornerShape(50)).padding(horizontal = 9.dp, vertical = 3.dp)) {
                Text(pill, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    color = if (pillGreen) Color(0xFF0B6B4F) else Color(0xFF9A6B14),
                    maxLines = 1, softWrap = false)
            }
            Spacer(Modifier.width(6.dp))
        }
        if (trailing != null) trailing()
        else Icon(Icons.Default.ChevronRight, contentDescription = null, tint = GrayText)
    }
}

@Composable
fun SettingsGroupHeading(text: String) {
    Text(text, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = GrayText,
        letterSpacing = 1.sp, maxLines = 1, softWrap = false,
        modifier = Modifier.padding(start = 4.dp, top = 4.dp))
}

@Composable
fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .background(Color.White, RoundedCornerShape(20.dp))
            .border(1.dp, BorderLight, RoundedCornerShape(20.dp)),
        content = content
    )
}

@Composable
fun SettingsDivider() {
    Box(Modifier.fillMaxWidth().padding(start = 68.dp).height(1.dp).background(BorderLight))
}

@Composable
fun SettingsSubPage(title: String, back: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)
        .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).background(Color.White, CircleShape)
                .border(1.dp, BorderLight, CircleShape).clickable { back() },
                contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = Lang.t("Back"),
                    tint = Navy, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Navy,
                maxLines = 1, softWrap = false)
        }
        content()
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
fun SettingsScreen(h: Holder) {
    // Settings spec (2026-12-24): code banayen / code lagayen, local PDF backup.
    // Ek khate ka code ek bar ban jaye to wohi rehta hai, change nahi hota.
    // Naya code banayenge to naya khali khata khulega; apna purana code
    // lagayenge to purana data wapis aa jayega. Sync auto hai (code wala
    // tareeqa, 2026-12-25): user ko kuch dabana nahi padta, status sirf
    // yahan chhoti row mein dikhta hai, header par pending count nahi.
    val state = h.state()
    val context = LocalContext.current
    var page by remember { mutableStateOf("main") } // main code backup report printer naam history
    BackHandler(page != "main") { page = "main" }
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
    var bioLock by remember { mutableStateOf(h.store.meta("biometricLock") == "1") }
    var autoBk by remember { mutableStateOf(h.store.meta("autoBackup") != "0") }
    val btPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            val key = h.workspaceKey()
            if (key == null) Toast.makeText(context, Lang.t("Account code is not set"), Toast.LENGTH_SHORT).show()
            else h.runAsync("backup") {
                val bytes = Backup.export(h.store, key, h.workspaceId)
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                h.store.setMeta("lastBackup", System.currentTimeMillis().toString())
                Lang.t("Backup file saved")
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val key = h.workspaceKey()
            if (key == null) Toast.makeText(context, Lang.t("Account code is not set"), Toast.LENGTH_SHORT).show()
            else h.runAsync("restore") {
                val bytes = context.contentResolver.openInputStream(uri)?.readBytes()
                    ?: throw IllegalStateException(Lang.t("Could not read the file"))
                val preview = Backup.preview(bytes, key)
                require(preview.workspaceId == h.workspaceId) {
                    Lang.t("This backup is not for this account — apply that code first")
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
    fun shareCode() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT,
                Lang.tf("Join Moosa Khata. Open the app, tap \"Existing account\" and write this code: %1\$s", h.khataCode))
        }
        context.startActivity(Intent.createChooser(send, Lang.t("Share account code")))
    }
    val pending = remember(h.tick, h.syncStatus) { h.store.pendingEvents(h.workspaceId).size }
    val lastSync = h.syncStatus.lastSync ?: h.store.meta("lastSync")?.toLongOrNull()
    val syncSubtitle = when {
        pending > 0 && h.syncStatus.connectedBrokers == 0 ->
            Lang.tf("%1\$s changes will send by themselves when internet comes", pending)
        pending > 0 -> Lang.tf("%1\$s changes left to send", pending)
        lastSync != null -> Lang.tf("Auto sync on · %1\$s", auditTime(lastSync))
        h.syncStatus.connectedBrokers > 0 -> Lang.t("Auto sync is on")
        else -> Lang.t("No internet — sync will start by itself")
    }

    when (page) {
        "history" -> HistoryScreen(h) { page = "main" }
        "report" -> ReportsScreen(h) { page = "main" }
        "code" -> SettingsSubPage(Lang.t("Account code"), { page = "main" }) {
            if (h.khataCode.isNotBlank()) {
                SectionCard {
                    Text(Lang.t("Your code"), color = GrayText, fontSize = 13.sp)
                    Text(h.khataCode, fontSize = 24.sp, fontWeight = FontWeight.Bold,
                        color = Teal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(Lang.t("Give this same code to your people, the same account will open."),
                        color = GrayText, fontSize = 13.sp)
                    OutlinedButton(onClick = { shareCode() },
                        Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Outlined.Share, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(Lang.t("Share code"), maxLines = 1, softWrap = false)
                    }
                }
            }
            SectionCard {
                Text(Lang.t("Make a new code"), fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Navy)
                Text(Lang.t("A new code means a new empty account. Apply your old code and the old data will come back."),
                    color = GrayText, fontSize = 13.sp)
                OutlinedTextField(newCode, { newCode = it },
                    label = { Text(Lang.t("New code, for example moosa-store-2")) },
                    singleLine = true, shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    try {
                        val code = Crypto.normalizeCode(newCode)
                        require(code != h.khataCode) { Lang.t("This is the same code already applied") }
                        confirmSwitch = code to "Owner"
                    } catch (e: Exception) { Toast.makeText(context, e.message, Toast.LENGTH_LONG).show() }
                }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
                    Text(Lang.t("Create new account"), maxLines = 1, softWrap = false)
                }
            }
            SectionCard {
                Text(Lang.t("Apply a code"), fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Navy)
                Text(Lang.t("Write another account's code, that account will open."),
                    color = GrayText, fontSize = 13.sp)
                OutlinedTextField(joinCode, { joinCode = it }, label = { Text(Lang.t("Account code")) },
                    singleLine = true, shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth())
                OutlinedButton(onClick = {
                    try {
                        val code = Crypto.normalizeCode(joinCode)
                        require(code != h.khataCode) { Lang.t("This code is already applied") }
                        confirmSwitch = code to "Staff"
                    } catch (e: Exception) { Toast.makeText(context, e.message, Toast.LENGTH_LONG).show() }
                }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
                    Text(Lang.t("Apply this code"), maxLines = 1, softWrap = false)
                }
            }
        }
        "backup" -> SettingsSubPage(Lang.t("Backup"), { page = "main" }) {
            SectionCard {
                Button(onClick = {
                    shareBytes(context, makePdf(backupPdfLines(state), Lang.t("Moosa Khata — Full account")),
                        "moosa-khata-backup-${today()}.pdf", "application/pdf", Lang.t("Share PDF backup"))
                }, Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(14.dp)) {
                    Icon(Icons.Outlined.PictureAsPdf, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(Lang.t("Local backup (PDF)"), maxLines = 1, softWrap = false)
                }
                Text(Lang.t("The PDF has the full account. To bring data back, use the backup file with the same code."),
                    color = GrayText, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { exportLauncher.launch("moosa-khata-backup-${today()}.mkbackup") },
                        Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(14.dp)) {
                        Text(Lang.t("Save backup file"), maxLines = 1, softWrap = false) }
                    OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) },
                        Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(14.dp)) {
                        Text(Lang.t("Restore backup"), maxLines = 1, softWrap = false) }
                }
            }
            SettingsGroup {
                SettingsRow(Icons.Outlined.Backup, Lang.t("Daily auto-backup"),
                    h.store.meta("lastAutoBackup")?.toLongOrNull()
                        ?.let { Lang.tf("Last: %1\$s", auditTime(it)) } ?: Lang.t("Saves itself inside the phone"),
                    trailing = {
                        Switch(autoBk, { autoBk = it; h.store.setMeta("autoBackup", if (it) "1" else "0") })
                    })
            }
            SectionCard {
                Text(Lang.t("Sync"), fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Navy)
                Text(syncSubtitle, fontSize = 13.sp, color = GrayText)
                OutlinedButton(onClick = { doSync(h) },
                    Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp)) {
                    Icon(Icons.Outlined.Sync, contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(Lang.t("Sync now"), maxLines = 1, softWrap = false)
                }
            }
        }
        "printer" -> SettingsSubPage(Lang.t("Printer"), { page = "main" }) {
            SectionCard {
                Text(Lang.t("Thermal printer (58 / 80 mm)"), fontWeight = FontWeight.Bold,
                    fontSize = 16.sp, color = Navy)
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Bluetooth", "Wi-Fi", "USB").forEach { t ->
                        FilterChip(transport == t, { transport = t },
                            label = { Text(t, fontSize = 12.sp, maxLines = 1, softWrap = false) })
                    }
                    listOf("58", "80").forEach { w ->
                        FilterChip(width == w, { width = w },
                            label = { Text("$w ${if (Lang.urdu) "ملی میٹر" else "mm"}", fontSize = 12.sp, maxLines = 1, softWrap = false) })
                    }
                }
                if (transport == "Bluetooth") {
                    OutlinedButton(onClick = { btPerm.launch(Manifest.permission.BLUETOOTH_CONNECT); h.refresh() },
                        Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(14.dp)) {
                        Text(Lang.t("Choose Bluetooth printer"), maxLines = 1, softWrap = false)
                    }
                    ThermalPrinter.pairedBluetooth(context).forEach { (name, address) ->
                        Row(Modifier.clickable {
                            h.store.setMeta("printerAddress", address); h.refresh()
                            Toast.makeText(context, Lang.tf("%1\$s selected", name), Toast.LENGTH_SHORT).show()
                        }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(h.store.meta("printerAddress") == address, null)
                            Text(name, fontSize = 14.sp, color = Ink,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (transport == "Wi-Fi") OutlinedTextField(printerIp, { printerIp = it },
                    label = { Text(Lang.t("Printer IP")) }, singleLine = true,
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(feed, { feed = it },
                    label = { Text(Lang.t("Empty lines at the end (2 is fine)")) },
                    singleLine = true, shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(cut, { cut = it }); Text(Lang.t("Auto-cut"), color = Ink)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        h.store.setMeta("printerTransport", transport); h.store.setMeta("printerWidth", width)
                        h.store.setMeta("printerFeed", feed); h.store.setMeta("printerCut", if (cut) "1" else "0")
                        h.store.setMeta("printerIp", printerIp.trim())
                        Toast.makeText(context, Lang.t("Printer settings saved"), Toast.LENGTH_SHORT).show()
                    }, Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(14.dp)) {
                        Text(Lang.t("Save"), maxLines = 1, softWrap = false) }
                    OutlinedButton(onClick = {
                        h.store.setMeta("printerTransport", transport); h.store.setMeta("printerWidth", width)
                        h.store.setMeta("printerFeed", feed); h.store.setMeta("printerCut", if (cut) "1" else "0")
                        h.store.setMeta("printerIp", printerIp.trim())
                        printStyled(h, context, listOf(
                            PrintLine(Lang.t("MOOSA KHATA"), PrintAlign.CENTER, bold = true, doubleHeight = true),
                            PrintLine(Lang.t("Test print"), PrintAlign.CENTER),
                            PrintLine("-".repeat(ThermalPrinter.columns(width.toIntOrNull() ?: 80))),
                            PrintLine(Lang.tf("Width: %1\$s mm", width), PrintAlign.CENTER),
                            PrintLine(Lang.t("Roll stops here."), PrintAlign.CENTER)))
                    }, Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(14.dp)) {
                        Text(Lang.t("Test print"), maxLines = 1, softWrap = false) }
                }
            }
        }
        "naam" -> SettingsSubPage(Lang.t("Names"), { page = "main" }) {
            SectionCard {
                OutlinedTextField(shopName, { shopName = it },
                    label = { Text(Lang.t("Shop name (optional)")) },
                    singleLine = true, shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(userName, { userName = it }, label = { Text(Lang.t("Your name")) },
                    singleLine = true, shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    h.emit("shop_settings", "", today(), JSONObject().put("name", shopName.trim())
                        .put("address", state.shop.address).put("phone", state.shop.phone))
                    if (userName.isNotBlank()) h.store.setMeta("authorName", userName.trim())
                    Toast.makeText(context, Lang.t("Saved"), Toast.LENGTH_SHORT).show(); h.refresh()
                }, Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(14.dp)) {
                    Text(Lang.t("Save"), maxLines = 1, softWrap = false)
                }
            }
        }
        else -> {
            val historyRows = remember(h.tick) { auditRows(h.store.allEvents(h.workspaceId), state) }
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)
                .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(Lang.t("Settings"), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Navy)
                // Khata card: naam + code chhota + Share
                Row(
                    Modifier.fillMaxWidth()
                        .background(Color.White, RoundedCornerShape(20.dp))
                        .border(1.dp, BorderLight, RoundedCornerShape(20.dp))
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(52.dp).background(Color(0xFFDFF3F0), CircleShape),
                        contentAlignment = Alignment.Center) {
                        Text((state.shop.name.ifBlank { h.authorName }).trim().take(1)
                            .uppercase().ifBlank { "M" },
                            fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Teal)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(state.shop.name.ifBlank { Lang.t("My account") }, fontSize = 17.sp,
                            fontWeight = FontWeight.Bold, color = Navy,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOf(h.authorName,
                            if (h.khataCode.isNotBlank()) Lang.tf("Code: %1\$s", h.khataCode) else "")
                            .filter { it.isNotBlank() }.joinToString(" · "),
                            fontSize = 13.sp, color = GrayText,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (h.khataCode.isNotBlank()) {
                        // Sirf icon gola — "Share" lafz ke sath naam/code kat raha tha.
                        Box(Modifier.size(42.dp).background(Teal, CircleShape)
                            .clickable { shareCode() },
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.Outlined.Share, contentDescription = Lang.t("Share code"),
                                tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                    }
                }
                // Grouping (2026-12-25): har group alag card, chhoti caps
                // heading. Status pill sach par hai — Sync pending asal
                // outbox count, Synced sirf jab lastSync ho aur pending 0,
                // Printer Connected sirf jab asal printer chuna/IP set ho.
                SettingsGroupHeading(Lang.t("Language"))
                SettingsGroup {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        LanguageSelect(h, Modifier.fillMaxWidth())
                    }
                }
                SettingsGroupHeading(Lang.t("BUSINESS & ACCOUNT"))
                SettingsGroup {
                    SettingsRow(Icons.Outlined.Person, Lang.t("Names"),
                        state.shop.name.ifBlank { h.authorName }.ifBlank { Lang.t("Shop and your name") },
                        onClick = { page = "naam" })
                    SettingsDivider()
                    SettingsRow(Icons.Outlined.VpnKey, Lang.t("Account code"),
                        if (h.khataCode.isNotBlank()) h.khataCode else Lang.t("Make or apply a code"),
                        onClick = { page = "code" })
                }
                SettingsGroupHeading(Lang.t("DATA & REPORTS"))
                SettingsGroup {
                    SettingsRow(Icons.Outlined.Backup, Lang.t("Backup"),
                        Lang.t("PDF and backup file"), onClick = { page = "backup" })
                    SettingsDivider()
                    SettingsRow(Icons.Outlined.Assessment, Lang.t("Report"),
                        Lang.t("Share PDF / Excel"), onClick = { page = "report" })
                    SettingsDivider()
                    SettingsRow(Icons.Outlined.Sync, Lang.t("Sync"), syncSubtitle,
                        pill = when {
                            pending > 0 -> Lang.tf("%1\$s to send", pending)
                            h.syncStatus.connectedBrokers > 0 && lastSync != null -> Lang.t("Synced")
                            h.syncStatus.connectedBrokers == 0 -> Lang.t("No internet")
                            else -> null
                        },
                        pillGreen = pending == 0 && h.syncStatus.connectedBrokers > 0,
                        onClick = { doSync(h) })
                }
                SettingsGroupHeading(Lang.t("SECURITY & HARDWARE"))
                SettingsGroup {
                    SettingsRow(Icons.Outlined.Fingerprint, Lang.t("Fingerprint lock"),
                        Lang.t("Fingerprint / PIN on open"),
                        trailing = {
                            Switch(bioLock, { on ->
                                // Setup/change dono par confirm lazmi
                                // (2026-12-25): app ke andar alag PIN nahi
                                // banta, phone wala fingerprint/PIN use
                                // hota hai. ON pehli dafa confirm ho to hi
                                // lock lage; OFF bhi confirm ke baghair
                                // nahi, warna koi bhi lock band kar dega.
                                // Confirm na ho to toggle waisa hi rahe.
                                if (!biometricAvailable(context)) {
                                    Toast.makeText(context,
                                        Lang.t("No fingerprint or PIN is set on this phone. First set a fingerprint or PIN in phone Settings."),
                                        Toast.LENGTH_LONG).show()
                                } else {
                                    val activity = context as? FragmentActivity
                                    if (activity == null) {
                                        Toast.makeText(context,
                                            Lang.t("Could not open fingerprint check"),
                                            Toast.LENGTH_LONG).show()
                                    } else promptBiometric(activity, {
                                        bioLock = on
                                        h.store.setMeta("biometricLock", if (on) "1" else "0")
                                        Toast.makeText(context,
                                            if (on) Lang.t("Fingerprint lock is on")
                                            else Lang.t("Fingerprint lock is off"),
                                            Toast.LENGTH_SHORT).show()
                                    }, { msg ->
                                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                    },
                                        title = if (on) Lang.t("Turn on fingerprint lock")
                                                else Lang.t("Turn off fingerprint lock"),
                                        subtitle = Lang.t("Confirm with fingerprint or phone PIN"))
                                }
                            })
                        })
                    SettingsDivider()
                    SettingsRow(Icons.Outlined.Print, Lang.t("Printer"),
                        "$width ${if (Lang.urdu) "ملی میٹر" else "mm"} · $transport",
                        pill = if (!h.store.meta("printerAddress").isNullOrBlank() ||
                            !h.store.meta("printerIp").isNullOrBlank()) Lang.t("Connected") else null,
                        onClick = { page = "printer" })
                }
                SettingsGroupHeading(Lang.t("ACTIVITY"))
                SettingsGroup {
                    SettingsRow(Icons.Outlined.History, Lang.t("Change history"),
                        historyRows.firstOrNull()?.let {
                            Lang.tf("Last: %1\$s %2\$s · %3\$s", auditDayLabel(it.event.createdAt), auditClock(it.event.createdAt), historyRows.size)
                        } ?: Lang.t("No changes yet"),
                        onClick = { page = "history" })
                }
                Text("Moosa Khata v1.4.0", color = GrayText, fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                Spacer(Modifier.height(4.dp))
            }
        }
    }
    confirmSwitch?.let { (code, role) ->
        AlertDialog(onDismissRequest = { confirmSwitch = null },
            title = { Text(if (role == "Owner") Lang.t("Create new account?") else Lang.t("Apply this code?")) },
            text = {
                Text(if (role == "Owner")
                    Lang.tf("A new empty account for \"%1\$s\" will open. Old data will not be deleted — apply your old code and that data will come back.", code)
                else
                    Lang.tf("The account for \"%1\$s\" will open. Apply your own code again and your data will come back.", code))
            },
            confirmButton = {
                Button(onClick = {
                    confirmSwitch = null
                    // Wahi code check jo pehli screen par hai.
                    Thread {
                        val result = checkAccountCode(code)
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            when {
                                role == "Owner" && result == CodeCheck.IN_USE -> Toast.makeText(context,
                                    Lang.t("This code is already in use. Join it, or make another code."),
                                    Toast.LENGTH_LONG).show()
                                role != "Owner" && result == CodeCheck.FREE -> Toast.makeText(context,
                                    Lang.t("No account found for this code. Check the code, or make a new account."),
                                    Toast.LENGTH_LONG).show()
                                else -> {
                                    switchKhata(code, role); newCode = ""; joinCode = ""
                                    h.autoSync.start(); h.autoSync.poke()
                                    Toast.makeText(context,
                                        if (result == CodeCheck.OFFLINE)
                                            Lang.tf("Account changed — code: %1\$s. No internet, sync will start by itself.", code)
                                        else Lang.tf("Account changed — code: %1\$s", code),
                                        Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }.apply { isDaemon = true; start() }
                }, shape = RoundedCornerShape(14.dp)) {
                    Text(if (role == "Owner") Lang.t("Create new account") else Lang.t("Apply this code"),
                        maxLines = 1, softWrap = false)
                }
            },
            dismissButton = { TextButton(onClick = { confirmSwitch = null }) { Text(Lang.t("Cancel")) } })
    }
}
