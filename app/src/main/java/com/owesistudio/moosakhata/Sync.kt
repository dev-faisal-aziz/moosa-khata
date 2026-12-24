package com.owesistudio.moosakhata

import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class SyncConfig(val owner: String, val repo: String, val branch: String, val token: String) {
    val configured get() = owner.isNotBlank() && repo.isNotBlank() && token.isNotBlank()
}

/**
 * GitHub-first encrypted sync. Each user supplies their OWN fine-grained token
 * (Contents read/write on the private data repo only). No credential is embedded.
 * Events: events/<workspace>/<eventId>.enc  Attachments: attachments/<sha256>.enc
 * Every object is AES-256-GCM encrypted with the workspace key before upload.
 */
class GitHubSync(private val store: Store, private val workspaceKey: ByteArray, private val cfg: SyncConfig) {

    private fun request(method: String, path: String, body: JSONObject? = null, raw: Boolean = false): Pair<Int, String> {
        var attempt = 0
        while (true) {
            attempt++
            val conn = URL("https://api.github.com$path").openConnection() as HttpURLConnection
            conn.requestMethod = method
            conn.connectTimeout = 20000; conn.readTimeout = 30000
            conn.setRequestProperty("Authorization", "Bearer ${cfg.token}")
            conn.setRequestProperty("Accept", if (raw) "application/vnd.github.raw+json" else "application/vnd.github+json")
            conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val text = try {
                (if (code in 200..299) conn.inputStream else conn.errorStream)?.readBytes()?.toString(Charsets.UTF_8) ?: ""
            } catch (e: Exception) { "" }
            conn.disconnect()
            // Rate limit / transient: backoff and retry (max 3).
            if ((code == 429 || code == 403 && text.contains("rate limit", true) || code >= 500) && attempt < 3) {
                Thread.sleep(1500L * attempt); continue
            }
            return code to text
        }
    }

    private fun putFile(path: String, content: ByteArray, message: String): Boolean {
        // Already there? Idempotent.
        val (getCode, _) = request("GET", "/repos/${cfg.owner}/${cfg.repo}/contents/$path?ref=${cfg.branch}")
        if (getCode == 200) return true
        var tries = 0
        while (tries < 4) {
            tries++
            val body = JSONObject()
                .put("message", message)
                .put("content", Base64.getEncoder().encodeToString(content))
                .put("branch", cfg.branch)
            val (code, text) = request("PUT", "/repos/${cfg.owner}/${cfg.repo}/contents/$path", body)
            when {
                code in 200..299 -> return true
                code == 422 && text.contains("already exists", true) -> return true
                code == 409 || code == 422 -> Thread.sleep(800L * tries) // branch conflict: refetch & retry, never force
                else -> throw IllegalStateException("GitHub upload failed ($code): ${text.take(200)}")
            }
        }
        throw IllegalStateException("GitHub upload conflict, dobara try karen")
    }

