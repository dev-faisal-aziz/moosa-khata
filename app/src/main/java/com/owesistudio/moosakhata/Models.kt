package com.owesistudio.moosakhata

import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.time.LocalDate
import java.util.Locale
import java.util.UUID

fun uid(): String = UUID.randomUUID().toString()
fun today(): String = LocalDate.now().toString()

/** Money is always integer paisa. Positive balance = shop owes supplier (payable). */
fun fmt(paisa: Long): String {
    val neg = paisa < 0
    val abs = kotlin.math.abs(paisa)
    val rupees = NumberFormat.getNumberInstance(Locale("en", "PK")).format(abs / 100)
    val p = (abs % 100).toString().padStart(2, '0')
    return (if (neg) "-" else "") + "Rs $rupees.$p"
}
fun fmtAbs(paisa: Long): String = fmt(kotlin.math.abs(paisa))
fun parsePaisa(s: String): Long? {
    val t = s.trim().replace(",", "").replace("Rs", "").trim()
    if (t.isEmpty()) return null
    val neg = t.startsWith("-")
    val body = t.removePrefix("-").removePrefix("+")
    val parts = body.split(".")
    if (parts.size > 2) return null
    val whole = parts[0].ifEmpty { "0" }.toLongOrNull() ?: return null
    if (whole < 0 || whole > 9_000_000_000_000L) return null
    val frac = if (parts.size == 2) {
        if (parts[1].length > 2 || parts[1].any { !it.isDigit() }) return null
        parts[1].padEnd(2, '0').toLong()
    } else 0L
    val v = whole * 100 + frac
    return if (neg) -v else v
}

enum class EntryType(val label: String, val sign: Long) {
    PURCHASE("Maal khareeda (Purchase)", 1),
    PAYMENT("Payment di", -1),
    RETURN("Maal wapas (Return)", -1),
    REFUND("Supplier se payment mili (Refund)", 1),
    DISCOUNT("Discount mila", -1),
    OPENING_PAYABLE("Opening — dene hain", 1),
    OPENING_RECEIVABLE("Opening — lene hain", -1),
    ADJUSTMENT("Adjustment", 1); // amount itself may be signed for adjustment
    companion object { fun of(n: String) = entries.firstOrNull { it.name == n } ?: PURCHASE }
}

data class AttachmentRef(val id: String, val name: String, val mime: String, val sha256: String, val size: Long) {
    fun toJson() = JSONObject().put("id", id).put("name", name).put("mime", mime).put("sha256", sha256).put("size", size)
    companion object {
        fun fromJson(o: JSONObject) = AttachmentRef(o.optString("id"), o.optString("name"), o.optString("mime", "application/octet-stream"), o.optString("sha256"), o.optLong("size"))
    }
}

data class Party(
    val id: String, var name: String = "", var phone: String = "", var address: String = "",
    var notes: String = "", var archived: Boolean = false, var deleted: Boolean = false,
    // Supplier ka aane ka din (2026-12-24 spec): WEEKLY + din 1-7 (Monday-Sunday)
    // ya MONTHLY + sirf tareekh 1-31. User month/year kabhi nahi likhta.
    var visitKind: String = "", var visitDay: Int = 0
)

data class Entry(
    val id: String, val partyId: String, val type: EntryType, val amount: Long, // paisa, positive except ADJUSTMENT
    val date: String, val ref: String = "", val method: String = "", val note: String = "",
    val author: String = "", val createdAt: Long = 0, val attachments: List<AttachmentRef> = emptyList(),
    var voided: Boolean = false, var voidReason: String = ""
) {
    val signed: Long get() = if (type == EntryType.ADJUSTMENT) amount else amount * type.sign
}

data class Schedule(
    val id: String, var partyId: String = "", var date: String = today(), var amount: Long? = null,
    var note: String = "", var recurrence: String = "NONE", // NONE WEEKLY MONTHLY
    var status: String = "PENDING" // PENDING VISITED DISMISSED
)

data class Shop(var name: String = "", var address: String = "", var phone: String = "")

