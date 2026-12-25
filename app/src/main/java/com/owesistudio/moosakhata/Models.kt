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
    val p = abs % 100
    // Poori rakam par .00 nahi (2026-12-25): Rs 1,000,000 saaf ek line mein
    // rehta hai, bari rakam par "Dene hain" nahi tootta. Asal paisa ho to
    // woh dikhta hai. Hisaab ki value waisi hi hai, sirf likhai badli hai.
    return (if (neg) "-" else "") + "Rs $rupees" +
        if (p == 0L) "" else "." + p.toString().padStart(2, '0')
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

enum class EntryType(private val rawLabel: String, val sign: Long) {
    PURCHASE("Goods received", 1),
    PAYMENT("Payment paid", -1),
    RETURN("Goods returned", -1),
    REFUND("Refund received", 1),
    DISCOUNT("Discount", -1),
    OPENING_PAYABLE("Opening — to pay", 1),
    OPENING_RECEIVABLE("Opening — to receive", -1),
    ADJUSTMENT("Adjustment", 1); // amount itself may be signed for adjustment
    val label: String get() = Lang.t(rawLabel)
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
    balance > 0 -> Lang.tf("%1\$s · To pay", fmtAbs(balance))
    balance < 0 -> Lang.tf("%1\$s · To receive", fmtAbs(balance))
    else -> Lang.t("Rs 0 · Clear")
}

// ---- Supplier hisaab period filter (2026-12-25) ----
// Detail par Sab / Is mahina / Pichla mahina / Range. Filter sirf dikhai
// badalta hai, hisaab ki value nahi: period se pehle ka baqi + period ki
// harkat = aakhir baqi, aur har entry ka running balance asal hi rehta hai.
data class PeriodSummary(
    val opening: Long,          // period se pehle baqi (signed paisa)
    val closing: Long,          // period ke aakhir baqi
    val movements: List<Pair<String, Long>> // label -> signed kul, zero wale nahi
)

fun periodSummary(entries: List<Entry>, from: String, to: String): PeriodSummary {
    val opening = entries.filter { !it.voided && it.date < from }.sumOf { it.signed }
    val inPeriod = entries.filter { !it.voided && it.date in from..to }
    val order = listOf("Goods received", "Payment paid", "Goods returned", "Refund received",
        Lang.t("Discount"), Lang.t("Opening balance"), Lang.t("Adjustment"))
    val movements = order.mapNotNull { label ->
        val sum = inPeriod.filter { entryListTitle(it.type) == label }.sumOf { it.signed }
        if (sum != 0L) label to sum else null
    }
    return PeriodSummary(opening, opening + inPeriod.sumOf { it.signed }, movements)
}

/** Mahine ki poori range: offset 0 = is mahina, -1 = pichla mahina. */
fun monthRange(offsetMonths: Long, today: LocalDate = LocalDate.now()): Pair<String, String> {
    val month = today.plusMonths(offsetMonths)
    return month.withDayOfMonth(1).toString() to
        month.withDayOfMonth(month.lengthOfMonth()).toString()
}

val MONTH_FULL = listOf("January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December")

/** Navigator card ka bara naam: "December 2026". */
fun monthTitle(offsetMonths: Long, today: LocalDate = LocalDate.now()): String {
    val month = today.plusMonths(offsetMonths)
    return "${Lang.t(MONTH_FULL[month.monthValue - 1])} ${month.year}"
}

/** Picker mein chuna mahina/saal -> offset (0 = is mahina, -1 = pichla). */
fun monthOffsetFor(year: Int, month: Int, today: LocalDate = LocalDate.now()): Long =
    (year - today.year) * 12L + (month - today.monthValue)

/** Range card ka saaf naam: "1 Nov – 25 Dec 2026", ek hi mahina ho to "1 – 25 Dec 2026". */
fun rangeTitle(from: String, to: String): String = try {
    val f = LocalDate.parse(from); val t = LocalDate.parse(to)
    when {
        f.year == t.year && f.month == t.month ->
            "${f.dayOfMonth} – ${prettyDate(t)}"
        f.year == t.year ->
            "${f.dayOfMonth} ${Lang.t(MONTH_SHORT[f.monthValue - 1])} – ${prettyDate(t)}"
        else -> "${prettyDate(f)} – ${prettyDate(t)}"
    }
} catch (e: Exception) { "$from – $to" }


