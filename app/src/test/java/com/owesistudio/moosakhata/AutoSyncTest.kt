package com.owesistudio.moosakhata

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class AutoSyncTest {
    private val ws = Crypto.workspaceIdForCode("moosa-store")
    private val key = Crypto.keyForCode("moosa-store")

    private fun event(id: String, type: String, party: String, at: Long, payload: JSONObject) =
        Event(id, ws, "author-$id", "Tester", "device", type, party, "2026-12-25", at, payload)

    private fun entry(id: String, party: String, type: String, amount: Long, at: Long) =
        event(id, "entry", party, at,
            JSONObject().put("entryType", type).put("amount", amount))

    @Test fun topicMeinCodeNahiSirfHash() {
        val topics = listOf(
            SyncTopics.registry(ws), SyncTopics.event(ws, "e1"),
            SyncTopics.attMeta(ws, "abc"), SyncTopics.attChunk(ws, "abc", 0))
        for (t in topics) {
            assertFalse(t.contains("moosa-store"))
            assertTrue(t.contains(ws))
        }
    }

    @Test fun payloadBandHaiPlainHisaabNahi() {
        val e = entry("e1", "p1", "PURCHASE", 1234500, 1000)
        val payload = SyncPayload.encodeEvent(key, e)
        val text = String(payload, Charsets.UTF_8)
        assertFalse(text.contains("PURCHASE"))
        assertFalse(text.contains("1234500"))
        val back = SyncPayload.decodeEvent(key, payload)
        assertEquals("e1", back.id)
        assertEquals(1234500L, back.payload.optLong("amount"))
    }

    @Test fun galatCodeDecryptNahiKarSakta() {
        val payload = SyncPayload.encodeEvent(key, entry("e1", "p1", "PAYMENT", 50000, 1000))
        val wrongKey = Crypto.keyForCode("doosri-dukaan")
        assertThrows(Exception::class.java) { SyncPayload.decodeEvent(wrongKey, payload) }
    }

    @Test fun donoPhoneEkSathEntryDonoRehteHain() {
        val supplier = event("s1", "party_upsert", "p1", 100,
            JSONObject().put("name", "Islam Khan"))
        val phoneA = listOf(supplier, entry("a1", "p1", "PURCHASE", 100000, 200))
        val phoneB = listOf(supplier, entry("b1", "p1", "PAYMENT", 40000, 200))
        val merged = SyncMerge.merge(phoneA, phoneB)
        assertEquals(3, merged.size) // supplier dedupe, dono entries maujood
        assertEquals(60000L, SyncMerge.stateOf(merged).balance("p1"))
        // Ulta merge bhi wohi jawab — tarteeb se farq nahi padta.
        assertEquals(60000L, SyncMerge.stateOf(SyncMerge.merge(phoneB, phoneA)).balance("p1"))
    }

    @Test fun dobaraWohiEventAayeToDuplicateNahi() {
        val e = entry("e1", "p1", "PURCHASE", 100000, 200)
        val merged = SyncMerge.merge(listOf(e), listOf(e, e))
        assertEquals(1, merged.size)
    }

    @Test fun voidAurDeleteSyncHoteHain() {
        val supplier = event("s1", "party_upsert", "p1", 100,
            JSONObject().put("name", "Azam"))
        val goods = entry("e1", "p1", "PURCHASE", 80000, 200)
        val correction = event("v1", "entry_void", "p1", 300,
            JSONObject().put("targetId", "e1").put("reason", "galat rakam"))
        val state = SyncMerge.stateOf(SyncMerge.merge(listOf(supplier, goods), listOf(correction)))
        assertEquals(0L, state.balance("p1"))
        val deleted = event("d1", "party_upsert", "p1", 400,
            JSONObject().put("deleted", true))
        val after = SyncMerge.stateOf(SyncMerge.merge(listOf(supplier, goods), listOf(deleted)))
        assertTrue(after.parties["p1"]!!.deleted)
    }

    @Test fun supplierEditParAakhriTabdeeliJeetTiHai() {
        val first = event("s1", "party_upsert", "p1", 100,
            JSONObject().put("name", "Islam").put("visitKind", "WEEKLY").put("visitDay", 6))
        val editA = event("s2", "party_upsert", "p1", 500,
            JSONObject().put("name", "Islam Khan"))
        val editB = event("s3", "party_upsert", "p1", 400,
            JSONObject().put("name", "Islam Bhai"))
        val state = SyncMerge.stateOf(SyncMerge.merge(listOf(first, editA), listOf(editB)))
        assertEquals("Islam Khan", state.parties["p1"]!!.name)
        assertEquals(6, state.parties["p1"]!!.visitDay) // purana field bacha raha
    }

    @Test fun offlineQueueMergeBaadMeinPoora() {
        // Phone A offline 3 entries, phone B online 1 — internet aane par
        // sab mil jate hain, koi nahi ghumta.
        val supplier = event("s1", "party_upsert", "p1", 100, JSONObject().put("name", "Shahid"))
        val offline = listOf(supplier,
            entry("a1", "p1", "PURCHASE", 10000, 200),
            entry("a2", "p1", "PURCHASE", 20000, 300),
            entry("a3", "p1", "PAYMENT", 5000, 400))
        val online = listOf(supplier, entry("b1", "p1", "PAYMENT", 3000, 350))
        val state = SyncMerge.stateOf(SyncMerge.merge(offline, online))
        assertEquals(22000L, state.balance("p1"))
        assertEquals(4, state.entries.size)
    }

    @Test fun pictureChunksPooreWapis() {
        val bytes = ByteArray(250_001) { (it % 251).toByte() }
        val chunks = SyncPayload.splitChunks(bytes)
        assertEquals(3, chunks.size)
        assertEquals(3, SyncPayload.chunkCount(bytes.size.toLong()))
        assertArrayEquals(bytes, SyncPayload.joinChunks(chunks))
        assertEquals(1, SyncPayload.chunkCount(0))
        assertEquals(1, SyncPayload.splitChunks(ByteArray(0)).size)
    }

    @Test fun codeCheckFaisla() {
        assertEquals(CodeCheck.IN_USE, codeCheckDecision(found = true, online = true))
        assertEquals(CodeCheck.IN_USE, codeCheckDecision(found = true, online = false))
        assertEquals(CodeCheck.FREE, codeCheckDecision(found = false, online = true))
        assertEquals(CodeCheck.OFFLINE, codeCheckDecision(found = false, online = false))
    }

    @Test fun mqttPacketBannaAurParhna() {
        // CONNECT
        val connect = MqttWire.connectPacket("mk-test")
        assertEquals(0x10, connect[0].toInt() and 0xFF)
        // PUBLISH QoS1 retained -> parse wapis wohi
        val payload = "band-data".toByteArray(Charsets.UTF_8)
        val packet = MqttWire.publishPacket("moosa-khata/v1/$ws/e/e1", payload, 42)
        val (header, body) = MqttWire.readPacket(ByteArrayInputStream(packet))!!
        val msg = MqttWire.parsePublish(header, body)
        assertEquals("moosa-khata/v1/$ws/e/e1", msg.topic)
        assertArrayEquals(payload, msg.payload)
        assertEquals(42, msg.packetId)
        assertEquals(1, msg.qos)
        assertEquals(1, header and 1) // retained bit
        // Bari payload: remaining length varint 2+ bytes
        val big = ByteArray(50_000) { 7 }
        val bigPacket = MqttWire.publishPacket("t", big, 7)
        val (h2, b2) = MqttWire.readPacket(ByteArrayInputStream(bigPacket))!!
        assertArrayEquals(big, MqttWire.parsePublish(h2, b2).payload)
        // SUBSCRIBE + PUBACK packet id
        val sub = MqttWire.subscribePacket(9, listOf("a/b/+", "c/d"))
        val (_, subBody) = MqttWire.readPacket(ByteArrayInputStream(sub))!!
        assertEquals(9, MqttWire.packetIdOf(subBody))
        val ack = MqttWire.pubAckPacket(42)
        val (_, ackBody) = MqttWire.readPacket(ByteArrayInputStream(ack))!!
        assertEquals(42, MqttWire.packetIdOf(ackBody))
    }
}
