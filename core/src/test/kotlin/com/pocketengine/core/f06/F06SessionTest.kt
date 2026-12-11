package com.pocketengine.core.f06

import com.pocketengine.core.DomainException
import com.pocketengine.core.Engine
import com.pocketengine.core.db.JvmSqliteDatabase
import com.pocketengine.core.db.Seed
import com.pocketengine.core.db.insert
import com.pocketengine.core.db.queryLong
import com.pocketengine.core.util.Time
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class F06SessionTest {

    private val db = JvmSqliteDatabase.seeded()
    private val engine = Engine(db)
    private val sessions = engine.sessions
    private val orders = engine.sessionOrders
    private val close = engine.sessionClose
    private val hub = engine.hub
    private val report = engine.sessionReport
    private val today = Time.today()

    private fun source(name: String, amount: Long): String =
        engine.sources.createSource(name, "cash", amount, false).id

    private fun totalCash(): Long =
        db.query("SELECT id FROM money_sources WHERE is_archived = 0")
            .sumOf { engine.balance.physical(it.string("id")) }

    @Test
    fun `TC-F06-01 starting a session always includes SPF`() {
        val cash = source("Tiền mặt ca", 200_000L)
        val session = sessions.startSession(listOf(cash))
        assertEquals("active", session.status)
        val rows = sessions.sessionSources(session.id)
        assertEquals(2, rows.size)
        assertTrue(rows.any { it.sourceId == Seed.SPF_ID })
        assertEquals(200_000L, rows.first { it.sourceId == cash }.openingBalance)
    }

    @Test
    fun `TC-F06-02 second active session is blocked by service and DB`() {
        val cash = source("Tiền mặt 2 ca", 100_000L)
        sessions.startSession(listOf(cash))
        assertThrows(DomainException::class.java) { sessions.startSession(listOf(cash)) }
        val dbFailure = runCatching {
            db.insert(
                "work_sessions",
                linkedMapOf(
                    "id" to "ses_dup",
                    "started_at" to Time.nowIso(),
                    "status" to "active",
                    "hub_status" to "none",
                    "created_at" to Time.nowIso()
                )
            )
        }
        assertTrue(dbFailure.isFailure)
    }

    @Test
    fun `TC-F06-03 adding a source mid session snapshots its balance`() {
        val cash = source("Tiền mặt 3 ca", 100_000L)
        val bank = source("Ngân hàng A", 300_000L)
        val session = sessions.startSession(listOf(cash))
        sessions.addSessionSource(session.id, bank)
        val row = sessions.sessionSources(session.id).first { it.sourceId == bank }
        assertEquals(300_000L, row.openingBalance)
        assertEquals(3, sessions.sessionSources(session.id).size)
    }

    @Test
    fun `TC-F06-04 during-session expense shows in the live table`() {
        val cash = source("Tiền mặt 4 ca", 200_000L)
        val session = sessions.startSession(listOf(cash))
        orders.addDuringSessionEntry(
            sessionId = session.id,
            kind = "expense",
            name = "Đổ xăng",
            amount = 50_000L,
            sourceId = cash,
            businessDay = today,
            isVehicleCost = true
        )
        assertEquals(150_000L, engine.balance.physical(cash))
        val proof = sessions.liveProof(session.id).first { it.sourceId == cash }
        assertEquals(150_000L, proof.appBalance)
        assertEquals(200_000L, proof.openingBalance)
    }

    @Test
    fun `TC-F06-05 forgotten expense is added before closing`() {
        val cash = source("Tiền mặt 5 ca", 200_000L)
        val session = sessions.startSession(listOf(cash))
        orders.addDuringSessionEntry(session.id, "expense", "Gửi xe", 35_000L, cash, businessDay = today)
        val proof = sessions.liveProof(session.id).first { it.sourceId == cash }
        assertEquals(165_000L, proof.appBalance)
        val result = close.closeSession(session.id, mapOf(cash to 165_000L))
        assertEquals(0L, result.realizedIncome)
    }

    @Test
    fun `TC-F06-06 closing with more cash counts the delta once`() {
        val cash = source("Tiền mặt 6 ca", 500_000L)
        val session = sessions.startSession(listOf(cash))
        val result = close.closeSession(session.id, mapOf(cash to 650_000L))
        assertEquals(650_000L, engine.balance.physical(cash))
        assertEquals(150_000L, result.realizedIncome)
        val postings = db.query(
            "SELECT * FROM ledger_postings WHERE reason = 'session_settlement' AND ref_id = ?",
            listOf(session.id)
        )
        assertEquals(1, postings.size)
        assertEquals(150_000L, postings.first().long("delta"))
        assertEquals("completed", sessions.require(session.id).status)
    }

    @Test
    fun `TC-F06-07 part time expectations do not double count`() {
        val cash = source("Tiền mặt 7 ca", 500_000L)
        val session = sessions.startSession(listOf(cash))
        repeat(3) { index ->
            orders.addSessionOrder(session.id, "parttime", 30_000L, "Đơn ${index + 1}")
        }
        val before = totalCash()
        val result = close.closeSession(session.id, mapOf(cash to 600_000L))
        assertEquals(100_000L, result.realizedIncome)
        assertEquals(90_000L, result.parttimeExpected)
        assertEquals(10_000L, result.parttimeVariance)
        assertEquals(before + 100_000L, totalCash())
    }

    @Test
    fun `TC-F06-08 hub pending is reported but not paid`() {
        val cash = source("Tiền mặt 8 ca", 500_000L)
        val session = sessions.startSession(listOf(cash))
        orders.addSessionOrder(session.id, "hub", 35_000L, "Hub 1")
        orders.addSessionOrder(session.id, "hub", 35_000L, "Hub 2")
        val before = totalCash()
        val result = close.closeSession(session.id, mapOf(cash to 600_000L))
        assertEquals(70_000L, result.hubPending)
        assertEquals(170_000L, result.totalEstimated)
        assertEquals(before + 100_000L, totalCash())
        val stored = sessions.require(session.id)
        assertEquals("pending", stored.hubStatus)
        assertEquals(70_000L, stored.hubExpectedAmount)
    }

    @Test
    fun `TC-F06-09 confirming hub adds money once and is blocked during a session`() {
        val cash = source("Tiền mặt 9 ca", 500_000L)
        val session = sessions.startSession(listOf(cash))
        orders.addSessionOrder(session.id, "hub", 70_000L, "Hub")
        close.closeSession(session.id, mapOf(cash to 600_000L))
        val spfBefore = engine.balance.physical(Seed.SPF_ID)

        hub.confirmHub(session.id, 75_000L)
        assertEquals(spfBefore + 75_000L, engine.balance.physical(Seed.SPF_ID))
        assertEquals("confirmed", sessions.require(session.id).hubStatus)
        val entry = hub.hubEntry(session.id)!!
        assertEquals("hub_payout", entry.incomeType)
        assertEquals(today, entry.businessDay)

        val other = source("Tiền mặt 9b", 0L)
        sessions.startSession(listOf(other))
        assertThrows(DomainException::class.java) { hub.confirmHub(session.id, 80_000L) }
    }

    @Test
    fun `TC-F06-10 cancel hub soft deletes the entry`() {
        val cash = source("Tiền mặt 10 ca", 500_000L)
        val session = sessions.startSession(listOf(cash))
        orders.addSessionOrder(session.id, "hub", 70_000L, "Hub")
        close.closeSession(session.id, mapOf(cash to 600_000L))
        val spfBefore = engine.balance.physical(Seed.SPF_ID)
        hub.confirmHub(session.id, 75_000L)
        hub.cancelHub(session.id)
        assertEquals(spfBefore, engine.balance.physical(Seed.SPF_ID))
        val stored = sessions.require(session.id)
        assertEquals("cancelled", stored.hubStatus)
        assertNull(stored.hubIncomeEntryId)
        val trashed = db.query("SELECT * FROM entries WHERE deleted_at IS NOT NULL")
        assertEquals(1, trashed.size)
    }

    @Test
    fun `TC-F06-11 resettle writes one reconcile posting`() {
        val cash = source("Tiền mặt 11 ca", 500_000L)
        val session = sessions.startSession(listOf(cash))
        close.closeSession(session.id, mapOf(cash to 600_000L))
        assertEquals(100_000L, report.sessionRealized(session.id))

        close.resettleSession(session.id, mapOf(cash to 540_000L))
        assertEquals(540_000L, engine.balance.physical(cash))
        assertEquals(40_000L, report.sessionRealized(session.id))
        val reconcile = db.query(
            "SELECT * FROM ledger_postings WHERE reason = 'reconcile' AND ref_id = ?",
            listOf(session.id)
        )
        assertEquals(1, reconcile.size)
        assertEquals(-60_000L, reconcile.first().long("delta"))

        val other = source("Tiền mặt 11b", 0L)
        sessions.startSession(listOf(other))
        assertThrows(DomainException::class.java) {
            close.resettleSession(session.id, mapOf(cash to 500_000L))
        }
    }

    @Test
    fun `TC-F06-12 session across midnight belongs to the start day`() {
        val cash = source("Tiền mặt 12 ca", 500_000L)
        val session = sessions.startSession(listOf(cash), startTime = "2026-03-10T23:30:00+07:00")
        close.closeSession(session.id, mapOf(cash to 620_000L), now = "2026-03-11T01:00:00+07:00")
        val posting = db.query(
            "SELECT * FROM ledger_postings WHERE reason = 'session_settlement' AND ref_id = ?",
            listOf(session.id)
        ).first()
        assertEquals("2026-03-10", posting.string("business_day"))
        assertEquals(120_000L, report.netIncome("2026-03-10", "2026-03-10"))
        assertEquals(0L, report.netIncome("2026-03-11", "2026-03-11"))
    }

    @Test
    fun `TC-F06-13 cancel works only for an empty session`() {
        val cash = source("Tiền mặt 13 ca", 100_000L)
        val session = sessions.startSession(listOf(cash))
        sessions.cancelActiveSession(session.id, "mở nhầm")
        assertEquals("cancelled", sessions.require(session.id).status)
        assertNull(sessions.active())

        val cash2 = source("Tiền mặt 13b", 100_000L)
        val session2 = sessions.startSession(listOf(cash2))
        orders.addSessionOrder(session2.id, "parttime", 20_000L)
        assertThrows(DomainException::class.java) { sessions.cancelActiveSession(session2.id) }
    }

    @Test
    fun `orders never move money on their own`() {
        val cash = source("Tiền mặt 14 ca", 100_000L)
        val session = sessions.startSession(listOf(cash))
        orders.addSessionOrder(session.id, "parttime", 40_000L)
        assertEquals(100_000L, engine.balance.physical(cash))
        assertEquals(0L, engine.reports.todayTotals(today).totalIncome)
        assertNotNull(sessions.liveProof(session.id))
    }

    @Test
    fun `spf gross income adds vehicle cost back once`() {
        val cash = source("Tiền mặt 15 ca", 500_000L)
        val session = sessions.startSession(listOf(cash))
        orders.addDuringSessionEntry(session.id, "expense", "Xăng", 50_000L, cash, businessDay = today, isVehicleCost = true)
        close.closeSession(session.id, mapOf(cash to 550_000L))
        val summary = report.sessionSummary(session.id)
        assertEquals(100_000L, summary.realizedIncome)
        val spf = report.report(today, today)
        assertEquals(100_000L, spf.netIncome)
        assertEquals(150_000L, spf.grossIncome)
        assertEquals(50_000L, spf.vehicleCost)
    }
}
