package com.owesistudio.moosakhata

import android.content.Context
import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File

fun receiptLines(shop: Shop, party: Party, entry: Entry, prev: Long, resulting: Long): List<String> {
    val lines = mutableListOf<String>()
    if (shop.name.isNotBlank()) lines.add(shop.name)
    if (shop.address.isNotBlank()) lines.add(shop.address)
    if (shop.phone.isNotBlank()) lines.add(shop.phone)
    lines.add("Moosa Khata — Receipt")
    lines.add("Shop-generated receipt (supplier acknowledgment nahi)")
    lines.add("--------------------------------")
    lines.add("Party: ${party.name}")
    lines.add("Type: ${entry.type.label}")
    lines.add("Date: ${entry.date}")
    lines.add("Receipt ID: ${entry.id.take(8)}")
    if (entry.ref.isNotBlank()) lines.add("Bill ref: ${entry.ref}")
    if (entry.method.isNotBlank()) lines.add("Method: ${entry.method}")
    if (entry.author.isNotBlank()) lines.add("By: ${entry.author}")
    lines.add("--------------------------------")
    lines.add("Pehla balance: ${balanceLabel(prev)}")
    lines.add("Amount: ${fmtAbs(entry.amount)}")
    lines.add("Ab balance: ${balanceLabel(resulting)}")
    if (entry.note.isNotBlank()) lines.add("Note: ${entry.note}")
    return lines
}

fun makePdf(lines: List<String>, title: String): ByteArray {
    val doc = PdfDocument()
    val pageWidth = 595; val pageHeight = 842; val margin = 40f; val lineH = 18f
    val paint = Paint().apply { textSize = 13f; color = 0xFF183B56.toInt() }
    val titlePaint = Paint().apply { textSize = 18f; isFakeBoldText = true; color = 0xFF183B56.toInt() }
    var pageNo = 1
    var page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNo).create())
    var y = margin + 20f
    page.canvas.drawText(title, margin, y, titlePaint); y += 30f
    for (line in lines) {
        if (y > pageHeight - margin) {
            doc.finishPage(page); pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNo).create())
            y = margin + 20f
        }
        // Wrap long lines crudely at 78 chars.
        var rest = line
        while (rest.length > 78) {
            page.canvas.drawText(rest.take(78), margin, y, paint); y += lineH
            rest = rest.drop(78)
            if (y > pageHeight - margin) {
                doc.finishPage(page); pageNo++
                page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNo).create())
                y = margin + 20f
            }
        }
        page.canvas.drawText(rest, margin, y, paint); y += lineH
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
    lines.add("Statement: ${party.name}")
    if (party.phone.isNotBlank()) lines.add("Phone: ${party.phone}")
    lines.add("Period: $from to $to")
    val opening = state.sortedEntries(party.id).filter { it.date < from }.sumOf { it.signed }
    lines.add("Opening balance: ${balanceLabel(opening)}")
    lines.add("--------------------------------")
    var run = opening
    for (e in state.sortedEntries(party.id).filter { it.date in from..to }) {
        run += e.signed
        lines.add("${e.date}  ${e.type.label}  ${fmtAbs(e.amount)}  -> ${balanceLabel(run)}" +
            (if (e.ref.isNotBlank()) "  [${e.ref}]" else ""))
    }
    lines.add("--------------------------------")
    lines.add("Closing balance: ${balanceLabel(run)}")
    return lines
}

fun reportLines(state: LedgerState, from: String, to: String): List<String> {
    val lines = mutableListOf<String>()
    if (state.shop.name.isNotBlank()) lines.add(state.shop.name)
    lines.add("Report: $from to $to")
    lines.add("Kul dene hain (payable): ${fmt(state.grossPayable())}")
    lines.add("Kul lene hain (receivable): ${fmt(state.grossReceivable())}")
    lines.add("--------------------------------")
    val inPeriod = state.entries.values.filter { !it.voided && it.date in from..to }
    for (t in EntryType.entries) {
        val sum = inPeriod.filter { it.type == t }.sumOf { kotlin.math.abs(it.amount) }
        if (sum != 0L) lines.add("${t.label}: ${fmt(sum)}")
    }
    lines.add("--------------------------------")
    lines.add("Party-wise balances:")
    for (p in state.parties.values.filter { !it.deleted }.sortedBy { it.name.lowercase() }) {
        val opening = state.sortedEntries(p.id).filter { it.date < from }.sumOf { it.signed }
        val closing = state.balanceAt(p.id, to)
        lines.add("${p.name}: opening ${balanceLabel(opening)} | closing ${balanceLabel(closing)}")
    }
    return lines
}

fun reportCsv(state: LedgerState, from: String, to: String): String {
    val sb = StringBuilder("Date,Party,Type,Amount PKR,Signed PKR,Ref,Method,Author,Note\n")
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
