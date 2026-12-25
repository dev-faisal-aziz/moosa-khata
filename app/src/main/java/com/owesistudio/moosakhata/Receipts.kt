package com.owesistudio.moosakhata

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File

// Receipt aur parchi: sirf simple English, sirf main info (FAISAL ruling 2026-12-25).
// Main info = shop name (if any), supplier, type, amount, previous balance,
// balance now, date. Nothing else.

/** Entry type in simple English for the receipt. */
fun receiptTypeEn(entry: Entry): String = when (entry.type) {
    EntryType.PURCHASE -> Lang.t("Purchase")
    EntryType.PAYMENT -> Lang.t("Payment")
    EntryType.RETURN -> Lang.t("Return")
    EntryType.REFUND -> Lang.t("Refund received")
    EntryType.DISCOUNT -> Lang.t("Discount")
    EntryType.OPENING_PAYABLE -> Lang.t("Opening balance")
    EntryType.OPENING_RECEIVABLE -> Lang.t("Opening balance")
    EntryType.ADJUSTMENT -> Lang.t("Adjustment")
}

/** Balance in simple English: Payable / Receivable / Clear. */
fun balanceLabelEn(balance: Long): String = when {
    balance > 0 -> Lang.tf("%1\$s Payable", fmtAbs(balance))
    balance < 0 -> Lang.tf("%1\$s Receivable", fmtAbs(balance))
    else -> Lang.t("Rs 0.00 Clear")
}

fun receiptLines(shop: Shop, party: Party, entry: Entry, prev: Long, resulting: Long): List<String> {
    val lines = mutableListOf<String>()
    if (shop.name.isNotBlank()) lines.add(shop.name)
    lines.add(Lang.t("Moosa Khata - Receipt"))
    lines.add(Lang.tf("Supplier: %1\$s", party.name))
    lines.add(Lang.tf("Date: %1\$s", prettyDate(entry.date)))
    lines.add("${receiptTypeEn(entry)}: ${fmtAbs(entry.amount)}")
    lines.add(Lang.tf("Previous balance: %1\$s", balanceLabelEn(prev)))
    lines.add(Lang.tf("Balance now: %1\$s", balanceLabelEn(resulting)))
    return lines
}

// ---- Thermal parchi (print) ----

/** Label left, rakam right — ek hi line mein, columns ke andar. */
fun printRow(label: String, value: String, cols: Int, bold: Boolean = false): List<PrintLine> {
    val l = ThermalPrinter.printAscii(label)
    val v = ThermalPrinter.printAscii(value)
    return if (l.length + 1 + v.length <= cols) {
        listOf(PrintLine(l + " ".repeat(cols - l.length - v.length) + v, bold = bold))
    } else {
        // Lambi rakam/naam: label apni line, rakam right-aligned agli line — katega nahi.
        wrapPrint(l, cols).map { PrintLine(it, bold = bold) } +
            PrintLine(v, PrintAlign.RIGHT, bold = bold)
    }
}

/** Lafz tod kar nahi, lafz ke hisab se agli line — naam/note beech se nahi katega. */
fun wrapPrint(text: String, cols: Int): List<String> {
    val clean = ThermalPrinter.printAscii(text)
    if (clean.isEmpty()) return emptyList()
    val out = mutableListOf<String>()
    var cur = ""
    for (word in clean.split(" ")) {
        var w = word
        while (w.length > cols) { // ek hi lafz columns se lamba ho to majbooran todo
            if (cur.isNotEmpty()) { out.add(cur); cur = "" }
            out.add(w.take(cols)); w = w.drop(cols)
        }
        cur = when {
            cur.isEmpty() -> w
            cur.length + 1 + w.length <= cols -> "$cur $w"
            else -> { out.add(cur); w }
        }
    }
    if (cur.isNotEmpty()) out.add(cur)
    return out
}