data class Event(
    val id: String, val workspaceId: String, val authorId: String, val authorName: String,
    val deviceId: String, val type: String, val partyId: String, val effectiveDate: String,
    val createdAt: Long, val payload: JSONObject, var synced: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject()
        .put("schema", 1).put("id", id).put("workspaceId", workspaceId).put("authorId", authorId)
        .put("authorName", authorName).put("deviceId", deviceId).put("type", type)
        .put("partyId", partyId).put("effectiveDate", effectiveDate).put("createdAt", createdAt)
        .put("payload", payload)
    companion object {
        fun fromJson(o: JSONObject): Event = Event(
            o.getString("id"), o.optString("workspaceId"), o.optString("authorId"), o.optString("authorName"),
            o.optString("deviceId"), o.getString("type"), o.optString("partyId"), o.optString("effectiveDate"),
            o.optLong("createdAt"), o.optJSONObject("payload") ?: JSONObject(), synced = true
        )
    }
}

class LedgerState {
    val parties = linkedMapOf<String, Party>()
    val entries = linkedMapOf<String, Entry>()
    val schedules = linkedMapOf<String, Schedule>()
    var shop = Shop()
    val audit = mutableListOf<Event>()

    fun apply(e: Event) {
        audit.add(e)
        val p = e.payload
        when (e.type) {
            "party_upsert" -> {
                val party = parties.getOrPut(e.partyId) { Party(e.partyId) }
                if (p.has("name")) party.name = p.optString("name")
                if (p.has("phone")) party.phone = p.optString("phone")
                if (p.has("address")) party.address = p.optString("address")
                if (p.has("notes")) party.notes = p.optString("notes")
                if (p.has("visitKind")) party.visitKind = p.optString("visitKind")
                if (p.has("visitDay")) party.visitDay = p.optInt("visitDay")
                if (p.has("archived")) party.archived = p.optBoolean("archived")
                if (p.has("deleted")) party.deleted = p.optBoolean("deleted")
            }
            "entry" -> {
                val atts = mutableListOf<AttachmentRef>()
                val arr: JSONArray? = p.optJSONArray("attachments")
                if (arr != null) for (i in 0 until arr.length()) atts.add(AttachmentRef.fromJson(arr.getJSONObject(i)))
                entries[e.id] = Entry(
                    id = e.id, partyId = e.partyId, type = EntryType.of(p.optString("entryType")),
                    amount = p.optLong("amount"), date = e.effectiveDate, ref = p.optString("ref"),
                    method = p.optString("method"), note = p.optString("note"),
                    author = e.authorName, createdAt = e.createdAt, attachments = atts
                )
            }
            "entry_void" -> entries[p.optString("targetId")]?.let {
                it.voided = true; it.voidReason = p.optString("reason")
            }
            "attachment_remove" -> {
                val target = entries[p.optString("entryId")]
                if (target != null) {
                    val kept = target.attachments.filter { it.id != p.optString("attachmentId") }
                    entries[target.id] = target.copy(attachments = kept, voided = target.voided, voidReason = target.voidReason)
                }
            }
            "schedule_upsert" -> {
                val s = schedules.getOrPut(p.optString("scheduleId")) { Schedule(p.optString("scheduleId")) }
                s.partyId = e.partyId
                if (p.has("date")) s.date = p.optString("date")
                if (p.has("amount")) s.amount = if (p.isNull("amount")) null else p.optLong("amount")
                if (p.has("note")) s.note = p.optString("note")
                if (p.has("recurrence")) s.recurrence = p.optString("recurrence")
                if (p.has("status")) s.status = p.optString("status")
            }
            "shop_settings" -> {
                if (p.has("name")) shop.name = p.optString("name")
                if (p.has("address")) shop.address = p.optString("address")
                if (p.has("phone")) shop.phone = p.optString("phone")
            }
        }
    }

    fun sortedEntries(partyId: String): List<Entry> =
        entries.values.filter { it.partyId == partyId && !it.voided }
            .sortedWith(compareBy<Entry>({ it.date }, { it.createdAt }, { it.id }))

    /** Returns entry -> (previous, resulting) running balances, backdated-safe. */
    fun running(partyId: String): List<Triple<Entry, Long, Long>> {
        var run = 0L
        return sortedEntries(partyId).map { e -> val prev = run; run += e.signed; Triple(e, prev, run) }
    }

