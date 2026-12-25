package com.owesistudio.moosakhata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PeriodFilterTest {
    private fun entry(id: String, type: EntryType, rupees: Long, date: String, created: Long) =
        Entry(id, "p1", type, rupees * 100, date, createdAt = created)

    private fun state(): LedgerState {
        val s = LedgerState()
        s.parties["p1"] = Party("p1", "Islam Khan")
        // Shuru ka balance Oct mein, phir Dec ki harkat, phir Jan ki qist.
        s.entries["1"] = entry("1", EntryType.OPENING_PAYABLE, 1_000_000, "2026-10-09", 1)
        s.entries["2"] = entry("2", EntryType.PAYMENT, 100_000, "2026-12-18", 2)
        s.entries["3"] = entry("3", EntryType.PURCHASE, 50_000, "2026-12-20", 3)
        s.entries["4"] = entry("4", EntryType.RETURN, 20_000, "2026-12-24", 4)
        s.entries["5"] = entry("5", EntryType.PAYMENT, 10_000, "2027-01-05", 5)
        return s
    }

    @Test fun decemberSummaryMatchesExample() {
        val s = state()
        val sum = periodSummary(s.sortedEntries("p1"), "2026-12-01", "2026-12-31")
        // Period se pehle baqi 1,000,000; Dec mein Maal +50,000,
        // Paise -100,000, Maal wapas -20,000; aakhir baqi 930,000.
        assertEquals(1_000_000_00L, sum.opening)
        assertEquals(
            listOf(
                "Goods received" to 50_000_00L,
                "Payment paid" to -100_000_00L,
                "Goods returned" to -20_000_00L
            ),
            sum.movements
        )
        assertEquals(930_000_00L, sum.closing)
        // Aakhir baqi wohi hai jo us date tak ka asal balance hai.
        assertEquals(s.balanceAt("p1", "2026-12-31"), sum.closing)
    }

    @Test fun emptyPeriodKeepsBalance() {
        val s = state()
        val sum = periodSummary(s.sortedEntries("p1"), "2027-02-01", "2027-02-28")
        assertEquals(920_000_00L, sum.opening)
        assertTrue(sum.movements.isEmpty())
        assertEquals(920_000_00L, sum.closing)
    }

    @Test fun monthRanges() {
        val dec25 = LocalDate.of(2026, 12, 25)
        assertEquals("2026-12-01" to "2026-12-31", monthRange(0, dec25))
        assertEquals("2026-11-01" to "2026-11-30", monthRange(-1, dec25))
        // February leap year nahi hai 2027 mein.
        assertEquals("2027-02-01" to "2027-02-28", monthRange(0, LocalDate.of(2027, 2, 10)))
    }

    @Test fun monthTitleAndPickerOffset() {
        val dec25 = LocalDate.of(2026, 12, 25)
        assertEquals("December 2026", monthTitle(0, dec25))
        assertEquals("November 2026", monthTitle(-1, dec25))
        assertEquals("December 2025", monthTitle(-12, dec25))
        assertEquals(0L, monthOffsetFor(2026, 12, dec25))
        assertEquals(-1L, monthOffsetFor(2026, 11, dec25))
        assertEquals(-14L, monthOffsetFor(2025, 10, dec25))
        // Aane wala mahina positive offset hai — picker mein band rehta hai.
        assertEquals(1L, monthOffsetFor(2027, 1, dec25))
    }

    @Test fun rangeTitleSaaf() {
        assertEquals("1 Nov – 25 Dec 2026", rangeTitle("2026-11-01", "2026-12-25"))
        assertEquals("1 – 25 Dec 2026", rangeTitle("2026-12-01", "2026-12-25"))
        assertEquals("1 Oct 2025 – 25 Dec 2026", rangeTitle("2025-10-01", "2026-12-25"))
    }

    @Test fun statementShowsOnlyChosenPeriod() {
        val lines = statementLines(state(), Party("p1", "Islam Khan"),
            "2026-12-01", "2026-12-31")
        val text = lines.joinToString("\n")
        assertTrue(text.contains("Period: 1 Dec 2026 to 31 Dec 2026"))
        assertTrue(text.contains("Balance before period: Rs 1,000,000"))
        assertTrue(text.contains("Closing balance: Rs 930,000"))
        // Jan wali qist Dec statement mein nahi aani chahye.
        assertTrue(!text.contains("2027-01-05"))
    }
}
