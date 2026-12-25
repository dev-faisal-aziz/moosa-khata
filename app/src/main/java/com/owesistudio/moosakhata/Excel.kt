package com.owesistudio.moosakhata

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private fun xmlEsc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;")
    .replace(">", "&gt;").replace("\"", "&quot;")

private fun colName(i: Int): String {
    var n = i + 1; var s = ""
    while (n > 0) { val r = (n - 1) % 26; s = ('A' + r) + s; n = (n - 1) / 26 }
    return s
}

/** Asal .xlsx (Office Open XML) — koi bari library nahi, Excel/LibreOffice mein khulta hai. */
fun makeXlsx(rows: List<List<String>>): ByteArray {
    val sheet = StringBuilder()
    sheet.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
    sheet.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
    rows.forEachIndexed { r, row ->
        sheet.append("<row r=\"${r + 1}\">")
        row.forEachIndexed { c, v ->
            val ref = "${colName(c)}${r + 1}"
            val num = v.toDoubleOrNull()
            if (num != null && v.isNotBlank() && v.all { it.isDigit() || it == '.' || it == '-' })
                sheet.append("<c r=\"$ref\"><v>$v</v></c>")
            else
                sheet.append("<c r=\"$ref\" t=\"inlineStr\"><is><t>${xmlEsc(v)}</t></is></c>")
        }
        sheet.append("</row>")
    }
    sheet.append("</sheetData></worksheet>")
    val files = linkedMapOf(
        "[Content_Types].xml" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>""",
        "_rels/.rels" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""",
        "xl/workbook.xml" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Report" sheetId="1" r:id="rId1"/></sheets></workbook>""",
        "xl/_rels/workbook.xml.rels" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>""",
        "xl/worksheets/sheet1.xml" to sheet.toString()
    )
    val bos = ByteArrayOutputStream()
    ZipOutputStream(bos).use { zip ->
        for ((name, content) in files) {
            zip.putNextEntry(ZipEntry(name)); zip.write(content.toByteArray(Charsets.UTF_8)); zip.closeEntry()
        }
    }
    return bos.toByteArray()
}

fun reportRows(state: LedgerState, from: String, to: String): List<List<String>> {
    val rows = mutableListOf(listOf(Lang.t("Date"), Lang.t("Supplier"), Lang.t("Type"), Lang.t("Amount PKR"), Lang.t("Signed PKR"), Lang.t("Ref"), Lang.t("Method"), Lang.t("Author"), Lang.t("Note")))
    val entries = state.entries.values.filter { !it.voided && it.date in from..to }
        .sortedWith(compareBy<Entry>({ it.date }, { it.createdAt }, { it.id }))
    for (e in entries) rows.add(listOf(e.date, state.parties[e.partyId]?.name ?: "", e.type.label,
        "%.2f".format(kotlin.math.abs(e.amount) / 100.0), "%.2f".format(e.signed / 100.0),
        e.ref, e.method, e.author, e.note))
    rows.add(emptyList())
    rows.add(listOf(Lang.t("Supplier"), Lang.t("Opening"), Lang.t("Closing")))
    for (p in state.parties.values.filter { !it.deleted }.sortedBy { it.name.lowercase() }) {
        val opening = state.sortedEntries(p.id).filter { it.date < from }.sumOf { it.signed }
        rows.add(listOf(p.name, "%.2f".format(opening / 100.0), "%.2f".format(state.balanceAt(p.id, to) / 100.0)))
    }
    return rows
}
