package com.owesistudio.moosakhata

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Encrypted full backup file (.mkbackup). Auto sync AutoSync.kt mein hai
 * (MQTT, code wala tareeqa) — purana GitHub/token wala rasta 2026-12-25
 * ko khatam kar diya gaya, us ka code bhi hata diya gaya hai.
 */
object Backup {
    fun export(store: Store, workspaceKey: ByteArray, workspaceId: String): ByteArray {
        val events = store.allEvents(workspaceId)
        val manifest = JSONObject()
            .put("app", "Moosa Khata").put("schema", 1).put("workspaceId", workspaceId)
            .put("createdAt", System.currentTimeMillis()).put("eventCount", events.size)
        val zipBytes = ByteArrayOutputStream().also { bos ->
            ZipOutputStream(bos).use { zip ->
                fun add(name: String, bytes: ByteArray) {
                    zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
                }
                add("manifest.json", manifest.toString().toByteArray(Charsets.UTF_8))
                val arr = JSONArray(); events.forEach { arr.put(it.toJson()) }
                add("events.json", arr.toString().toByteArray(Charsets.UTF_8))
                val attArr = JSONArray()
                val eventIds = events.map { it.id }.toHashSet()
                val attShas = events.flatMap { e ->
                    val arr = e.payload.optJSONArray("attachments")
                    if (arr == null) emptyList()
                    else (0 until arr.length()).map { arr.getJSONObject(it).optString("sha256") }
                }.toHashSet()
                for (row in store.allAttachments().filter {
                    it.entryId in eventIds || it.ref.sha256 in attShas
                }) {
                    val bytes = store.attachmentBytes(row.ref.id) ?: continue
                    attArr.put(JSONObject().put("id", row.ref.id).put("entryId", row.entryId)
                        .put("name", row.ref.name).put("mime", row.ref.mime)
                        .put("sha256", row.ref.sha256).put("size", row.ref.size))
                    add("attachments/${row.ref.id}", bytes)
                }
                add("attachments.json", attArr.toString().toByteArray(Charsets.UTF_8))
            }
        }.toByteArray()
        return Crypto.encrypt(workspaceKey, zipBytes)
    }

    data class Preview(val eventCount: Int, val attachmentCount: Int, val createdAt: Long, val workspaceId: String = "")

    private fun unzip(plain: ByteArray): Map<String, ByteArray> {
        val map = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(plain)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                map[entry.name] = zip.readBytes()
                entry = zip.nextEntry
            }
        }
        return map
    }

    fun preview(backup: ByteArray, workspaceKey: ByteArray): Preview {
        val files = unzip(Crypto.decrypt(workspaceKey, backup)) // throws if corrupt / wrong key
        val manifest = JSONObject(String(files["manifest.json"] ?: throw IllegalStateException(Lang.t("Backup file is damaged")), Charsets.UTF_8))
        require(manifest.optString("app") == "Moosa Khata") { Lang.t("This is not a Moosa Khata backup") }
        val events = JSONArray(String(files["events.json"] ?: throw IllegalStateException(Lang.t("Backup file is damaged")), Charsets.UTF_8))
        val atts = JSONArray(files["attachments.json"]?.toString(Charsets.UTF_8) ?: "[]")
        return Preview(events.length(), atts.length(), manifest.optLong("createdAt"), manifest.optString("workspaceId"))
    }

    /** Validate fully first, then merge by IDs (never deletes local-only records). */
    fun restoreMerge(store: Store, backup: ByteArray, workspaceKey: ByteArray): String {
        val files = unzip(Crypto.decrypt(workspaceKey, backup))
        val manifest = JSONObject(String(files["manifest.json"] ?: throw IllegalStateException(Lang.t("Backup file is damaged")), Charsets.UTF_8))
        require(manifest.optString("app") == "Moosa Khata") { Lang.t("This is not a Moosa Khata backup") }
        val eventsArr = JSONArray(String(files["events.json"] ?: throw IllegalStateException(Lang.t("Backup file is damaged")), Charsets.UTF_8))
        val attsArr = JSONArray(files["attachments.json"]?.toString(Charsets.UTF_8) ?: "[]")
        // Validate everything before writing anything.
        val events = (0 until eventsArr.length()).map { Event.fromJson(eventsArr.getJSONObject(it)) }
        val atts: List<Triple<AttachmentRef, String, ByteArray>> = (0 until attsArr.length()).map { i ->
            val o = attsArr.getJSONObject(i)
            val bytes = files["attachments/${o.getString("id")}"] ?: throw IllegalStateException(Lang.t("A bill file is missing in the backup"))
            require(sha256Hex(bytes) == o.getString("sha256")) { Lang.t("A bill file in the backup is damaged") }
            Triple(AttachmentRef(o.getString("id"), o.optString("name"), o.optString("mime"), o.getString("sha256"), o.optLong("size")),
                o.optString("entryId"), bytes)
        }
        var added = 0
        events.forEach { if (store.insertEvent(it, synced = false)) added++ }
        atts.forEach { (ref, entryId, bytes) -> store.saveAttachment(ref, entryId, bytes, synced = false) }
        store.setMeta("lastBackupVerified", System.currentTimeMillis().toString())
        return Lang.tf("Restore done: %1\$s new records, %2\$s bill files.", added, atts.size)
    }
}