/**
 * Parchi ki poori shakal: centered header, supplier, bari rakam,
 * pehla -> amount -> ab balance (bold, barabar nishan wali lineon ke beech),
 * phir chhoti tafseel. Khaali shop naam/address koi jagah nahi leta.
 * Har line [widthMm] ke columns ke andar rehti hai (80mm=48, 58mm=32).
 */
fun receiptPrintLines(shop: Shop, party: Party, entry: Entry, prev: Long, resulting: Long,
                      widthMm: Int): List<PrintLine> {
    val cols = ThermalPrinter.columns(widthMm)
    val lines = mutableListOf<PrintLine>()
    fun center(text: String, bold: Boolean = false, big: Boolean = false) {
        for (part in wrapPrint(text, cols)) lines.add(PrintLine(part, PrintAlign.CENTER, bold, big))
    }
    if (shop.name.isNotBlank()) center(shop.name, bold = true, big = true)
    center(Lang.t("MOOSA KHATA"), bold = true)
    center(Lang.t("RECEIPT"))
    lines.add(PrintLine("-".repeat(cols)))
    for (part in wrapPrint(party.name, cols)) lines.add(PrintLine(part, bold = true))
    center(receiptTypeEn(entry), bold = true)
    center(fmtAbs(entry.amount), bold = true, big = true)
    lines.add(PrintLine("-".repeat(cols)))
    lines.addAll(printRow(Lang.t("Previous balance"), balanceLabelEn(prev), cols))
    lines.addAll(printRow(receiptTypeEn(entry),
        (if (entry.signed < 0) "- " else "+ ") + fmtAbs(entry.amount), cols))
    lines.add(PrintLine("=".repeat(cols)))
    lines.addAll(printRow(Lang.t("BALANCE NOW"), balanceLabelEn(resulting), cols, bold = true))
    lines.add(PrintLine("=".repeat(cols)))
    lines.addAll(printRow(Lang.t("Date"), prettyDate(entry.date), cols))
    return lines
}

// ---- Receipt PDF (WhatsApp share) ----

/**
 * Saaf professional PDF: ooper teal patti, supplier + type, bari rakam,
 * balance wala dabba, tafseel rows. Ek page, khaali cheez jagah nahi leti.
 */
