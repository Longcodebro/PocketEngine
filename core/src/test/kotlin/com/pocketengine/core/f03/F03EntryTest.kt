package com.pocketengine.core.f03

import com.pocketengine.core.DomainException
import com.pocketengine.core.Engine
import com.pocketengine.core.db.JvmSqliteDatabase
import com.pocketengine.core.db.Seed
import com.pocketengine.core.db.SettingsStore
import com.pocketengine.core.db.insert
import com.pocketengine.core.db.queryLong
import com.pocketengine.core.util.Amounts
import com.pocketengine.core.util.Time
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class F03EntryTest {

    private val db = JvmSqliteDatabase.seeded()
    private val engine = Engine(db)
    private val entries = engine.entries
    private val reports = engine.reports
    private val sources = engine.sources
    private val today = Time.today()

    private fun newSource(name: String, amount: Long): String =
        sources.createSource(name, "cash", amount, false).id

    @Test
    fun `TC-F03-01 expense reduces balance and counts once`() {
        val source = newSource("Ví chi", 1_000_000L)
        entries.addEntry("expense", "Ăn trưa", 200_000L, source, businessDay = today)
        assertEquals(800_000L, engine.balance.physical(source))
        val totals = reports.todayTotals(today)
        assertEquals(200_000L, totals.totalExpense)
        assertEquals(0L, totals.totalIncome)
        assertEquals(
            1L,
            db.queryLong(
                "SELECT COUNT(*) AS c FROM audit_events WHERE action = 'create' AND entity_type = 'entry'"
            )
        )
    }

    @Test
    fun `TC-F03-02 income increases balance`() {
        val source = newSource("Ví thu", 1_000_000L)
        entries.addEntry("income", "Lương", 300_000L, source, businessDay = today)
        assertEquals(1_300_000L, engine.balance.physical(source))
        assertEquals(300_000L, reports.todayTotals(today).totalIncome)
    }

    @Test
    fun `TC-F03-03 transfer does not change totals`() {
        val from = newSource("Tiền mặt A", 1_000_000L)
        val to = newSource("Ngân hàng B", 0L)
        entries.addEntry("transfer", "Nạp bank", 400_000L, from, destinationSourceId = to, businessDay = today)
        assertEquals(600_000L, engine.balance.physical(from))
        assertEquals(400_000L, engine.balance.physical(to))
        val totals = reports.todayTotals(today)
        assertEquals(0L, totals.totalIncome)
        assertEquals(0L, totals.totalExpense)
    }

    @Test
    fun `TC-F03-04 expense beyond balance is blocked`() {
        val source = newSource("Ví ít tiền", 100_000L)
        assertThrows(DomainException::class.java) {
            entries.addEntry("expense", "Mua đồ", 150_000L, source, businessDay = today)
        }
        assertEquals(0L, db.queryLong("SELECT COUNT(*) AS c FROM entries"))
        assertEquals(1L, db.queryLong("SELECT COUNT(*) AS c FROM ledger_postings"))
    }

    @Test
    fun `TC-F03-05 locked fund money is protected`() {
        val source = newSource("Ví quỹ", 1_000_000L)
        val fund = engine.funds.createFund("Quỹ lớp", source)
        engine.funds.earmark(fund.id, 900_000L, today)
        assertThrows(DomainException::class.java) {
            entries.addEntry("expense", "Mua sắm", 200_000L, source, businessDay = today)
        }
        engine.settings.setBool(SettingsStore.ALLOW_SPEND_LOCKED_FUNDS, true)
        entries.addEntry("expense", "Mua sắm", 200_000L, source, businessDay = today)
        assertEquals(900_000L, engine.balance.lockedFund(source))
        assertEquals(-100_000L, engine.balance.personalSpendable(source))
    }

    @Test
    fun `TC-F03-06 transfer to the same source is blocked`() {
        val source = newSource("Ví trùng", 500_000L)
        assertThrows(DomainException::class.java) {
            entries.addEntry("transfer", "Tự chuyển", 100_000L, source, destinationSourceId = source, businessDay = today)
        }
        assertEquals(0L, db.queryLong("SELECT COUNT(*) AS c FROM entries"))
    }

    @Test
    fun `TC-F03-07 zero negative and fractional amounts are rejected`() {
        val source = newSource("Ví số tiền", 500_000L)
        assertThrows(DomainException::class.java) {
            entries.addEntry("expense", "Không tiền", 0L, source, businessDay = today)
        }
        assertThrows(DomainException::class.java) {
            entries.addEntry("expense", "Âm", -5_000L, source, businessDay = today)
        }
        assertThrows(DomainException::class.java) { Amounts.parse("12,5") }
        assertEquals(12_500L, Amounts.parse("12.500"))
    }

    @Test
    fun `TC-F03-08 editing an old entry appends reversal and new posting`() {
        val source = newSource("Ví sửa", 1_000_000L)
        val entry = entries.addEntry("expense", "Đi chợ", 200_000L, source, businessDay = "2026-11-10")
        entries.updateEntry(
            entry.id, "expense", "Đi chợ", 250_000L, source, businessDay = "2026-11-10"
        )
        assertEquals(750_000L, engine.balance.physical(source))
        val kinds = db.query(
            "SELECT reason, COUNT(*) AS c FROM ledger_postings WHERE entry_id = ? GROUP BY reason",
            listOf(entry.id)
        ).associate { it.string("reason") to it.long("c") }
        assertEquals(1L, kinds["entry_reversal"])
        assertEquals(2L, kinds["entry"])
        val audit = db.query(
            "SELECT * FROM audit_events WHERE action = 'update' AND entity_id = ?", listOf(entry.id)
        ).first()
        assertEquals(200_000L, audit.long("amount_before"))
        assertEquals(250_000L, audit.long("amount_after"))
        assertEquals("2026-11-10", entries.find(entry.id)!!.businessDay)
    }

    @Test
    fun `TC-F03-09 restore returns balance and second delete is blocked`() {
        val source = newSource("Ví xóa", 1_000_000L)
        val entry = entries.addEntry("expense", "Nhầm", 100_000L, source, businessDay = today)
        entries.moveEntryToTrash(entry.id)
        assertEquals(1_000_000L, engine.balance.physical(source))
        assertThrows(DomainException::class.java) { entries.moveEntryToTrash(entry.id) }
        entries.restoreEntry(entry.id)
        assertEquals(900_000L, engine.balance.physical(source))
        val postings = db.query("SELECT * FROM ledger_postings WHERE entry_id = ?", listOf(entry.id))
        assertEquals(3, postings.size)
        assertEquals(100_000L, reports.todayTotals(today).totalExpense)
    }

    @Test
    fun `TC-F03-10 session entries cannot be edited from F03`() {
        val source = newSource("Ví phiên", 500_000L)
        db.transaction {
            db.insert(
                "work_sessions",
                linkedMapOf(
                    "id" to "ses_x",
                    "started_at" to Time.nowIso(),
                    "status" to "completed",
                    "hub_status" to "none",
                    "created_at" to Time.nowIso()
                )
            )
        }
        val entry = entries.addEntry(
            "income", "Tiền ca Hub", 100_000L, source, businessDay = today,
            incomeType = "hub_payout", sessionId = "ses_x"
        )
        assertThrows(DomainException::class.java) {
            entries.updateEntry(entry.id, "income", "Tiền ca Hub", 120_000L, source, businessDay = today)
        }
        assertThrows(DomainException::class.java) { entries.moveEntryToTrash(entry.id) }
    }

    @Test
    fun `TC-F03-11 during-session entry moves money immediately and stays editable`() {
        val source = newSource("Ví trong phiên", 500_000L)
        db.transaction {
            db.insert(
                "work_sessions",
                linkedMapOf(
                    "id" to "ses_active",
                    "started_at" to Time.nowIso(),
                    "status" to "active",
                    "hub_status" to "none",
                    "created_at" to Time.nowIso()
                )
            )
            db.insert(
                "session_sources",
                linkedMapOf(
                    "session_id" to "ses_active",
                    "source_id" to source,
                    "opening_balance" to 500_000L
                )
            )
        }
        val entry = entries.addDuringSessionEntry(
            sessionId = "ses_active",
            kind = "expense",
            name = "Đổ xăng",
            amount = 50_000L,
            sourceId = source,
            businessDay = today,
            isVehicleCost = true
        )
        assertEquals(450_000L, engine.balance.physical(source))
        assertNotNull(entries.find(entry.id))
        entries.updateEntry(entry.id, "expense", "Đổ xăng", 60_000L, source, businessDay = today, isVehicleCost = true)
        assertEquals(440_000L, engine.balance.physical(source))
    }

    @Test
    fun `future business day is rejected`() {
        val source = newSource("Ví tương lai", 500_000L)
        val future = Time.todayDate().plusDays(1).toString()
        assertThrows(DomainException::class.java) {
            entries.addEntry("expense", "Mai", 10_000L, source, businessDay = future)
        }
    }

    @Test
    fun `report totals exclude transfers and principal`() {
        val source = newSource("Ví báo cáo", 1_000_000L)
        entries.addEntry("income", "Thu", 300_000L, source, businessDay = today)
        entries.addEntry("expense", "Chi", 200_000L, source, businessDay = today)
        entries.addEntry("transfer", "Chuyển", 100_000L, source, destinationSourceId = Seed.SPF_ID, businessDay = today)
        val totals = reports.todayTotals(today)
        assertEquals(300_000L, totals.totalIncome)
        assertEquals(200_000L, totals.totalExpense)
        assertEquals(100_000L, totals.net)
        assertTrue(totals.count >= 3L)
    }

    @Test
    fun `sum by day groups entries`() {
        val source = newSource("Ví nhóm ngày", 1_000_000L)
        entries.addEntry("expense", "Ngày 1", 10_000L, source, businessDay = "2026-11-01")
        entries.addEntry("expense", "Ngày 1b", 5_000L, source, businessDay = "2026-11-01")
        entries.addEntry("expense", "Ngày 2", 7_000L, source, businessDay = "2026-11-02")
        val days = reports.sumByDay("expense", "2026-11-01", "2026-11-30")
        assertEquals(2, days.size)
        assertEquals(15_000L, days[0].total)
        assertEquals(7_000L, days[1].total)
    }
}