// ---- Supplier visit din: weekly din ya monthly sirf tareekh ----
// Din English mein (FAISAL ruling 2026-12-24): Monday..Sunday.
val WEEK_DAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
val WEEK_DAYS_SHORT = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")

/** Hafta war: wohi din aaj ho to aaj, warna aane wala wohi din. */
fun nextWeeklyDate(day: Int, from: LocalDate = LocalDate.now()): LocalDate {
    require(day in 1..7) { "Day must be 1 to 7" }
    val diff = (day - from.dayOfWeek.value + 7) % 7
    return from.plusDays(diff.toLong())
}

/**
 * Mahina war: sirf tareekh. Tareekh aaj ya aage hai to isi mahine,
 * guzar gayi hai to agle mahine wohi tareekh. 31 tareekh chhote mahine
 * mein us mahine ke aakhri din par aa jati hai (masalan Feb 28).
 */
fun nextMonthlyDate(dateNum: Int, from: LocalDate = LocalDate.now()): LocalDate {
    require(dateNum in 1..31) { "Date must be 1 to 31" }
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
    party.visitKind == "WEEKLY" && party.visitDay in 1..7 -> Lang.tf("Every %1\$s", Lang.t(WEEK_DAYS[party.visitDay - 1]))
    party.visitKind == "MONTHLY" && party.visitDay in 1..31 -> Lang.tf("Monthly · %1\$s", if (Lang.urdu) party.visitDay.toString() else ordinal(party.visitDay))
    else -> ""
}

private val MONTH_SHORT = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun",
    "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

fun prettyDate(date: LocalDate): String =
    "${date.dayOfMonth} ${Lang.t(MONTH_SHORT[date.monthValue - 1])} ${date.year}"

fun prettyDate(iso: String): String =
    try { prettyDate(LocalDate.parse(iso)) } catch (e: Exception) { iso }

/** Aaj / Kal / 28 Dec — home par nazdeeq din ek nazar mein. */
fun relativeDateLabel(date: LocalDate, from: LocalDate = LocalDate.now()): String = when {
    date == from -> Lang.t("Today")
    date == from.plusDays(1) -> Lang.t("Tomorrow")
    date.isBefore(from) -> "${date.dayOfMonth} ${Lang.t(MONTH_SHORT[date.monthValue - 1])}"
    else -> "${date.dayOfMonth} ${Lang.t(MONTH_SHORT[date.monthValue - 1])}"
}

// ---- Tabdeeli ki history (2026-12-25 redesign) ----
// Title user ki zaban mein, supplier naam + amount asal event data se:
// entry payload mein entryType + amount hai, supplier naam partyId se
// state mein milta hai. Purani entries mein bhi yehi data hai, is liye
// naam/amount purani history mein bhi dikhega — kuch invent nahi hota.

fun fmtShort(paisa: Long): String = fmt(paisa)

fun entryShortLabel(type: EntryType): String = when (type) {
    EntryType.PURCHASE -> Lang.t("Goods received")
    EntryType.PAYMENT -> Lang.t("Payment paid")
    EntryType.RETURN -> Lang.t("Goods returned")
    EntryType.REFUND -> Lang.t("Refund received")
    EntryType.DISCOUNT -> Lang.t("Discount")
    EntryType.OPENING_PAYABLE -> Lang.t("Opening balance")
    EntryType.OPENING_RECEIVABLE -> Lang.t("Opening balance")
    EntryType.ADJUSTMENT -> Lang.t("Adjustment")
}

/** Icon chunne ke liye qisam — UI isay Material icon se jodti hai. */
fun auditKind(e: Event): String = when (e.type) {
    "entry" -> when (EntryType.of(e.payload.optString("entryType"))) {
        EntryType.PAYMENT -> "payment"
        EntryType.PURCHASE -> "purchase"
        EntryType.RETURN -> "return"
        else -> "entry"
    }
    "party_upsert" -> when {
        e.payload.optBoolean("deleted") -> "delete"
        e.payload.has("archived") -> "archive"
        else -> "supplier"
    }
    "schedule_upsert" -> "calendar"
    "entry_void" -> "void"
    "attachment_remove" -> "attachment"
    "shop_settings" -> "shop"
    else -> "other"
}