    /** Push pending, then pull remote. Returns human summary. Throws with clear message on failure. */
    fun syncNow(workspaceId: String): String {
        require(cfg.configured) { "GitHub sync setup nahi hai (Settings mein owner/repo/token likhen)" }
        var pushed = 0; var pulled = 0; var atts = 0
        // Push attachments first so events never reference missing blobs.
        // Sirf is khate ki bill files — doosre khate ki file is key se nahi jayegi.
        val wsEvents = store.allEvents(workspaceId)
        val wsEventIds = wsEvents.map { it.id }.toHashSet()
        val wsAttSha = wsEvents.flatMap { e ->
            val arr = e.payload.optJSONArray("attachments")
            if (arr == null) emptyList() else (0 until arr.length()).map { arr.getJSONObject(it).optString("sha256") }
        }.toHashSet()
        for (row in store.allAttachments().filter {
            !it.synced && (it.entryId in wsEventIds || it.ref.sha256 in wsAttSha)
        }) {
            val bytes = store.attachmentBytes(row.ref.id) ?: continue
            require(sha256Hex(bytes) == row.ref.sha256) { "Attachment corrupt: ${row.ref.name}" }
            val enc = Crypto.encrypt(workspaceKey, bytes)
            if (putFile("attachments/${row.ref.sha256}.enc", enc, "attachment ${row.ref.sha256.take(12)}")) {
                store.markAttachmentSynced(row.ref.id); atts++
            }
        }
        for (e in store.pendingEvents(workspaceId)) {
            val enc = Crypto.encrypt(workspaceKey, e.toJson().toString().toByteArray(Charsets.UTF_8))
            if (putFile("events/$workspaceId/${e.id}.enc", enc, "event ${e.id.take(8)}")) {
                store.markEventSynced(e.id); pushed++
            }
        }
        // Pull: list tree, download unknown encrypted objects.
        val (treeCode, treeText) = request("GET",
            "/repos/${cfg.owner}/${cfg.repo}/git/trees/${cfg.branch}?recursive=1")
        if (treeCode == 404) return "Upload ho gaya ($pushed events). Remote abhi khali hai."
        if (treeCode !in 200..299) throw IllegalStateException("GitHub pull failed ($treeCode): ${treeText.take(200)}")
        val tree = JSONObject(treeText).optJSONArray("tree") ?: JSONArray()
        val known = store.allEvents().map { it.id }.toHashSet()
        val knownAttSha = store.allAttachments().map { it.ref.sha256 }.toHashSet()
        // First pass: attachments (so entries can show bills immediately)
        for (i in 0 until tree.length()) {
            val item = tree.getJSONObject(i); val path = item.optString("path")
            if (item.optString("type") != "blob") continue
            if (path.startsWith("attachments/") && path.endsWith(".enc")) {
                val sha = path.removePrefix("attachments/").removeSuffix(".enc")
                if (sha in knownAttSha) continue
                val (c, rawText) = request("GET", "/repos/${cfg.owner}/${cfg.repo}/contents/$path?ref=${cfg.branch}", raw = true)
                if (c !in 200..299) continue
                val plain = Crypto.decrypt(workspaceKey, rawText.toByteArray(Charsets.UTF_8))
                require(sha256Hex(plain) == sha) { "Attachment hash mismatch" }
                // Stored under sha id; entry refs keep their own ids, resolved by sha in UI fallback.
                store.saveAttachment(AttachmentRef(sha, sha, "application/octet-stream", sha, plain.size.toLong()), "", plain, synced = true)
                atts++
            }
        }
        for (i in 0 until tree.length()) {
            val item = tree.getJSONObject(i); val path = item.optString("path")
            if (item.optString("type") != "blob") continue
            if (!path.startsWith("events/$workspaceId/") || !path.endsWith(".enc")) continue
            val id = path.substringAfterLast("/").removeSuffix(".enc")
            if (id in known) continue
            val (c, rawText) = request("GET", "/repos/${cfg.owner}/${cfg.repo}/contents/$path?ref=${cfg.branch}", raw = true)
            if (c !in 200..299) continue
            val plain = Crypto.decrypt(workspaceKey, rawText.toByteArray(Charsets.UTF_8))
            val event = Event.fromJson(JSONObject(String(plain, Charsets.UTF_8)))
            if (store.insertEvent(event, synced = true)) pulled++
        }
        store.setMeta("lastSync", System.currentTimeMillis().toString())
        store.setMeta("lastSyncError", "")
        return "Sync ho gaya: $pushed bheje, $pulled naye aaye, $atts bill files."
    }
}

/** Independent encrypted full backup (.mkbackup) — not dependent on GitHub. */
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
        val manifest = JSONObject(String(files["manifest.json"] ?: throw IllegalStateException("Backup corrupt hai"), Charsets.UTF_8))
        require(manifest.optString("app") == "Moosa Khata") { "Ye Moosa Khata backup nahi hai" }
        val events = JSONArray(String(files["events.json"] ?: throw IllegalStateException("Backup corrupt hai"), Charsets.UTF_8))
        val atts = JSONArray(files["attachments.json"]?.toString(Charsets.UTF_8) ?: "[]")
        return Preview(events.length(), atts.length(), manifest.optLong("createdAt"), manifest.optString("workspaceId"))
    }

    /** Validate fully first, then merge by IDs (never deletes local-only records). */
    fun restoreMerge(store: Store, backup: ByteArray, workspaceKey: ByteArray): String {
        val files = unzip(Crypto.decrypt(workspaceKey, backup))
        val manifest = JSONObject(String(files["manifest.json"] ?: throw IllegalStateException("Backup corrupt hai"), Charsets.UTF_8))
        require(manifest.optString("app") == "Moosa Khata") { "Ye Moosa Khata backup nahi hai" }
        val eventsArr = JSONArray(String(files["events.json"] ?: throw IllegalStateException("Backup corrupt hai"), Charsets.UTF_8))
        val attsArr = JSONArray(files["attachments.json"]?.toString(Charsets.UTF_8) ?: "[]")
        // Validate everything before writing anything.
        val events = (0 until eventsArr.length()).map { Event.fromJson(eventsArr.getJSONObject(it)) }
        val atts: List<Triple<AttachmentRef, String, ByteArray>> = (0 until attsArr.length()).map { i ->
            val o = attsArr.getJSONObject(i)
            val bytes = files["attachments/${o.getString("id")}"] ?: throw IllegalStateException("Backup mein bill file missing hai")
            require(sha256Hex(bytes) == o.getString("sha256")) { "Backup bill corrupt hai" }
            Triple(AttachmentRef(o.getString("id"), o.optString("name"), o.optString("mime"), o.getString("sha256"), o.optLong("size")),
                o.optString("entryId"), bytes)
        }
        var added = 0
        events.forEach { if (store.insertEvent(it, synced = false)) added++ }
        atts.forEach { (ref, entryId, bytes) -> store.saveAttachment(ref, entryId, bytes, synced = false) }
        store.setMeta("lastBackupVerified", System.currentTimeMillis().toString())
        return "Restore ho gaya: $added naye records, ${atts.size} bill files."
    }
}
