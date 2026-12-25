package com.owesistudio.moosakhata

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Auto sync (2026-12-25, FAISAL: "auto wala karo, sara setup sab kuch,
 * next APK mein full working"). User sirf shop code lagata hai, baqi sab
 * khud: app khulte hi, har entry/change ke baad, internet wapis aane par.
 *
 * Tareeqa Kharcha/Supplier Khata wala hai: free public MQTT brokers par
 * retained messages. Farq ye hai ke yahan har cheez AES-256-GCM band
 * (encrypted) jati hai code se bani key se, aur topic mein code kabhi
 * nahi aata — sirf workspace ka hash (mk-...) aata hai. Broker par sirf
 * band data hai; galat code wala khol hi nahi sakta.
 *
 * Har event alag retained message hai (e/<eventId>): dono phone ek sath
 * entry karen to dono rehte hain, koi overwrite nahi. Merge ID se hota
 * hai (dedupe). Supplier fields par aakhri tabdeeli (createdAt) jeet-ti
 * hai kyunke events waqt ki tarteeb mein lagte hain; ledger entry kabhi
 * overwrite nahi hoti, correction void event se hoti hai jo sync hota hai.
 *
 * Bill picture chunks mein jati hai (att/<sha>/<hissa>) + chhota meta
 * marker (attmeta/<sha>) taake pata chale kis broker par picture hai.
 *
 * Live broker test 2026-12-25: EMQX public par retained message wapis
 * nahi mila (publish PUBACK aaya, naya connection subscribe par khali),
 * live delivery theek thi. Is liye retained ke sath sync-request bhi
 * hai: naya phone req bhejta hai, online phone poora hisaab dobara
 * bhej deta hai. Har broker par jo event nahi dikha woh heal mein
 * dobara jata hai — ek broker retained na rakhe to bhi data pohnchta hai.
 */
object SyncTopics {
    fun registry(ws: String) = "moosa-khata/v1/$ws/registry"
    fun event(ws: String, eventId: String) = "moosa-khata/v1/$ws/e/$eventId"
    fun eventsWild(ws: String) = "moosa-khata/v1/$ws/e/+"
    fun attMeta(ws: String, sha: String) = "moosa-khata/v1/$ws/attmeta/$sha"
    fun attMetaWild(ws: String) = "moosa-khata/v1/$ws/attmeta/+"
    fun attChunk(ws: String, sha: String, index: Int) = "moosa-khata/v1/$ws/att/$sha/$index"
    fun attChunksWild(ws: String, sha: String) = "moosa-khata/v1/$ws/att/$sha/+"
    fun syncRequest(ws: String, deviceId: String) = "moosa-khata/v1/$ws/req/$deviceId"
    fun syncRequestsWild(ws: String) = "moosa-khata/v1/$ws/req/+"
}

object SyncPayload {
    /** Ek chunk mein kitne asal bytes — band envelope ke sath bhi chhota packet. */
    const val CHUNK_BYTES = 100_000

    fun encodeEvent(key: ByteArray, e: Event): ByteArray =
        Crypto.encrypt(key, e.toJson().toString().toByteArray(Charsets.UTF_8))

    fun decodeEvent(key: ByteArray, payload: ByteArray): Event =
        Event.fromJson(JSONObject(String(Crypto.decrypt(key, payload), Charsets.UTF_8)))

    fun encodeRegistry(key: ByteArray, workspaceId: String, createdAt: Long): ByteArray =
        Crypto.encrypt(key, JSONObject().put("app", "Moosa Khata").put("workspaceId", workspaceId)
            .put("createdAt", createdAt).toString().toByteArray(Charsets.UTF_8))

    fun encodeAttMeta(key: ByteArray, sha: String, size: Long): ByteArray =
        Crypto.encrypt(key, JSONObject().put("sha256", sha).put("size", size)
            .put("chunks", chunkCount(size)).toString().toByteArray(Charsets.UTF_8))

    fun chunkCount(size: Long): Int =
        if (size <= 0) 1 else ((size + CHUNK_BYTES - 1) / CHUNK_BYTES).toInt()

    fun splitChunks(bytes: ByteArray): List<ByteArray> {
        if (bytes.isEmpty()) return listOf(ByteArray(0))
        return (0 until chunkCount(bytes.size.toLong())).map { i ->
            val from = i * CHUNK_BYTES
            bytes.copyOfRange(from, minOf(bytes.size, from + CHUNK_BYTES))
        }
    }

    fun joinChunks(parts: List<ByteArray>): ByteArray {
        val out = ByteArray(parts.sumOf { it.size })
        var off = 0
        for (p in parts) { p.copyInto(out, off); off += p.size }
        return out
    }
}

/** Merge ka asal qanoon — pure, unit test hota hai. */
object SyncMerge {
    /** Dono taraf ke events milao: ID se dedupe, waqt ki tarteeb. */
    fun merge(local: List<Event>, remote: List<Event>): List<Event> {
        val byId = LinkedHashMap<String, Event>()
        for (e in local) byId[e.id] = e
        for (e in remote) if (e.id !in byId) byId[e.id] = e
        return byId.values.sortedWith(compareBy<Event>({ it.createdAt }, { it.id }))
    }

    fun stateOf(events: List<Event>): LedgerState {
        val s = LedgerState()
        merge(events, emptyList()).forEach { s.apply(it) }
        return s
    }
}

enum class CodeCheck { IN_USE, FREE, OFFLINE }

/** Code check ka faisla — pure. Online jawab hi asal hai. */
fun codeCheckDecision(found: Boolean, online: Boolean): CodeCheck = when {
    found -> CodeCheck.IN_USE
    online -> CodeCheck.FREE
    else -> CodeCheck.OFFLINE
}

data class SyncStatus(
    val connectedBrokers: Int = 0,
    val syncing: Boolean = false,
    val lastSync: Long? = null,
    val lastError: String = ""
)

val SYNC_BROKERS = listOf("broker.hivemq.com", "broker.emqx.io", "test.mosquitto.org")

/**
 * Code pehle se istemal mein hai ya nahi — registry retained message
 * dekh kar. Background thread se bulana hai (network). Code topic mein
 * nahi jata, sirf us ka workspace hash jata hai.
 */
fun checkAccountCode(code: String, timeoutMs: Long = 6000): CodeCheck {
    val ws = Crypto.workspaceIdForCode(code)
    val found = AtomicBoolean(false)
    val online = AtomicBoolean(false)
    val clients = SYNC_BROKERS.map { host ->
        MqttClient(host, clientId = "mk-check-${uid().take(8)}",
            onMessage = { _, topic, payload ->
                if (topic == SyncTopics.registry(ws) && payload.isNotEmpty()) found.set(true)
            },
            onState = { _, _ -> })
    }
    val threads = clients.map { c ->
        Thread {
            if (c.connect(8000) && c.subscribe(listOf(SyncTopics.registry(ws)), 6000)) online.set(true)
        }.apply { isDaemon = true; start() }
    }
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline && !found.get()) {
        // Jawab aa gaya aur koi broker online hai to thoda aur ruk kar
        // retained message ka mauqa do, phir faisla karo.
        if (online.get() && System.currentTimeMillis() > deadline - timeoutMs + 3500) break
        try { Thread.sleep(150) } catch (e: InterruptedException) { break }
    }
    clients.forEach { it.close() }
    threads.forEach { it.join(300) }
    return codeCheckDecision(found.get(), online.get())
}

