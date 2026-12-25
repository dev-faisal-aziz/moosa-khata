package com.owesistudio.moosakhata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 2026-12-25: record column, All default, delete rule, English/Urdu,
 *  back system, khali amount field, bill picture, Urdu parchi raster. */
class RecordLangDeleteTest {

    private fun entry(type: EntryType, rupees: Long) =
        Entry("e1", "p1", type, rupees * 100, "2026-12-25", createdAt = 1)

    @Test fun deleteOnlyWhenBalanceZero() {
        assertTrue(deleteAllowed(0))
        assertFalse(deleteAllowed(45_000_00))   // dene baqi: Pay now to delete
        assertFalse(deleteAllowed(-5_000_00))   // lene baqi: settle first
        assertFalse(deleteAllowed(1))           // ek paisa bhi baqi ho to nahi
    }

    @Test fun recordColumnMappingEveryType() {
        // Laal column (dena barha)
        assertEquals(RecordColumn.GOODS, recordColumn(entry(EntryType.PURCHASE, 100)))
        assertEquals(RecordColumn.GOODS, recordColumn(entry(EntryType.REFUND, 100)))
        assertEquals(RecordColumn.GOODS, recordColumn(entry(EntryType.OPENING_PAYABLE, 100)))
        // Hara column (dena kam)
        assertEquals(RecordColumn.PAYMENT, recordColumn(entry(EntryType.PAYMENT, 100)))
        assertEquals(RecordColumn.PAYMENT, recordColumn(entry(EntryType.RETURN, 100)))
        assertEquals(RecordColumn.PAYMENT, recordColumn(entry(EntryType.DISCOUNT, 100)))
        assertEquals(RecordColumn.PAYMENT, recordColumn(entry(EntryType.OPENING_RECEIVABLE, 100)))
        // Adjustment sign se
        assertEquals(RecordColumn.GOODS,
            recordColumn(Entry("e", "p", EntryType.ADJUSTMENT, 500, "2026-12-25")))
        assertEquals(RecordColumn.PAYMENT,
            recordColumn(Entry("e", "p", EntryType.ADJUSTMENT, -500, "2026-12-25")))
    }

    @Test fun recordDefaultIsAllMonthAndRangeStillWork() {
        assertEquals("sab", defaultPeriodMode())
        val entries = listOf(
            entry(EntryType.OPENING_PAYABLE, 10_000).copy(date = "2026-11-05"),
            entry(EntryType.PURCHASE, 2_000).copy(date = "2026-12-10"),
            entry(EntryType.PAYMENT, 3_000).copy(date = "2026-12-20")
        )
        // Month filter
        val dec = periodSummary(entries, "2026-12-01", "2026-12-31")
        assertEquals(10_000_00L, dec.opening)
        assertEquals(9_000_00L, dec.closing)
        // Range filter
        val range = periodSummary(entries, "2026-12-15", "2026-12-31")
        assertEquals(12_000_00L, range.opening)
        assertEquals(9_000_00L, range.closing)
    }

    @Test fun urduTranslationsAndTemplates() {
        Lang.urdu = true
        try {
            assertEquals("مال آیا", Lang.t("Goods received"))
            assertEquals("ادائیگی کی", Lang.t("Payment paid"))
            assertEquals("رقم", Lang.t("Amount"))
            assertEquals("سب", Lang.t("All"))
            assertEquals("بل کی تصویر لگائیں", Lang.t("Add bill picture"))
            assertEquals("Rs 45,000 ابھی دینے ہیں۔ حذف کرنے کے لیے پہلے ادائیگی کریں۔",
                Lang.tf("%1\$s still to pay. Pay now to delete this supplier.", "Rs 45,000"))
            assertEquals("Rs 5,000 ابھی لینے ہیں۔ حذف کرنے کے لیے پہلے حساب برابر کریں۔",
                Lang.tf("%1\$s still to receive. Settle the account to delete this supplier.",
                    "Rs 5,000"))
            // Receipt lines Urdu mein, naam waisa hi
            val lines = receiptLines(Shop(""), Party("p1", "Islam Khan"),
                entry(EntryType.PAYMENT, 2_330), 2_330_00, 0)
            assertTrue(lines.any { it.contains("Islam Khan") })
            assertTrue(lines.none { it.contains("Previous balance") })
            assertTrue(lines.any { it.contains("پہلا بیلنس") })
        } finally { Lang.urdu = false }
        assertEquals("Goods received", Lang.t("Goods received"))
    }