fun auditTitle(e: Event, state: LedgerState, isFirstPartyEvent: Boolean = false): String {
    val p = e.payload
    val name = state.parties[e.partyId]?.name?.takeIf { it.isNotBlank() }
        ?: p.optString("name").takeIf { it.isNotBlank() }
    fun withName(text: String) = if (name != null) "$name — $text" else text
    return when (e.type) {
        "entry" -> {
            val type = EntryType.of(p.optString("entryType"))
            val amount = p.optLong("amount")
            val base = entryShortLabel(type) +
                if (amount != 0L) " ${fmtShort(kotlin.math.abs(amount))}" else ""
            withName(base)
        }
        "party_upsert" -> when {
            p.optBoolean("deleted") -> withName(Lang.t("supplier deleted"))
            p.has("archived") && p.optBoolean("archived") -> withName(Lang.t("archived"))
            p.has("archived") -> withName(Lang.t("removed from archive"))
            isFirstPartyEvent -> if (name != null) Lang.tf("New supplier — %1\$s", name) else Lang.t("New supplier")
            else -> if (name != null) Lang.tf("%1\$s details changed", name) else Lang.t("Supplier details changed")
        }
        "schedule_upsert" ->
            if (p.optString("status") == "DISMISSED") withName(Lang.t("visit day removed"))
            else withName(Lang.t("visit day set"))
        "entry_void" -> {
            val target = state.entries[p.optString("targetId")]
            if (target != null) withName(
                Lang.tf("entry corrected — %1\$s %2\$s", entryShortLabel(target.type), fmtShort(kotlin.math.abs(target.amount))))
            else withName(Lang.t("entry corrected"))
        }
        "attachment_remove" -> withName(Lang.t("bill file removed"))
        "shop_settings" -> Lang.t("Shop details changed")
        else -> Lang.t("Change")
    }
}

data class AuditRow(val event: Event, val title: String, val kind: String)

/** Nayi tabdeeli sab se ooper. Pehla party event = naya supplier. */
fun auditRows(events: List<Event>, state: LedgerState): List<AuditRow> {
    val firstPartyEventIds = events.sortedBy { it.createdAt }
        .filter { it.type == "party_upsert" && it.partyId.isNotBlank() }
        .groupBy { it.partyId }
        .mapNotNull { (_, list) -> list.firstOrNull()?.id }
        .toSet()
    return events.sortedByDescending { it.createdAt }.map { e ->
        AuditRow(e, auditTitle(e, state, e.id in firstPartyEventIds), auditKind(e))
    }
}

fun auditDayLabel(
    createdAt: Long,
    today: LocalDate = LocalDate.now(),
    zone: java.time.ZoneId = java.time.ZoneId.systemDefault()
): String {
    val date = java.time.Instant.ofEpochMilli(createdAt).atZone(zone).toLocalDate()
    return when {
        date == today -> Lang.t("Today")
        date == today.minusDays(1) -> Lang.t("Yesterday")
        date.year == today.year -> "${date.dayOfMonth} ${Lang.t(MONTH_SHORT[date.monthValue - 1])}"
        else -> "${date.dayOfMonth} ${Lang.t(MONTH_SHORT[date.monthValue - 1])} ${date.year}"
    }
}

fun auditClock(
    createdAt: Long,
    zone: java.time.ZoneId = java.time.ZoneId.systemDefault()
): String {
    val t = java.time.Instant.ofEpochMilli(createdAt).atZone(zone).toLocalTime()
    val hour12 = when { t.hour == 0 -> 12; t.hour > 12 -> t.hour - 12; else -> t.hour }
    val ampm = Lang.t(if (t.hour < 12) "AM" else "PM")
    return "$hour12:${t.minute.toString().padStart(2, '0')} $ampm"
}

/** Din ke hisab se groups, nayi tabdeeli pehle. */
fun auditGroups(
    rows: List<AuditRow>,
    today: LocalDate = LocalDate.now(),
    zone: java.time.ZoneId = java.time.ZoneId.systemDefault()
): List<Pair<String, List<AuditRow>>> =
    rows.groupBy { auditDayLabel(it.event.createdAt, today, zone) }
        .entries.map { it.key to it.value }