fun makeReceiptPdf(shop: Shop, party: Party, entry: Entry, prev: Long, resulting: Long): ByteArray {
    val doc = PdfDocument()
    val w = 595; val h = 842; val m = 48f; val right = w - m
    val navy = 0xFF183B56.toInt(); val teal = 0xFF007D73.toInt()
    val gray = 0xFF6B7280.toInt(); val red = 0xFFB93434.toInt()
    fun paint(size: Float, color: Int, bold: Boolean = false) =
        Paint().apply { textSize = size; this.color = color; isFakeBoldText = bold; isAntiAlias = true }
    val page = doc.startPage(PdfDocument.PageInfo.Builder(w, h, 1).create())
    val c = page.canvas
    // Ooper wali patti
    c.drawRect(0f, 0f, w.toFloat(), 10f, paint(1f, teal))
    var y = m + 16f
    val headName = shop.name.ifBlank { Lang.t("Moosa Khata") }
    c.drawText(headName, m, y, paint(24f, navy, bold = true))
    val receiptLabel = Lang.t("RECEIPT")
    val rlPaint = paint(13f, teal, bold = true)
    c.drawText(receiptLabel, right - rlPaint.measureText(receiptLabel), y, rlPaint)
    y += 22f
    if (shop.name.isNotBlank()) { c.drawText(Lang.t("Moosa Khata"), m, y, paint(12.5f, gray)); y += 20f }
    y += 14f
    c.drawLine(m, y, right, y, paint(1f, 0xFFE3E8EC.toInt()).apply { strokeWidth = 1.5f }); y += 38f
    // Supplier + type
    c.drawText(Lang.t("SUPPLIER"), m, y, paint(11f, gray, bold = true)); y += 28f
    c.drawText(party.name, m, y, paint(22f, navy, bold = true)); y += 26f
    c.drawText(receiptTypeEn(entry), m, y, paint(14f, teal, bold = true)); y += 26f
    c.drawText(prettyDate(entry.date), m, y, paint(13f, gray)); y += 44f
    // Bari rakam beech mein
    val amt = fmtAbs(entry.amount)
    val amtPaint = paint(38f, navy, bold = true)
    c.drawText(amt, (w - amtPaint.measureText(amt)) / 2f, y, amtPaint); y += 40f
    // Balance dabba
    val boxTop = y
    val rows = listOf(
        Lang.t("Previous balance") to balanceLabelEn(prev),
        receiptTypeEn(entry) to (if (entry.signed < 0) "- " else "+ ") + fmtAbs(entry.amount),
        Lang.t("Balance now") to balanceLabelEn(resulting)
    )
    val boxH = rows.size * 34f + 24f
    c.drawRoundRect(m, boxTop, right, boxTop + boxH, 16f, 16f, paint(1f, 0xFFF4F7F8.toInt()))
    var ry = boxTop + 38f
    for ((i, row) in rows.withIndex()) {
        val last = i == rows.lastIndex
        if (last) c.drawLine(m + 20f, ry - 24f, right - 20f, ry - 24f,
            paint(1f, 0xFFE3E8EC.toInt()).apply { strokeWidth = 1.5f })
        val lp = paint(if (last) 16f else 14.5f, if (last) navy else gray, bold = last)
        val vp = paint(if (last) 17f else 14.5f,
            if (last && resulting > 0) red else if (last) teal else navy, bold = true)
        if (Lang.urdu) {
            // Urdu receipt: label right, rakam left.
            c.drawText(row.first, right - 20f - lp.measureText(row.first), ry, lp)
            c.drawText(row.second, m + 20f, ry, vp)
        } else {
            c.drawText(row.first, m + 20f, ry, lp)
            c.drawText(row.second, right - 20f - vp.measureText(row.second), ry, vp)
        }
        ry += 34f
    }
    y = boxTop + boxH + 44f
    doc.finishPage(page)
    val bos = ByteArrayOutputStream()
    doc.writeTo(bos); doc.close()
    return bos.toByteArray()
}

fun makePdf(lines: List<String>, title: String): ByteArray {
    val doc = PdfDocument()
    val pageWidth = 595; val pageHeight = 842; val margin = 40f; val lineH = 18f
    val paint = Paint().apply { textSize = 13f; color = 0xFF183B56.toInt() }
    val titlePaint = Paint().apply { textSize = 18f; isFakeBoldText = true; color = 0xFF183B56.toInt() }
    var pageNo = 1
    var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNo).create())
    var y = margin + 20f
    // Urdu PDF right se shuru hota hai (RTL), English left se.
    fun drawLine(text: String, p: Paint) {
        val x = if (Lang.urdu) pageWidth - margin - p.measureText(text) else margin
        page.canvas.drawText(text, x, y, p)
    }
    drawLine(title, titlePaint); y += 30f
    for (line in lines) {
        // Lambi line lafz ke hisab se todo, chaudi naap kar.
        var rest = line
        while (rest.isNotEmpty()) {
            if (y > pageHeight - margin) {
                doc.finishPage(page); pageNo++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNo).create())
                y = margin + 20f
            }
            var take = rest.length
            while (take > 1 && paint.measureText(rest.substring(0, take)) > pageWidth - 2 * margin) take--
            if (take < rest.length) {
                val space = rest.lastIndexOf(' ', take)
                if (space > 0) take = space
            }
            drawLine(rest.substring(0, take).trim(), paint); y += lineH
            rest = rest.substring(take).trim()
        }
        if (line.isEmpty()) y += lineH
    }
    doc.finishPage(page)
    val bos = ByteArrayOutputStream()
    doc.writeTo(bos); doc.close()
    return bos.toByteArray()
}