    fun balance(partyId: String): Long = sortedEntries(partyId).sumOf { it.signed }
    fun balanceAt(partyId: String, dateInclusive: String): Long =
        sortedEntries(partyId).filter { it.date <= dateInclusive }.sumOf { it.signed }

    fun grossPayable(): Long = parties.values.filter { !it.deleted }.sumOf { maxOf(0L, balance(it.id)) }
    fun grossReceivable(): Long = parties.values.filter { !it.deleted }.sumOf { maxOf(0L, -balance(it.id)) }
}

fun balanceLabel(balance: Long): String = when {
    balance > 0 -> "${fmtAbs(balance)} · Dene hain"
    balance < 0 -> "${fmtAbs(balance)} · Lene hain"
    else -> "Rs 0.00 · Hisab clear"
}


// ---- Supplier visit din: weekly din ya monthly sirf tareekh ----
// Din English mein (FAISAL ruling 2026-12-24): Monday..Sunday.
val WEEK_DAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
val WEEK_DAYS_SHORT = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")

/** Hafta war: wohi din aaj ho to aaj, warna aane wala wohi din. */
fun nextWeeklyDate(day: Int, from: LocalDate = LocalDate.now()): LocalDate {
    require(day in 1..7) { "Din 1 se 7 tak ho" }
    val diff = (day - from.dayOfWeek.value + 7) % 7
    return from.plusDays(diff.toLong())
}

/**
 * Mahina war: sirf tareekh. Tareekh aaj ya aage hai to isi mahine,
 * guzar gayi hai to agle mahine wohi tareekh. 31 tareekh chhote mahine
 * mein us mahine ke aakhri din par aa jati hai (masalan Feb 28).
 */
fun nextMonthlyDate(dateNum: Int, from: LocalDate = LocalDate.now()): LocalDate {
    require(dateNum in 1..31) { "Tareekh 1 se 31 tak ho" }
    val thisMonth = from.withDayOfMonth(minOf(dateNum, from.lengthOfMonth()))
    if (!thisMonth.isBefore(from)) return thisMonth
    val next = from.plusMonths(1)
    return next.withDayOfMonth(minOf(dateNum, next.lengthOfMonth()))
}

fun nextVisitDate(party: Party, from: LocalDate = LocalDate.now()): LocalDate? = when {
    party.visitKind == "WEEKLY" && party.visitDay in 1..7 -> nextWeeklyDate(party.visitDay, from)
    party.visitKind == "MONTHLY" && party.visitDay in 1..31 -> nextMonthlyDate(party.visitDay, from)
    else -> null
}

fun ordinal(day: Int): String = when {
    day in 11..13 -> "${day}th"
    day % 10 == 1 -> "${day}st"
    day % 10 == 2 -> "${day}nd"
    day % 10 == 3 -> "${day}rd"
    else -> "${day}th"
}

fun visitLabel(party: Party): String = when {
    party.visitKind == "WEEKLY" && party.visitDay in 1..7 -> "Every ${WEEK_DAYS[party.visitDay - 1]}"
    party.visitKind == "MONTHLY" && party.visitDay in 1..31 -> "Monthly · ${ordinal(party.visitDay)}"
    else -> ""
}

private val MONTH_SHORT = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun",
    "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

fun prettyDate(date: LocalDate): String =
    "${date.dayOfMonth} ${MONTH_SHORT[date.monthValue - 1]} ${date.year}"

fun prettyDate(iso: String): String =
    try { prettyDate(LocalDate.parse(iso)) } catch (e: Exception) { iso }

/** Aaj / Kal / 28 Dec — home par nazdeeq din ek nazar mein. */
fun relativeDateLabel(date: LocalDate, from: LocalDate = LocalDate.now()): String = when {
    date == from -> "Aaj"
    date == from.plusDays(1) -> "Kal"
    date.isBefore(from) -> "Guzar gaya · ${date.dayOfMonth} ${MONTH_SHORT[date.monthValue - 1]}"
    else -> "${date.dayOfMonth} ${MONTH_SHORT[date.monthValue - 1]}"
}
