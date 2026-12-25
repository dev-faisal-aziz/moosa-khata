package com.owesistudio.moosakhata

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Chhota MQTT 3.1.1 client (TLS, QoS 1, retained) — koi bahar ki library
 * nahi. Kharcha/Supplier Khata web par yehi protocol WebSocket se chalta
 * hai; Android par seedha TLS socket (port 8883) use hota hai.
 * Packet banana/parhna alag object mein hai taake unit test ho sake.
 */
object MqttWire {
    fun remainingLength(n: Int): ByteArray {
        val out = ByteArrayOutputStream()
        var v = n
        do {
            var d = v % 128
            v /= 128
            if (v > 0) d = d or 128
            out.write(d)
        } while (v > 0)
        return out.toByteArray()
    }

    fun utf(s: String): ByteArray {
        val b = s.toByteArray(Charsets.UTF_8)
        return byteArrayOf((b.size shr 8).toByte(), b.size.toByte()) + b
    }

    private fun packet(type: Int, body: ByteArray): ByteArray =
        byteArrayOf(type.toByte()) + remainingLength(body.size) + body

    fun connectPacket(clientId: String, keepAliveSec: Int = 60): ByteArray {
        val body = utf("MQTT") + byteArrayOf(4, 0x02) +
            byteArrayOf((keepAliveSec shr 8).toByte(), keepAliveSec.toByte()) + utf(clientId)
        return packet(0x10, body)
    }

    fun subscribePacket(packetId: Int, topics: List<String>): ByteArray {
        var body = byteArrayOf((packetId shr 8).toByte(), packetId.toByte())
        for (t in topics) body += utf(t) + byteArrayOf(1) // QoS 1
        return packet(0x82, body)
    }

    /** QoS 1 + retained publish. Packet id PUBACK se milan ke liye hai. */
    fun publishPacket(topic: String, payload: ByteArray, packetId: Int, retained: Boolean = true): ByteArray {
        val header = 0x30 or (1 shl 1) or (if (retained) 1 else 0)
        val body = utf(topic) +
            byteArrayOf((packetId shr 8).toByte(), packetId.toByte()) + payload
        return packet(header, body)
    }

    fun pubAckPacket(packetId: Int): ByteArray =
        packet(0x40, byteArrayOf((packetId shr 8).toByte(), packetId.toByte()))

    fun pingPacket(): ByteArray = byteArrayOf(0xC0.toByte(), 0)
    fun disconnectPacket(): ByteArray = byteArrayOf(0xE0.toByte(), 0)

    data class Incoming(val topic: String, val payload: ByteArray, val packetId: Int, val qos: Int)

    /** Aaye hue PUBLISH packet ko topic + payload mein todo. */
    fun parsePublish(header: Int, body: ByteArray): Incoming {
        require(body.size >= 2) { Lang.t("Short MQTT publish") }
        val topicLen = ((body[0].toInt() and 0xFF) shl 8) or (body[1].toInt() and 0xFF)
        require(body.size >= 2 + topicLen) { Lang.t("Short MQTT topic") }
        val topic = String(body, 2, topicLen, Charsets.UTF_8)
        val qos = (header shr 1) and 3
        var off = 2 + topicLen
        var packetId = 0
        if (qos > 0) {
            require(body.size >= off + 2) { Lang.t("Short MQTT packet id") }
            packetId = ((body[off].toInt() and 0xFF) shl 8) or (body[off + 1].toInt() and 0xFF)
            off += 2
        }
        return Incoming(topic, body.copyOfRange(off, body.size), packetId, qos)
    }

    fun packetIdOf(body: ByteArray): Int =
        if (body.size >= 2) ((body[0].toInt() and 0xFF) shl 8) or (body[1].toInt() and 0xFF) else 0

    /** Ek poora packet parho. Stream band ho to null. */
    fun readPacket(input: InputStream): Pair<Int, ByteArray>? {
        val first = input.read()
        if (first < 0) return null
        var multiplier = 1
        var length = 0
        var digits = 0
        while (true) {
            val d = input.read()
            if (d < 0) return null
            length += (d and 127) * multiplier
            multiplier *= 128
            digits++
            if (d and 128 == 0) break
            require(digits < 4) { Lang.t("Bad MQTT remaining length") }
        }
        require(length <= 8 * 1024 * 1024) { Lang.t("MQTT packet too large") }
        val body = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(body, read, length - read)
            if (n < 0) return null
            read += n
        }
        return first to body
    }
}

/**
 * Ek broker se connection. Publish QoS 1 hai: PUBACK aaye tabhi true —
 * "bhej diya" ka matlab asal confirm hai, andaza nahi.
 */
