package com.owesistudio.moosakhata

import org.junit.Assert.*
import org.junit.Test

class LedgerTest {
    private fun entry(id: String, type: EntryType, rupees: Long, date: String, created: Long) =
        Entry(id, "p1", type, rupees * 100, date, createdAt = created)

    @Test fun acceptanceMath() {
        val s = LedgerState()
        s.parties["p1"] = Party("p1", "Supplier")
        s.entries["1"] = entry("1", EntryType.PURCHASE, 100_000, "2026-12-01", 1)
        s.entries["2"] = entry("2", EntryType.PAYMENT, 25_000, "2026-12-02", 2)
        assertEquals(75_000_00L, s.balance("p1"))
        s.entries["3"] = entry("3", EntryType.PAYMENT, 75_000, "2026-12-03", 3)
        assertEquals(0L, s.balance("p1"))
        assertEquals(3, s.sortedEntries("p1").size) // history preserved at zero
        s.entries["4"] = entry("4", EntryType.PAYMENT, 10_000, "2026-12-04", 4)
        assertEquals(-10_000_00L, s.balance("p1")) // overpayment = receivable
        s.entries["5"] = entry("5", EntryType.REFUND, 4_000, "2026-12-05", 5)
        assertEquals(-6_000_00L, s.balance("p1")) // refund reduces receivable
    }

    @Test fun backdatedRecalculates() {
        val s = LedgerState()
        s.parties["p1"] = Party("p1", "Supplier")
        s.entries["2"] = entry("2", EntryType.PAYMENT, 25_000, "2026-12-10", 2)
        s.entries["1"] = entry("1", EntryType.PURCHASE, 100_000, "2026-12-01", 99)
        val run = s.running("p1")
        assertEquals(100_000_00L, run[0].third)
        assertEquals(75_000_00L, run[1].third)
    }

    @Test fun paisaParsing() {
        assertEquals(123_45L, parsePaisa("123.45"))
        assertEquals(100_000_00L, parsePaisa("100,000"))
        assertEquals(-500_00L, parsePaisa("-500"))
        assertNull(parsePaisa("abc"))
        assertNull(parsePaisa("1.234"))
    }

    @Test fun voidExcluded() {
        val s = LedgerState()
        s.parties["p1"] = Party("p1", "Supplier")
        val e = entry("1", EntryType.PURCHASE, 5_000, "2026-12-01", 1)
        e.voided = true
        s.entries["1"] = e
        assertEquals(0L, s.balance("p1"))
    }
}
