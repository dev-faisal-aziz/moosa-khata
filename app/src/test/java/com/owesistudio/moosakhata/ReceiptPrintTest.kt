package com.owesistudio.moosakhata

import org.junit.Assert.*
import org.junit.Test

class ReceiptPrintTest {
    private fun entry(type: EntryType = EntryType.PAYMENT, rupees: Long = 70_000,
                      note: String = "General store, bazaar wali dukaan") =
        Entry("abcd1234ef", "p1", type, rupees * 100, "2026-12-18",
            note = note, author = "MOOSA", createdAt = 1)

    @Test fun parchiLinesFitColumns80And58() {
        val party = Party("p1", "Islam Khan")
        for (width in listOf(80, 58)) {
            val cols = ThermalPrinter.columns(width)
            val lines = receiptPrintLines(Shop(), party, entry(), 105_000_00, 35_000_00, width)
            for (line in lines) {
                assertTrue("width $width line '${line.text}' cols $cols se lambi",
                    line.text.length <= cols)
                assertTrue(line.text.all { it.code in 32..126 })
            }
            val text = lines.joinToString("\n") { it.text }
            assertTrue(text.contains("MOOSA KHATA"))
            assertTrue(text.contains("Rs 70,000.00"))
            assertTrue(text.contains("BALANCE NOW"))
            assertTrue(text.contains("Payment"))
            assertTrue(text.contains("Payable"))
            assertTrue(!text.contains("Dene hain"))
            assertTrue(!text.contains("Additional info"))
            assertTrue(text.contains("Rs 35,000.00"))
            assertTrue(text.contains("18 Dec 2026"))
        }
    }

    @Test fun khaaliShopJagahNahiLeta() {
        val party = Party("p1", "Islam Khan")
        val lines = receiptPrintLines(Shop(), party, entry(), 0, 0, 80)
        assertEquals("MOOSA KHATA", lines.first().text)
        val withShop = receiptPrintLines(
            Shop("Moosa General Store", "Bazaar Road", "0300-1234567"),
            party, entry(), 0, 0, 80)
        assertEquals("Moosa General Store", withShop.first().text)
        assertTrue(withShop.first().bold && withShop.first().doubleHeight)
    }

    @Test fun lambaNaamKategaNahiNoteParchiParNahi() {
        // Main info only: additional info parchi par nahi aati, lamba naam kat-ta nahi.
        val party = Party("p1", "Muhammad Islam Khan General Store And Wholesale Dealer")
        val lines = receiptPrintLines(Shop(), party,
            entry(note = "Ye additional info parchi par nahi aani chahye"),
            1_000_000_00, 930_000_00, 58)
        assertTrue(lines.all { it.text.length <= 32 })
        val joined = lines.joinToString(" ") { it.text }
        assertTrue(joined.contains("Wholesale"))
        assertTrue(!joined.contains("additional info"))
    }

    @Test fun escPosStyledCodes() {
        val data = ThermalPrinter.escPosStyled(
            listOf(PrintLine("MOOSA KHATA", PrintAlign.CENTER, bold = true, doubleHeight = true),
                PrintLine("Rs 35,000.00 - Dene hain", PrintAlign.RIGHT, bold = true)),
            widthMm = 80, feedLines = 2, cut = true)
        val bytes = data.map { it.toInt() and 0xFF }
        // init, center align, bold on, double height, cut maujood hon
        assertEquals(listOf(0x1B, 0x40), bytes.take(2))
        assertTrue(bytes.windowed(3).contains(listOf(0x1B, 0x61, 1)))
        assertTrue(bytes.windowed(3).contains(listOf(0x1B, 0x45, 1)))
        assertTrue(bytes.windowed(3).contains(listOf(0x1D, 0x21, 0x01)))
        assertTrue(bytes.windowed(4).contains(listOf(0x1D, 0x56, 0x42, 0x00)))
        // aakhir mein sirf 2 feed lines (cut se pehle), roll fazool nahi niklega
        assertEquals(2, bytes.takeWhile { true }.let {
            var n = 0; var i = bytes.size - 5
            while (i >= 0 && bytes[i] == 0x0A) { n++; i-- }; n
        })
    }

    @Test fun asciiSanitize() {
        assertEquals("Rs 35,000.00 - Dene hain",
            ThermalPrinter.printAscii("Rs 35,000.00 · Dene hain"))
        assertEquals("Moosa Khata - Receipt",
            ThermalPrinter.printAscii("Moosa Khata — Receipt"))
    }
}
