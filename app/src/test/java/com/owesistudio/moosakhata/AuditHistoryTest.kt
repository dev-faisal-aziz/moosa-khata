package com.owesistudio.moosakhata

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class AuditHistoryTest {
    private val zone: ZoneId = ZoneId.of("Asia/Karachi")
    private fun at(date: LocalDate, hour: Int, minute: Int): Long =
        date.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun event(
        id: String, type: String, partyId: String, createdAt: Long, payload: JSONObject
    ) = Event(id, "ws", "a1", "MOOSA", "d1", type, partyId, "2026-12-24", createdAt, payload)

    private fun stateWithIslam(): LedgerState {
        val s = LedgerState()
        s.parties["p1"] = Party("p1", name = "Islam Khan")
        return s
    }

    @Test fun paymentTitleHasNameAndAmount() {
        val e = event("e1", "entry", "p1", 1L, JSONObject()
            .put("entryType", "PAYMENT").put("amount", 7_000_000L))
        assertEquals("Islam Khan — Payment paid Rs 70,000", auditTitle(e, stateWithIslam()))
        assertEquals("payment", auditKind(e))
    }

    @Test fun purchaseAndOpeningTitles() {
        val buy = event("e2", "entry", "p1", 1L, JSONObject()
            .put("entryType", "PURCHASE").put("amount", 15_050L))
        assertEquals("Islam Khan — Goods received Rs 150.50", auditTitle(buy, stateWithIslam()))
        val open = event("e3", "entry", "p1", 1L, JSONObject()
            .put("entryType", "OPENING_PAYABLE").put("amount", 100_000_000L))
        assertEquals("Islam Khan — Opening balance Rs 1,000,000",
            auditTitle(open, stateWithIslam()))
    }

    @Test fun firstPartyEventIsNewSupplierLaterIsEdit() {
        val s = stateWithIslam()
        val created = event("e4", "party_upsert", "p1", 100L, JSONObject()
            .put("name", "Islam Khan").put("visitKind", "WEEKLY").put("visitDay", 5))
        val edited = event("e5", "party_upsert", "p1", 200L, JSONObject()
            .put("name", "Islam Khan").put("visitKind", "WEEKLY").put("visitDay", 5))
        val rows = auditRows(listOf(created, edited), s)
        assertEquals("Islam Khan details changed", rows[0].title)
        assertEquals("New supplier — Islam Khan", rows[1].title)
    }

    @Test fun archiveDeleteAndScheduleTitles() {
        val s = stateWithIslam()
        val arch = event("e6", "party_upsert", "p1", 1L, JSONObject().put("archived", true))
        assertEquals("Islam Khan — archived", auditTitle(arch, s))
        assertEquals("archive", auditKind(arch))
        val unarch = event("e7", "party_upsert", "p1", 1L, JSONObject().put("archived", false))
        assertEquals("Islam Khan — removed from archive", auditTitle(unarch, s))
        val del = event("e8", "party_upsert", "p1", 1L, JSONObject().put("deleted", true))
        assertEquals("Islam Khan — supplier deleted", auditTitle(del, s))
        val sched = event("e9", "schedule_upsert", "p1", 1L, JSONObject()
            .put("scheduleId", "s1").put("status", "PENDING"))
        assertEquals("Islam Khan — visit day set", auditTitle(sched, s))
        assertEquals("calendar", auditKind(sched))
    }

    @Test fun unknownSupplierDoesNotInventName() {
        val e = event("e10", "entry", "gone", 1L, JSONObject()
            .put("entryType", "PAYMENT").put("amount", 50_000L))
        assertEquals("Payment paid Rs 500", auditTitle(e, LedgerState()))
    }

    @Test fun dayGroupsAndClock() {
        val today = LocalDate.of(2026, 12, 25)
        assertEquals("Today", auditDayLabel(at(today, 10, 18), today, zone))
        assertEquals("Yesterday", auditDayLabel(at(today.minusDays(1), 22, 18), today, zone))
        assertEquals("20 Dec", auditDayLabel(at(LocalDate.of(2026, 12, 20), 9, 0), today, zone))
        assertEquals("20 Dec 2025",
            auditDayLabel(at(LocalDate.of(2025, 12, 20), 9, 0), today, zone))
        assertEquals("10:18 PM", auditClock(at(today, 22, 18), zone))
        assertEquals("12:05 AM", auditClock(at(today, 0, 5), zone))
        assertEquals("12:05 PM", auditClock(at(today, 12, 5), zone))
    }

    @Test fun entryDateDropsCurrentYear() {
        val today = LocalDate.of(2026, 12, 25)
        assertEquals("24 Dec", entryDateLabel("2026-12-24", today))
        assertEquals("24 Dec 2025", entryDateLabel("2025-12-24", today))
        assertEquals("Rs 1,000,000", fmt(100_000_000L))
        assertEquals("Rs 150.50", fmt(15_050L))
        assertEquals("Opening balance", entryListTitle(EntryType.OPENING_PAYABLE))
    }

    @Test fun groupsKeepNewestFirst() {
        val s = stateWithIslam()
        val today = LocalDate.of(2026, 12, 25)
        val old = event("e11", "entry", "p1", at(today.minusDays(1), 22, 18),
            JSONObject().put("entryType", "PAYMENT").put("amount", 100L))
        val new = event("e12", "entry", "p1", at(today, 9, 0),
            JSONObject().put("entryType", "PURCHASE").put("amount", 200L))
        val groups = auditGroups(auditRows(listOf(old, new), s), today, zone)
        assertEquals(listOf("Today", "Yesterday"), groups.map { it.first })
    }
}