    /** Urdu mode mein koi app lafz English reh na jaye (naam/numbers siwa).
     *  Source ke har English jumle ko dictionary se milata hai. */
    @Test fun languageCoverageNoEnglishLeft() {
        val dir = File("src/main/java/com/owesistudio/moosakhata")
        assertTrue("source dir", dir.isDirectory)
        val allow = setOf(
            // keys / stored values / file names / technical
            "Owner", "Staff", "Home", "Suppliers", "Settings", "All", "To pay",
            "To receive", "Clear", "Archive", "This month", "Last month", "Today",
            "Bluetooth", "Wi-Fi", "USB", "MK", "Moosa ", "Khata", "Rs  ",
            "Correction by ", "bill", "shared", "main", "welcome", "create",
            "join", "recover", "code", "backup", "report", "printer", "naam",
            "history", "month", "sab", "range", "WEEKLY", "MONTHLY", "PENDING",
            "DISMISSED", "NONE", "Owner", "archived", "deleted", "entry",
            "party_upsert", "schedule_upsert", "entry_void", "attachment_remove",
            "shop_settings", "payment", "purchase", "return", "supplier",
            "calendar", "delete", "void", "attachment", "shop", "other",
            "application/pdf", "text/csv", "text/plain", "image/*",
            "application/octet-stream", "image/jpeg", "bill.jpg",
            "bill-camera.jpg", "auto-backup.mkbackup", "moosa-auto-backup",
            "moosa_khata.db", "moosa_khata_master", "AndroidKeyStore",
            "AES/GCM/NoPadding", "PBKDF2WithHmacSHA256", "AES-256-GCM",
            "SHA-256", "AES", "MQTT", "HTTPS", "PK", "en", "ur",
            "d MMM, h:mm a", "UNUSED_VARIABLE", "MissingPermission"
        )
        val missing = sortedSetOf<String>()
        dir.listFiles { f -> f.extension == "kt" && f.name != "Lang.kt" }!!.forEach { f ->
            f.readLines().forEach { raw ->
                val line = raw.trim()
                if (line.startsWith("//") || line.startsWith("*")) return@forEach
                Regex("\"((?:[^\"\\\\]|\\\\.)*)\"").findAll(raw).forEach { m ->
                    val v = m.groupValues[1].replace("\\\"", "\"")
                    if (!v.any { it in 'A'..'Z' || it in 'a'..'z' }) return@forEach
                    if (v.contains("$") || v.contains("/") && !v.contains(" / ")) return@forEach
                    if (v in allow || v in Lang.UR) return@forEach
                    // JSON/SQL keys, ids, formats
                    if (v.matches(Regex("[a-z][a-zA-Z0-9_]*"))) return@forEach
                    if (v.any { it in "<>=%\\" } || v.endsWith(".json") ||
                        v.endsWith(".io") || v.endsWith(".org") || v.endsWith(".com") ||
                        v.startsWith("mk-") || v.startsWith("broker.") ||
                        v.startsWith("test.") || v == "Rs" || v == "Rs " ||
                        v == "M" || v == ".files" || v == "_iv" || v.startsWith("&") || v.contains("Content_Types") || v.startsWith("Moosa Khata v") || v in setOf("grand total", "net total", "total payable") || v.startsWith("00001101") || v == " else " ||
                        v.contains("2026") || v == "24 Dec" ||
                        v.startsWith("CREATE") || v.startsWith("SELECT") ||
                        v.startsWith("moosa-khata") || v.startsWith("statement-") ||
                        v.startsWith("receipt-") || v.contains(".pdf") ||
                        v.contains(".mkbackup") || v.contains("://")) return@forEach
                    missing.add("${f.name}: $v")
                }
            }
        }
        assertTrue("Urdu dictionary mein ye lafz nahi:\n" + missing.joinToString("\n"),
            missing.isEmpty())
    }

    /** Back har screen: record, settings andar, onboarding; tab history nahi. */
    @Test fun backNavigationEveryScreen() {
        val src = File("src/main/java/com/owesistudio/moosakhata/MainActivity.kt").readText()
        // Record back = pichli screen (Home/Suppliers jahan se khula)
        assertTrue(src.contains("BackHandler { back() }"))
        // Settings andar wali screen se back Settings main
        assertTrue(src.contains("BackHandler(page != \"main\") { page = \"main\" }"))
        // Onboarding step se back welcome
        assertTrue(src.contains("BackHandler(enabled = step != \"welcome\")"))
        // Tab badalne par record band — ajeeb history nahi
        assertTrue(src.contains("tab = name; selectedParty = null"))
        // Home root par koi BackHandler nahi jo app band roke
        val home = src.substring(src.indexOf("fun HomeScreen"), src.indexOf("fun HomeSupplierRow"))
        assertFalse(home.contains("BackHandler"))
    }

    /** Amount field khali khule, label sirf Amount. */
    @Test fun amountFieldStartsEmptyLabelAmount() {
        val src = File("src/main/java/com/owesistudio/moosakhata/MainActivity.kt").readText()
        assertFalse(src.contains("(it / 100.0).toString()"))
        assertFalse(src.contains("How much did you pay"))
        assertFalse(src.contains("How much goods"))
        assertTrue(src.contains("val question = Lang.t(\"Amount\")"))
    }

    /** Urdu parchi raster: GS v 0 header, sahi chaudai. */
    @Test fun urduParchiRasterBytes() {
        val rows = listOf(BooleanArray(576) { it % 2 == 0 }, BooleanArray(576))
        val data = ThermalPrinter.escPosRaster(rows, 576, 2, false)
        // ESC @ phir GS v 0
        assertEquals(0x1B, data[0].toInt() and 0xFF)
        assertEquals(0x1D, data[2].toInt() and 0xFF)
        assertEquals(0x76, data[3].toInt() and 0xFF)
        assertEquals(72, data[6].toInt() and 0xFF) // 576/8 bytes per row
        assertEquals(2, data[8].toInt() and 0xFF)  // 2 rows
    }
}
