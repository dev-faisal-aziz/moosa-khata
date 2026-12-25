package com.owesistudio.moosakhata

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/**
 * Home tarteeb (2026-12-25): sab suppliers agle aane wale din ke hisaab se.
 * Jiska din guzar gaya woh ooper NAHI — agle din ke hisaab se neeche.
 * Aaj = Friday 25 Dec 2026.
 */
class HomeListTest {
    private val today = LocalDate.of(2026, 12, 25) // Friday

    private fun weekly(id: String, name: String, day: Int) =
        Party(id, name, visitKind = "WEEKLY", visitDay = day)

    @Test fun orderByNextVisitPassedDayGoesDown() {
        // Moosa Friday (aaj), Islam Saturday (kal), Azam Monday,
        // Shahid Thursday (kal guzra -> agla Thursday, 6 din baad),
        // Bilal koi din nahi -> sab se neeche.
        val parties = listOf(
            weekly("p5", "Bilal", 0).apply { visitKind = "" },
            weekly("p4", "Shahid", 4),
            weekly("p3", "Azam", 1),
            weekly("p2", "Islam Khan", 6),
            weekly("p1", "Moosa", 5)
        )
        val balances = mapOf(
            "p1" to 595_000_00L, "p2" to 450_000_00L, "p3" to 300_000_00L,
            "p4" to 500_000_00L, "p5" to 300_000_00L
        )
        val home = homeSuppliers(parties, { balances[it] ?: 0L }, today)
        assertEquals(
            listOf("Moosa", "Islam Khan", "Azam", "Shahid", "Bilal"),
            home.map { it.party.name }
        )
        // Shahid ka agla din 31 Dec hai, guzra hua 24 Dec nahi.
        assertEquals(LocalDate.of(2026, 12, 31), home[3].nextDate)
        assertEquals(null, home[4].nextDate)
    }

    @Test fun monthlyPassedDateGoesNextMonth() {
        // Monthly 24 tareekh: 24 Dec guzar gaya -> agla 24 Jan, neeche.
        // Monthly 26 tareekh: kal. Weekly Friday: aaj sab se ooper.
        val parties = listOf(
            Party("m1", "Monthly24", visitKind = "MONTHLY", visitDay = 24),
            Party("m2", "Monthly26", visitKind = "MONTHLY", visitDay = 26),
            weekly("w1", "TodayWala", 5)
        )
        val home = homeSuppliers(parties, { 100_00L }, today)
        assertEquals(listOf("TodayWala", "Monthly26", "Monthly24"), home.map { it.party.name })
        assertEquals(LocalDate.of(2027, 1, 24), home[2].nextDate)
    }

    @Test fun todayToPayOnlyTodaysPositiveBalances() {
        // Aaj walay: Moosa 595,000 dena, Advance wala -50,000 (lene hain,
        // aaj ke dene mein nahi ghusega). Kal wala 450,000 nahi ginega.
        val parties = listOf(
            weekly("p1", "Moosa", 5),
            weekly("p2", "Advance", 5),
            weekly("p3", "Islam Khan", 6)
        )
        val balances = mapOf("p1" to 595_000_00L, "p2" to -50_000_00L, "p3" to 450_000_00L)
        val home = homeSuppliers(parties, { balances[it] ?: 0L }, today)
        assertEquals(595_000_00L, todayToPay(home, today))
    }

    @Test fun sectionLabels() {
        assertEquals("Today", homeSectionLabel(today, today))
        assertEquals("Tomorrow", homeSectionLabel(today.plusDays(1), today))
        assertEquals("Monday", homeSectionLabel(LocalDate.of(2026, 12, 28), today))
        assertEquals("24 Jan 2027", homeSectionLabel(LocalDate.of(2027, 1, 24), today))
        assertEquals("No day set", homeSectionLabel(null, today))
    }

    @Test fun sameDaySortedByName() {
        val parties = listOf(weekly("p2", "Zahid", 5), weekly("p1", "Aslam", 5))
        val home = homeSuppliers(parties, { 0L }, today)
        assertEquals(listOf("Aslam", "Zahid"), home.map { it.party.name })
    }
}
