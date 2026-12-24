package com.owesistudio.moosakhata

import org.junit.Assert.*
import org.junit.Test
import java.util.zip.ZipInputStream

class V7Test {
    @Test fun ocrPicksGrandTotal() {
        val r = parseBillText("Islam General Store\nBill No: INV-123\nItem 500\nGrand Total Rs 12,400.50")
        assertEquals(1240050L, r.amountPaisa)
        assertEquals("INV-123", r.billRef)
    }
    @Test fun ocrNoAmount() {
        assertNull(parseBillText("Shukriya").amountPaisa)
    }
    @Test fun xlsxIsValidZipWithSheet() {
        val bytes = makeXlsx(listOf(listOf("Date", "Amount"), listOf("2026-12-24", "100.50")))
        val names = mutableListOf<String>()
        ZipInputStream(bytes.inputStream()).use { zip ->
            var e = zip.nextEntry
            while (e != null) { names.add(e.name); e = zip.nextEntry }
        }
        assertTrue("xl/worksheets/sheet1.xml" in names)
        assertTrue("[Content_Types].xml" in names)
    }
    @Test fun cryptoRoundTripAndWrongKeyFails() {
        val key = Crypto.keyForCode("moosa-store-123")
        val enc = Crypto.encrypt(key, "hisaab".toByteArray())
        assertEquals("hisaab", Crypto.decrypt(key, enc).toString(Charsets.UTF_8))
        try {
            Crypto.decrypt(Crypto.keyForCode("doosra-code-456"), enc)
            fail("wrong code must not decrypt")
        } catch (e: Exception) { /* expected */ }
    }
}
