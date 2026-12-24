package com.owesistudio.moosakhata

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class VisitDateTest {
    // 2026-12-24 Jumeraat (Thursday) hai.
    private val thu = LocalDate.of(2026, 12, 24)

    @Test fun weeklySameDayIsToday() {
        assertEquals(thu, nextWeeklyDate(4, thu)) // Jumeraat
    }

    @Test fun weeklyNextOccurrence() {
        assertEquals(LocalDate.of(2026, 12, 28), nextWeeklyDate(1, thu)) // agla Peer
        assertEquals(LocalDate.of(2026, 12, 25), nextWeeklyDate(5, thu)) // kal Jumma
    }

    @Test fun monthlyFutureDateThisMonth() {
        assertEquals(LocalDate.of(2026, 12, 28), nextMonthlyDate(28, thu))
        assertEquals(thu, nextMonthlyDate(24, thu))
    }

    @Test fun monthlyPassedDateNextMonth() {
        assertEquals(LocalDate.of(2027, 1, 5), nextMonthlyDate(5, thu))
    }

    @Test fun monthly31ClampsShortMonth() {
        assertEquals(LocalDate.of(2027, 2, 28), nextMonthlyDate(31, LocalDate.of(2027, 2, 10)))
        assertEquals(LocalDate.of(2027, 2, 28), nextMonthlyDate(31, LocalDate.of(2027, 1, 31).plusDays(1)))
    }
}