class MqttClient(
    val host: String,
    private val port: Int = 8883,
    private val clientId: String,
    private val onMessage: (MqttClient, String, ByteArray) -> Unit,
    private val onState: (MqttClient, Boolean) -> Unit
) {
    @Volatile var connected = false; private set
    @Volatile private var closed = false
    private var socket: SSLSocket? = null
    private val nextId = AtomicInteger(1)
    private val acks = ConcurrentHashMap<Int, CountDownLatch>()
    private val writeLock = Any()

    private fun nextPacketId(): Int {
        var id = nextId.getAndIncrement() and 0xFFFF
        if (id == 0) id = nextId.getAndIncrement() and 0xFFFF
        return id
    }

    private fun send(bytes: ByteArray): Boolean = synchronized(writeLock) {
        try {
            val out = socket?.outputStream ?: return false
            out.write(bytes); out.flush(); true
        } catch (e: Exception) { false }
    }

    /** Connect + CONNACK ka intezar. Background thread se hi bulana hai. */
    fun connect(timeoutMs: Int = 12000): Boolean {
        closeSocketOnly()
        closed = false
        return try {
            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val s = factory.createSocket() as SSLSocket
            s.connect(java.net.InetSocketAddress(host, port), timeoutMs)
            s.soTimeout = timeoutMs
            try {
                val params = s.sslParameters
                params.endpointIdentificationAlgorithm = "HTTPS"
                s.sslParameters = params
            } catch (e: Exception) { /* purane Android par default check */ }
            s.startHandshake()
            socket = s
            if (!send(MqttWire.connectPacket(clientId))) return false
            val reply = MqttWire.readPacket(s.inputStream) ?: return false
            val ok = (reply.first shr 4) == 2 && reply.second.size >= 2 && reply.second[1].toInt() == 0
            if (!ok) { closeSocketOnly(); return false }
            s.soTimeout = 0
            connected = true
            Thread({ readerLoop(s) }, "mqtt-read-$host").apply { isDaemon = true }.start()
            Thread({ pingLoop() }, "mqtt-ping-$host").apply { isDaemon = true }.start()
            onState(this, true)
            true
        } catch (e: Exception) {
            closeSocketOnly()
            false
        }
    }

    private fun readerLoop(s: SSLSocket) {
        try {
            while (!closed && socket === s) {
                val pkt = MqttWire.readPacket(s.inputStream) ?: break
                val kind = pkt.first shr 4
                when (kind) {
                    3 -> { // PUBLISH
                        val msg = MqttWire.parsePublish(pkt.first, pkt.second)
                        if (msg.qos == 1 && msg.packetId != 0) send(MqttWire.pubAckPacket(msg.packetId))
                        try { onMessage(this, msg.topic, msg.payload) } catch (e: Exception) { }
                    }
                    4, 9 -> acks.remove(MqttWire.packetIdOf(pkt.second))?.countDown() // PUBACK / SUBACK
                    13 -> { } // PINGRESP
                }
            }
        } catch (e: Exception) { }
        if (socket === s) {
            val was = connected
            connected = false
            acks.values.forEach { it.countDown() }
            acks.clear()
            if (was && !closed) onState(this, false)
        }
    }

    private fun pingLoop() {
        while (!closed && connected) {
            try { Thread.sleep(30000) } catch (e: InterruptedException) { return }
            if (!closed && connected && !send(MqttWire.pingPacket())) {
                closeSocketOnly(); return
            }
        }
    }

    fun subscribe(topics: List<String>, timeoutMs: Long = 8000): Boolean {
        if (!connected || topics.isEmpty()) return false
        val id = nextPacketId()
        val latch = CountDownLatch(1)
        acks[id] = latch
        if (!send(MqttWire.subscribePacket(id, topics))) { acks.remove(id); return false }
        val ok = latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        acks.remove(id)
        return ok && connected
    }

    /** Retained QoS 1 publish; PUBACK aaye to true. */
    fun publish(topic: String, payload: ByteArray, timeoutMs: Long = 12000, retained: Boolean = true): Boolean {
        if (!connected) return false
        val id = nextPacketId()
        val latch = CountDownLatch(1)
        acks[id] = latch
        if (!send(MqttWire.publishPacket(topic, payload, id, retained = retained))) {
            acks.remove(id); return false
        }
        val ok = latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        acks.remove(id)
        return ok && connected
    }

    private fun closeSocketOnly() {
        try { socket?.close() } catch (e: Exception) { }
        socket = null
        connected = false
    }

    fun close() {
        closed = true
        if (connected) send(MqttWire.disconnectPacket())
        closeSocketOnly()
        acks.values.forEach { it.countDown() }
        acks.clear()
    }
}