/** Hisaab list ka title — ek line, saaf naam. Receipt par English
 *  "Opening balance" hi rehta hai, ye sirf detail list ki wording hai. */
fun entryListTitle(type: EntryType): String = when (type) {
    EntryType.PURCHASE -> Lang.t("Goods received")
    EntryType.PAYMENT -> Lang.t("Payment paid")
    EntryType.RETURN -> Lang.t("Goods returned")
    EntryType.REFUND -> Lang.t("Refund received")
    EntryType.DISCOUNT -> Lang.t("Discount")
    EntryType.OPENING_PAYABLE, EntryType.OPENING_RECEIVABLE -> Lang.t("Opening balance")
    EntryType.ADJUSTMENT -> Lang.t("Adjustment")
}

/** Entry date: isi saal ki ho to sirf "24 Dec", purani ho to saal ke sath. */
fun entryDateLabel(iso: String, today: LocalDate = LocalDate.now()): String =
    try {
        val d = LocalDate.parse(iso)
        if (d.year == today.year) "${d.dayOfMonth} ${Lang.t(MONTH_SHORT[d.monthValue - 1])}"
        else prettyDate(d)
    } catch (e: Exception) { iso }

// ---- Home list (2026-12-25): sab suppliers, agle aane wale din ki tarteeb ----
// Jiska din guzar gaya woh ooper nahi aata: nextVisitDate usay agle din par
// le jata hai (weekly kal guzra to agla wohi din 6 din baad, monthly tareekh
// guzri to agle mahine), is liye woh khud neeche chala jata hai. Jiska koi
// din nahi woh sab se neeche. Barabar din par naam ki tarteeb.
data class HomeSupplier(val party: Party, val nextDate: LocalDate?, val balance: Long)

fun homeSuppliers(
    parties: List<Party>,
    balanceOf: (String) -> Long,
    today: LocalDate = LocalDate.now()
): List<HomeSupplier> = parties
    .map { HomeSupplier(it, nextVisitDate(it, today), balanceOf(it.id)) }
    .sortedWith(
        compareBy<HomeSupplier> { it.nextDate == null }
            .thenBy { it.nextDate }
            .thenBy { it.party.name.lowercase() }
    )

/** Today to pay = aaj jinko paise dene hain (next visit aaj) unka kul baqi.
 *  Sirf positive balance ginta hai — lene wala aaj ke dene mein nahi ghusta. */
fun todayToPay(home: List<HomeSupplier>, today: LocalDate = LocalDate.now()): Long =
    home.filter { it.nextDate == today }.sumOf { maxOf(0L, it.balance) }

/** Section ka naam: Today / Tomorrow / din ka naam (is hafte) / tareekh. */
fun homeSectionLabel(date: LocalDate?, today: LocalDate = LocalDate.now()): String = when {
    date == null -> Lang.t("No day set")
    date == today -> Lang.t("Today")
    date == today.plusDays(1) -> Lang.t("Tomorrow")
    date.isAfter(today) && date.isBefore(today.plusDays(7)) -> Lang.t(WEEK_DAYS[date.dayOfWeek.value - 1])
    date.year == today.year -> "${date.dayOfMonth} ${Lang.t(MONTH_SHORT[date.monthValue - 1])}"
    else -> prettyDate(date)
}

// ---- Record column + delete rule (2026-12-25) ----
// Record teen column hai: Entries | Goods received (laal) | Payment paid
// (hara). Dena barhane wali entry laal column mein (Goods, Refund,
// Opening-to-pay, positive Adjustment), dena kam karne wali hare column
// mein (Payment, Return, Discount, Opening-to-receive, negative
// Adjustment). Label left taraf saaf likha hota hai, confusion nahi.
enum class RecordColumn { GOODS, PAYMENT }

fun recordColumn(entry: Entry): RecordColumn =
    if (entry.signed >= 0) RecordColumn.GOODS else RecordColumn.PAYMENT

/** Delete sirf hisaab barabar (zero) par — na dene, na lene. */
fun deleteAllowed(balance: Long): Boolean = balance == 0L

/** Supplier record khulte hi DEFAULT All hai (2026-12-25), month nahi. */
fun defaultPeriodMode(): String = "sab"
