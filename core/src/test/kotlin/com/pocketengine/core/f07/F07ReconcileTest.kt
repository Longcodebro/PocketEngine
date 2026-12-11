package com.pocketengine.core.f07

import com.pocketengine.core.DomainException
import com.pocketengine.core.Engine
import com.pocketengine.core.db.JvmSqliteDatabase
import com.pocketengine.core.db.Seed
import com.pocketengine.core.db.queryLong
import com.pocketengine.core.util.Time
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class F07ReconcileTest {

    private val db = JvmSqliteDatabase.seeded()
    private val engine = Engine(db)
    private val reconcile = engine.reconcile
    private val history = engine.reconcileHistory
    private val today = Time.today()

    private fun source(amount: Long): String =
        engine.sources.createSource("Ví ${System.nanoTime()}", "cash", amount, false).id

    @Test
    fun `TC-F07-01 reconcile up does not create income`() {
        val source = source(1_000_000L)
        val before = engine.reports.todayTotals(today)
        reconcile.reconcileBalance(source, 1_200_000L, "kiểm tiền")
        assertEquals(1_200_000L, engine.balance.physical(source))
        val after = engine.reports.todayTotals(today)
        assertEquals(before.totalIncome, after.totalIncome)
        assertEquals(before.totalExpense, after.totalExpense)
    }

    @Test
    fun `TC-F07-02 same balance is rejected`() {
        val source = source(1_000_000L)
        assertThrows(DomainException::class.java) { reconcile.reconcileBalance(source, 1_000_000L) }
        assertEquals(0L, db.queryLong("SELECT COUNT(*) AS c FROM balance_adjustments"))
    }

    @Test
    fun `TC-F07-03 negative balance is rejected when not allowed`() {
        val source = source(1_000_000L)
        assertThrows(DomainException::class.java) { reconcile.reconcileBalance(source, -1L) }
        assertEquals(1_000_000L, engine.balance.physical(source))
    }

    @Test
    fun `TC-F07-04 negative balance allowed for SPF`() {
        reconcile.reconcileBalance(Seed.SPF_ID, -50_000L)
        assertEquals(-50_000L, engine.balance.physical(Seed.SPF_ID))
        val postings = db.query("SELECT * FROM ledger_postings WHERE source_id = ? AND reason = 'reconcile'", listOf(Seed.SPF_ID))
        assertEquals(1, postings.size)
        assertEquals(-50_000L, postings.first().long("delta"))
    }

    @Test
    fun `TC-F07-05 history keeps order and chain`() {
        val source = source(100_000L)
        reconcile.reconcileBalance(source, 150_000L)
        reconcile.reconcileBalance(source, 130_000L)
        reconcile.reconcileBalance(source, 200_000L)
        val rows = history.ofSource(source)
        assertEquals(3, rows.size)
        assertEquals(200_000L, rows[0].actualBalance)
        assertEquals(130_000L, rows[0].previousBalance)
        assertEquals(130_000L, rows[1].actualBalance)
        assertEquals(150_000L, rows[1].previousBalance)
        assertEquals(150_000L, rows[2].actualBalance)
        assertEquals(100_000L, rows[2].previousBalance)
    }

    @Test
    fun `TC-F07-06 archived source cannot be reconciled`() {
        val source = source(0L)
        engine.sources.archiveSource(source)
        assertThrows(DomainException::class.java) { reconcile.reconcileBalance(source, 10_000L) }
    }

    @Test
    fun `TC-F07-07 cannot go below locked fund money`() {
        val source = source(500_000L)
        val fund = engine.funds.createFund("Quỹ lớp", source)
        engine.funds.earmark(fund.id, 400_000L, today)
        assertThrows(DomainException::class.java) { reconcile.reconcileBalance(source, 300_000L) }
        assertEquals(500_000L, engine.balance.physical(source))
    }

    @Test
    fun `TC-F07-08 reconcile never appears as income in reports`() {
        val source = source(500_000L)
        reconcile.reconcileBalance(source, 700_000L)
        val report = engine.search.search(
            com.pocketengine.core.f08.SearchFilters(query = "", fromDay = today, toDay = today)
        )
        assertEquals(0L, report.summary.totalIncome)
        assertEquals(0, report.hits.count { it.recordType == "income" })
        assertEquals(1, report.hits.count { it.recordType == "reconcile" })
    }
}
