package com.owesistudio.moosakhata

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

class Store(context: Context) : SQLiteOpenHelper(context, "moosa_khata.db", null, 1) {
    val appContext: Context = context.applicationContext
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE events(id TEXT PRIMARY KEY, workspace TEXT, author TEXT, device TEXT, type TEXT, party TEXT, eff_date TEXT, created INTEGER, payload TEXT, synced INTEGER DEFAULT 0)")
        db.execSQL("CREATE TABLE attachments(id TEXT PRIMARY KEY, entry_id TEXT, name TEXT, mime TEXT, sha TEXT, size INTEGER, path TEXT, synced INTEGER DEFAULT 0)")
        db.execSQL("CREATE TABLE meta(k TEXT PRIMARY KEY, v TEXT)")
        db.execSQL("CREATE INDEX idx_events_created ON events(created)")
    }
    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        // Schema v1. Future migrations must be additive; never drop events.
    }

    fun meta(key: String): String? {
        readableDatabase.rawQuery("SELECT v FROM meta WHERE k=?", arrayOf(key)).use {
            return if (it.moveToFirst()) it.getString(0) else null
        }
    }
    fun setMeta(key: String, value: String) {
        writableDatabase.insertWithOnConflict("meta", null,
            ContentValues().apply { put("k", key); put("v", value) }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Insert immutable event; returns true if newly inserted (idempotent). */
    fun insertEvent(e: Event, synced: Boolean): Boolean {
        val cv = ContentValues().apply {
            put("id", e.id); put("workspace", e.workspaceId); put("author", e.authorName)
            put("device", e.deviceId); put("type", e.type); put("party", e.partyId)
            put("eff_date", e.effectiveDate); put("created", e.createdAt)
            put("payload", e.toJson().toString()); put("synced", if (synced) 1 else 0)
        }
        return writableDatabase.insertWithOnConflict("events", null, cv, SQLiteDatabase.CONFLICT_IGNORE) != -1L
    }

    /** Sirf is khate ke events — code badlo to doosre khate ka data nahi ghusta. */
    fun allEvents(workspaceId: String = ""): List<Event> {
        val out = mutableListOf<Event>()
        readableDatabase.rawQuery("SELECT payload, synced FROM events ORDER BY created ASC, id ASC", null).use { c ->
            while (c.moveToNext()) {
                val e = Event.fromJson(JSONObject(c.getString(0)))
                e.synced = c.getInt(1) == 1
                out.add(e)
            }
        }
        return if (workspaceId.isBlank()) out else out.filter { it.workspaceId == workspaceId }
    }
    fun pendingEvents(workspaceId: String = ""): List<Event> =
        allEvents(workspaceId).filter { !it.synced }
    fun markEventSynced(id: String) {
        writableDatabase.update("events", ContentValues().apply { put("synced", 1) }, "id=?", arrayOf(id))
    }

    fun attachmentFile(id: String): File {
        val dir = File(appContext.filesDir, "attachments").apply { mkdirs() }
        return File(dir, id)
    }
    fun saveAttachment(ref: AttachmentRef, entryId: String, bytes: ByteArray, synced: Boolean = false) {
        attachmentFile(ref.id).writeBytes(bytes)
        writableDatabase.insertWithOnConflict("attachments", null, ContentValues().apply {
            put("id", ref.id); put("entry_id", entryId); put("name", ref.name); put("mime", ref.mime)
            put("sha", ref.sha256); put("size", ref.size); put("path", attachmentFile(ref.id).absolutePath)
            put("synced", if (synced) 1 else 0)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }
    fun attachmentBytes(id: String): ByteArray? {
        val f = attachmentFile(id)
        return if (f.exists()) f.readBytes() else null
    }
    data class AttRow(val ref: AttachmentRef, val entryId: String, val synced: Boolean)
    fun allAttachments(): List<AttRow> {
        val out = mutableListOf<AttRow>()
        readableDatabase.rawQuery("SELECT id,entry_id,name,mime,sha,size,synced FROM attachments", null).use { c ->
            while (c.moveToNext()) out.add(AttRow(
                AttachmentRef(c.getString(0), c.getString(2), c.getString(3), c.getString(4), c.getLong(5)),
                c.getString(1), c.getInt(6) == 1))
        }
        return out
    }
    fun markAttachmentSynced(id: String) {
        writableDatabase.update("attachments", ContentValues().apply { put("synced", 1) }, "id=?", arrayOf(id))
    }

    fun state(workspaceId: String = ""): LedgerState {
        val s = LedgerState()
        allEvents(workspaceId).forEach { s.apply(it) }
        return s
    }
}