fun shareBytes(context: Context, bytes: ByteArray, fileName: String, mime: String, chooserTitle: String) {
    val dir = File(context.cacheDir, "shared").apply { mkdirs() }
    val file = File(dir, fileName)
    file.writeBytes(bytes)
    val uri: Uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, chooserTitle))
}

fun csvEscape(s: String): String = "\"" + s.replace("\"", "\"\"") + "\""

fun statementLines(state: LedgerState, party: Party, from: String, to: String): List<String> {
    val lines = mutableListOf<String>()
    if (state.shop.name.isNotBlank()) lines.add(state.shop.name)
    lines.add(Lang.tf("Statement: %1\$s", party.name))
    if (party.phone.isNotBlank()) lines.add(Lang.tf("Phone: %1\$s", party.phone))
    // Period saaf likha ho taake PDF parhne wale ko confusion na ho ke
    // ye poora hisaab hai ya sirf chune hue mahine/range ka.
    lines.add(if (from <= "2000-01-01") Lang.tf("Period: All entries up to %1\$s", prettyDate(to))
        else Lang.tf("Period: %1\$s to %2\$s", prettyDate(from), prettyDate(to)))
    val opening = state.sortedEntries(party.id).filter { it.date < from }.sumOf { it.signed }
    lines.add(Lang.tf("Balance before period: %1\$s", balanceLabel(opening)))
    lines.add("--------------------------------")
    var run = opening
    val inPeriod = state.sortedEntries(party.id).filter { it.date in from..to }
    if (inPeriod.isEmpty()) lines.add(Lang.t("No entries in this period."))
    for (e in inPeriod) {
        run += e.signed
        lines.add("${e.date}  ${e.type.label}  ${fmtAbs(e.amount)}  -> ${balanceLabel(run)}" +
            (if (e.ref.isNotBlank()) "  [${e.ref}]" else ""))
    }
    lines.add("--------------------------------")
    lines.add(Lang.tf("Closing balance: %1\$s", balanceLabel(run)))
    return lines
}

fun reportLines(state: LedgerState, from: String, to: String): List<String> {
    val lines = mutableListOf<String>()
    if (state.shop.name.isNotBlank()) lines.add(state.shop.name)
    lines.add(Lang.tf("Report: %1\$s to %2\$s", prettyDate(from), prettyDate(to)))
    lines.add(Lang.tf("Total to pay: %1\$s", fmt(state.grossPayable())))
    lines.add(Lang.tf("Total to receive: %1\$s", fmt(state.grossReceivable())))
    lines.add("--------------------------------")
    val inPeriod = state.entries.values.filter { !it.voided && it.date in from..to }
    for (t in EntryType.entries) {
        val sum = inPeriod.filter { it.type == t }.sumOf { kotlin.math.abs(it.amount) }
        if (sum != 0L) lines.add("${t.label}: ${fmt(sum)}")
    }
    lines.add("--------------------------------")
    lines.add(Lang.t("Supplier-wise account:"))
    for (p in state.parties.values.filter { !it.deleted }.sortedBy { it.name.lowercase() }) {
        val opening = state.sortedEntries(p.id).filter { it.date < from }.sumOf { it.signed }
        val closing = state.balanceAt(p.id, to)
        lines.add("${p.name}: ${Lang.t("Opening")} ${balanceLabel(opening)} | ${Lang.t("Balance now")} ${balanceLabel(closing)}")
    }
    return lines
}

fun reportCsv(state: LedgerState, from: String, to: String): String {
    val sb = StringBuilder(listOf("Date", "Supplier", "Type", "Amount PKR", "Signed PKR",
        "Ref", "Method", "Author", "Note").joinToString(",") { Lang.t(it) } + "\n")
    val entries = state.entries.values.filter { !it.voided && it.date in from..to }
        .sortedWith(compareBy<Entry>({ it.date }, { it.createdAt }, { it.id }))
    for (e in entries) {
        val party = state.parties[e.partyId]?.name ?: ""
        sb.append(listOf(e.date, party, e.type.label,
            "%.2f".format(kotlin.math.abs(e.amount) / 100.0),
            "%.2f".format(e.signed / 100.0), e.ref, e.method, e.author, e.note)
            .joinToString(",") { csvEscape(it) }).append("\n")
    }
    return sb.toString()
}