class AutoSyncEngine(
    private val context: Context,
    private val store: Store,
    private val keyProvider: () -> ByteArray?,
    private val workspaceProvider: () -> String,
    private val deviceId: String,
    private val onChanged: () -> Unit,
    private val onStatus: (SyncStatus) -> Unit
) {
    @Volatile private var running = false
    @Volatile private var pokeFlag = true
    @Volatile private var forceReconnect = false
    @Volatile private var status = SyncStatus()
    private var manager: Thread? = null
    private var currentWs = ""
    private val clients = ConcurrentHashMap<String, MqttClient>()
    private val connecting = ConcurrentHashMap.newKeySet<String>()
    private val nextTryAt = ConcurrentHashMap<String, Long>()
    private val burstDoneAt = ConcurrentHashMap<String, Long>()
    private val lastMsgAt = ConcurrentHashMap<String, Long>()
    private val seenEvents = ConcurrentHashMap<String, MutableSet<String>>()
    private val seenAttMeta = ConcurrentHashMap<String, MutableSet<String>>()
    private val registrySeen = ConcurrentHashMap.newKeySet<String>()
    private val attSubscribed = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var manualCallback: ((String) -> Unit)? = null
    @Volatile private var manualDeadline = 0L

    fun start() {
        if (running) { poke(); return }
        running = true
        registerConnectivity()
        manager = Thread({ managerLoop() }, "mk-autosync").apply { isDaemon = true; start() }
    }

    fun poke() { pokeFlag = true }

    /** Settings wala Sync now — asal cycle chalata hai, jawab bhi deta hai. */
    fun syncNow(callback: (String) -> Unit) {
        start()
        manualCallback = callback
        manualDeadline = System.currentTimeMillis() + 15000
        forceReconnect = true
        pokeFlag = true
    }

    private fun registerConnectivity() {
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
            cm.registerNetworkCallback(req, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    // Internet wapis: foran dobara judo, pending khud jayega.
                    nextTryAt.clear(); forceReconnect = true; pokeFlag = true
                }
                override fun onLost(network: Network) { pokeFlag = true }
            })
        } catch (e: Exception) { /* permission na ho to bhi retry loop hai */ }
    }

    private fun setStatus(s: SyncStatus) {
        status = s
        try { onStatus(s) } catch (e: Exception) { }
    }

    private fun managerLoop() {
        var backoffMs = 4000L
        while (running) {
            try {
                val ws = workspaceProvider()
                val key = keyProvider()
                if (ws.isBlank() || key == null) { sleep(1000); continue }
                if (ws != currentWs) resetForWorkspace(ws)
                ensureConnections(ws)
                val connected = clients.values.count { it.connected }
                val now = System.currentTimeMillis()
                var didWork = false
                if (connected > 0) {
                    // Burst (retained) khatam honay ke baad har broker ko
                    // woh bhejo jo us ke paas nahi — khud theek honay wala.
                    for (c in clients.values.filter { it.connected }) {
                        val quietSince = maxOf(burstDoneAt[c.host] ?: 0L, lastMsgAt[c.host] ?: 0L)
                        if (burstDoneAt[c.host] != null && now - quietSince > 2500 &&
                            healBroker(c, ws, key)) didWork = true
                    }
                    if (pokeFlag) {
                        pokeFlag = false
                        if (publishPending(ws, key)) didWork = true
                        subscribeMissingAttachments(ws)
                    }
                }
                val pending = store.pendingEvents(ws).size
                val lastSync = store.meta("lastSync")?.toLongOrNull()
                if (connected > 0 && pending == 0 && burstDoneAt.isNotEmpty()) {
                    store.setMeta("lastSync", now.toString())
                    store.setMeta("lastSyncError", "")
                }
                setStatus(SyncStatus(
                    connectedBrokers = connected,
                    syncing = connected > 0 && (pending > 0 || burstDoneAt.size < connected),
                    lastSync = store.meta("lastSync")?.toLongOrNull() ?: lastSync,
                    lastError = if (connected == 0) Lang.t("No internet") else ""
                ))
                manualCallback?.let { cb ->
                    when {
                        connected > 0 && pending == 0 -> {
                            manualCallback = null
                            cb(Lang.t("Sync done — everything is sent"))
                        }
                        now > manualDeadline -> {
                            manualCallback = null
                            cb(if (connected == 0)
                                Lang.tf("No internet — %1\$s changes will send by themselves when internet comes", pending)
                            else Lang.tf("Sync is running — %1\$s changes left to send", pending))
                        }
                    }
                }
                if (didWork) backoffMs = 4000L
                sleep(700)
            } catch (e: Exception) {
                store.setMeta("lastSyncError", e.message ?: "")
                sleep(backoffMs)
                backoffMs = minOf(backoffMs * 2, 60000L)
            }
        }
    }

    private fun sleep(ms: Long) { try { Thread.sleep(ms) } catch (e: InterruptedException) { } }

    private fun resetForWorkspace(ws: String) {
        clients.values.forEach { it.close() }
        clients.clear(); burstDoneAt.clear(); lastMsgAt.clear()
        seenEvents.clear(); seenAttMeta.clear(); registrySeen.clear()
        attSubscribed.clear(); nextTryAt.clear()
        currentWs = ws
        pokeFlag = true
    }

    private fun ensureConnections(ws: String) {
        val now = System.currentTimeMillis()
        for (host in SYNC_BROKERS) {
            val existing = clients[host]
            if (existing != null && existing.connected && !forceReconnect) continue
            if (host in connecting) continue
            if (!forceReconnect && now < (nextTryAt[host] ?: 0L)) continue
            connecting.add(host)
            Thread {
                try {
                    existing?.close()
                    burstDoneAt.remove(host)
                    val client = MqttClient(host, clientId = "mk-${deviceId.take(8)}-${uid().take(6)}",
                        onMessage = { c, topic, payload -> onBrokerMessage(c, topic, payload) },
                        onState = { c, up ->
                            if (!up) {
                                burstDoneAt.remove(c.host)
                                nextTryAt[c.host] = System.currentTimeMillis() + 8000
                            }
                            pokeFlag = true
                        })
                    clients[host] = client
                    if (client.connect() && client.subscribe(listOf(
                            SyncTopics.registry(ws), SyncTopics.eventsWild(ws),
                            SyncTopics.attMetaWild(ws), SyncTopics.syncRequestsWild(ws)))) {
                        // Naya/online phone: doosre phone se poora hisaab mango
                        // (retained na mile to bhi data aa jaye).
                        client.publish(SyncTopics.syncRequest(ws, deviceId),
                            SyncPayload.encodeRegistry(keyProvider() ?: ByteArray(32), ws,
                                System.currentTimeMillis()), retained = false)
                        burstDoneAt[host] = System.currentTimeMillis()
                        lastMsgAt[host] = System.currentTimeMillis()
                        pokeFlag = true
                    } else {
                        client.close()
                        nextTryAt[host] = System.currentTimeMillis() + 15000
                    }
                } catch (e: Exception) {
                    nextTryAt[host] = System.currentTimeMillis() + 15000
                } finally {
                    connecting.remove(host)
                }
            }.apply { isDaemon = true; start() }
        }
        if (forceReconnect) forceReconnect = false
    }

    private fun onBrokerMessage(client: MqttClient, topic: String, payload: ByteArray) {
        val ws = currentWs
        if (ws.isBlank() || payload.isEmpty()) return
        lastMsgAt[client.host] = System.currentTimeMillis()
        val key = keyProvider() ?: return
        try {
            when {
                topic.startsWith("moosa-khata/v1/$ws/req/") -> {
                    val from = topic.substringAfterLast("/")
                    if (from != deviceId) {
                        // Doosra phone hisaab mang raha hai: is broker par
                        // jo usay nahi mila hoga woh sab dobara bhejo.
                        seenEvents.remove(client.host)
                        seenAttMeta.remove(client.host)
                        registrySeen.remove(client.host)
                        burstDoneAt[client.host] = System.currentTimeMillis() - 10000
                        lastMsgAt[client.host] = System.currentTimeMillis() - 10000
                        pokeFlag = true
                    }
                }
                topic == SyncTopics.registry(ws) -> registrySeen.add(client.host)
                topic.startsWith("moosa-khata/v1/$ws/e/") -> {
                    val id = topic.substringAfterLast("/")
                    seenEvents.getOrPut(client.host) { ConcurrentHashMap.newKeySet() }.add(id)
                    val event = SyncPayload.decodeEvent(key, payload)
                    // Doosre khate ka event is khate mein kabhi nahi ghusega.
                    if (event.workspaceId == ws && store.insertEvent(event, synced = true)) {
                        onChanged(); pokeFlag = true
                    }
                }
                topic.startsWith("moosa-khata/v1/$ws/attmeta/") -> {
                    val sha = topic.substringAfterLast("/")
                    seenAttMeta.getOrPut(client.host) { ConcurrentHashMap.newKeySet() }.add(sha)
                    pokeFlag = true
                }
                topic.startsWith("moosa-khata/v1/$ws/att/") -> {
                    val parts = topic.split("/")
                    if (parts.size >= 6) {
                        val sha = parts[4]
                        val index = parts[5].toIntOrNull() ?: return
                        val plain = Crypto.decrypt(key, payload)
                        saveChunk(sha, index, plain)
                        tryAssemble(ws, sha)
                    }
                }
            }
        } catch (e: Exception) {
            // Galat code / kharab packet: chup chaap chhodo, hisaab mehfooz hai.
        }
    }

    /** Is broker ke paas jo nahi, woh isay bhejo. Kuch bheja to true. */
    private fun healBroker(client: MqttClient, ws: String, key: ByteArray): Boolean {
        var sent = false
        if (client.host !in registrySeen) {
            if (client.publish(SyncTopics.registry(ws),
                    SyncPayload.encodeRegistry(key, ws, System.currentTimeMillis()))) {
                registrySeen.add(client.host); sent = true
            }
        }
        val seen = seenEvents[client.host] ?: emptySet()
        for (e in store.allEvents(ws)) {
            if (e.id in seen) continue
            if (client.publish(SyncTopics.event(ws, e.id), SyncPayload.encodeEvent(key, e))) {
                seenEvents.getOrPut(client.host) { ConcurrentHashMap.newKeySet() }.add(e.id)
                store.markEventSynced(e.id)
                sent = true
            } else break
        }
        val seenAtt = seenAttMeta[client.host] ?: emptySet()
        for (row in referencedAttachments(ws)) {
            if (row.ref.sha256 in seenAtt) continue
            if (publishAttachment(client, ws, key, row)) {
                seenAttMeta.getOrPut(client.host) { ConcurrentHashMap.newKeySet() }.add(row.ref.sha256)
                store.markAttachmentSynced(row.ref.id)
                sent = true
            }
        }
        return sent
    }

    /** Pending events/pictures sab jude brokers ko; ek ka PUBACK bhi confirm hai. */
    private fun publishPending(ws: String, key: ByteArray): Boolean {
        val connected = clients.values.filter { it.connected }
        if (connected.isEmpty()) return false
        var sent = false
        for (e in store.pendingEvents(ws)) {
            var acked = false
            for (c in connected) {
                if (c.publish(SyncTopics.event(ws, e.id), SyncPayload.encodeEvent(key, e))) {
                    acked = true
                    seenEvents.getOrPut(c.host) { ConcurrentHashMap.newKeySet() }.add(e.id)
                }
            }
            if (acked) { store.markEventSynced(e.id); sent = true }
        }
        for (row in referencedAttachments(ws).filter { !it.synced }) {
            var acked = false
            for (c in connected) if (publishAttachment(c, ws, key, row)) acked = true
            if (acked) { store.markAttachmentSynced(row.ref.id); sent = true }
        }
        if (sent) onChanged()
        return sent
    }

    private fun referencedAttachments(ws: String): List<Store.AttRow> {
        val events = store.allEvents(ws)
        val eventIds = events.map { it.id }.toHashSet()
        val shas = events.flatMap { e ->
            val arr = e.payload.optJSONArray("attachments")
            if (arr == null) emptyList()
            else (0 until arr.length()).map { arr.getJSONObject(it).optString("sha256") }
        }.toHashSet()
        return store.allAttachments().filter {
            (it.entryId in eventIds || it.ref.sha256 in shas) &&
                store.attachmentBytes(it.ref.id) != null
        }
    }

    private fun publishAttachment(client: MqttClient, ws: String, key: ByteArray, row: Store.AttRow): Boolean {
        val bytes = store.attachmentBytes(row.ref.id) ?: return false
        if (sha256Hex(bytes) != row.ref.sha256) return false
        val chunks = SyncPayload.splitChunks(bytes)
        for ((i, chunk) in chunks.withIndex()) {
            if (!client.publish(SyncTopics.attChunk(ws, row.ref.sha256, i),
                    Crypto.encrypt(key, chunk))) return false
        }
        return client.publish(SyncTopics.attMeta(ws, row.ref.sha256),
            SyncPayload.encodeAttMeta(key, row.ref.sha256, bytes.size.toLong()))
    }

    /** Jo bill picture phone mein nahi, us ke chunks mango. */
    private fun subscribeMissingAttachments(ws: String) {
        val haveSha = store.allAttachments().map { it.ref.sha256 }.toHashSet()
        val wanted = mutableSetOf<String>()
        for (e in store.allEvents(ws)) {
            val arr = e.payload.optJSONArray("attachments") ?: continue
            for (i in 0 until arr.length()) {
                val sha = arr.getJSONObject(i).optString("sha256")
                if (sha.isNotBlank() && sha !in haveSha) wanted.add(sha)
            }
        }
        for (sha in wanted) {
            for (c in clients.values.filter { it.connected }) {
                val tag = "${c.host}:$sha"
                if (tag in attSubscribed) continue
                attSubscribed.add(tag)
                Thread {
                    if (!c.subscribe(listOf(SyncTopics.attChunksWild(ws, sha))))
                        attSubscribed.remove(tag)
                }.apply { isDaemon = true; start() }
            }
        }
    }

    private fun chunkDir(sha: String): File =
        File(store.appContext.filesDir, "att-parts/$sha").apply { mkdirs() }

    private fun saveChunk(sha: String, index: Int, plain: ByteArray) {
        File(chunkDir(sha), "$index.part").writeBytes(plain)
    }

    private fun tryAssemble(ws: String, sha: String) {
        // Asal naam/size entry ke reference se milta hai.
        var ref: AttachmentRef? = null
        var entryId = ""
        for (e in store.allEvents(ws)) {
            val arr = e.payload.optJSONArray("attachments") ?: continue
            for (i in 0 until arr.length()) {
                val r = AttachmentRef.fromJson(arr.getJSONObject(i))
                if (r.sha256 == sha) { ref = r; entryId = e.id }
            }
        }
        val wanted = ref ?: return
        val count = SyncPayload.chunkCount(wanted.size)
        val parts = mutableListOf<ByteArray>()
        for (i in 0 until count) {
            val f = File(chunkDir(sha), "$i.part")
            if (!f.exists()) return
            parts.add(f.readBytes())
        }
        val bytes = SyncPayload.joinChunks(parts)
        if (bytes.size.toLong() != wanted.size || sha256Hex(bytes) != sha) return
        store.saveAttachment(wanted, entryId, bytes, synced = true)
        chunkDir(sha).deleteRecursively()
        onChanged()
    }
}