/** Local PDF backup: poora hisaab ek PDF mein (dekhne/print ke liye). */
fun backupPdfLines(state: LedgerState): List<String> {
    val lines = mutableListOf<String>()
    if (state.shop.name.isNotBlank()) lines.add(state.shop.name)
    lines.add(Lang.t("Moosa Khata — Full account (PDF backup)"))
    lines.add(Lang.tf("Date: %1\$s", prettyDate(today())))
    lines.add(Lang.tf("Total to pay: %1\$s", fmt(state.grossPayable())))
    lines.add(Lang.tf("Total to receive: %1\$s", fmt(state.grossReceivable())))
    val suppliers = state.parties.values.filter { !it.deleted }.sortedBy { it.name.lowercase() }
    lines.add(Lang.tf("Suppliers: %1\$s", suppliers.size))
    for (p in suppliers) {
        lines.add("--------------------------------")
        lines.add("${p.name} — ${balanceLabel(state.balance(p.id))}")
        if (visitLabel(p).isNotBlank()) lines.add(Lang.tf("Visit day: %1\$s", visitLabel(p)))
        if (p.notes.isNotBlank()) lines.add(Lang.tf("Additional info: %1\$s", p.notes))
        if (p.phone.isNotBlank()) lines.add(Lang.tf("Phone: %1\$s", p.phone))
        val entries = state.sortedEntries(p.id)
        if (entries.isEmpty()) lines.add(Lang.t("  No entries yet"))
        var run = 0L
        for (e in entries) {
            run += e.signed
            lines.add("  ${prettyDate(e.date)}  ${e.type.label}  " +
                "${fmtAbs(e.amount)}  -> ${balanceLabel(run)}" +
                (if (e.ref.isNotBlank()) "  [${e.ref}]" else ""))
        }
    }
    return lines
}

/**
 * Urdu parchi tasveer bana kar: har PrintLine phone ke font se draw hoti
 * hai (Urdu sahi judti hai), phir kaale nuqton mein badal kar raster
 * print. 80mm = 576 nuqte, 58mm = 384 nuqte.
 */
fun receiptRasterBytes(lines: List<PrintLine>, widthMm: Int, feedLines: Int, cut: Boolean): ByteArray {
    val widthPx = if (widthMm <= 58) 384 else 576
    val textSize = if (widthMm <= 58) 24f else 28f
    val lineH = (textSize * 1.9f).toInt() // Nastaliq ko unchai chahye
    val bmp = android.graphics.Bitmap.createBitmap(
        widthPx, lineH * lines.size + 8, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    canvas.drawColor(android.graphics.Color.WHITE)
    var y = 0f
    for (line in lines) {
        val paint = Paint().apply {
            this.textSize = if (line.doubleHeight) textSize * 1.5f else textSize
            isFakeBoldText = line.bold
            isAntiAlias = true
            color = android.graphics.Color.BLACK
        }
        val text = line.text
        val w = paint.measureText(text)
        val x = when (line.align) {
            PrintAlign.CENTER -> (widthPx - w) / 2f
            PrintAlign.RIGHT -> widthPx - w
            PrintAlign.LEFT -> if (Lang.urdu) widthPx - w else 0f
        }
        canvas.drawText(text, x.coerceAtLeast(0f), y + lineH * 0.72f, paint)
        y += lineH
    }
    val rows = (0 until bmp.height).map { ry ->
        BooleanArray(widthPx) { rx ->
            val px = bmp.getPixel(rx, ry)
            val lum = (android.graphics.Color.red(px) * 3 +
                android.graphics.Color.green(px) * 6 +
                android.graphics.Color.blue(px)) / 10
            lum < 160
        }
    }
    return ThermalPrinter.escPosRaster(rows, widthPx, feedLines, cut)
}
