package com.pocketengine.core.f05

import com.pocketengine.core.DomainException
import com.pocketengine.core.Engine
import com.pocketengine.core.db.JvmSqliteDatabase
import com.pocketengine.core.db.queryLong
import com.pocketengine.core.util.Time
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class F05DebtTest {

    private val db = JvmSqliteDatabase.seeded()
    private val engine = Engine(db)
    private val debts = DebtService(db, engine.guard, engine.entries, engine.audit)
    private val payments = DebtPayment(db, debts.repository, engine.entries, engine.audit)
    private val settlement = DebtSettlement(db, debts.repository, engine.entries, engine.balance, engine.audit)
    private val query = DebtQuery(db)
    private val today = Time.today()

    private fun source(name: String, amount: Long): String =
        engine.sources.createSource(name, "cash", amount, false).id

    private fun person(name: String) = debts.createCounterparty(name)

    private fun netWorth(): Long = query.netWorth()

    @Test
    fun `TC-F05-01 lending with a source keeps net worth`() {
        val cash = source("Ví cho vay", 1_000_000L)
        val before = netWorth()
        val an = person("An")
        debts.createDebt("receivable", an.id, 300_000L, today, sourceId = cash)
        assertEquals(700_000L, engine.balance.physical(cash))
        assertEquals(300_000L, query.totals().receivable)
        assertEquals(before, netWorth())
    }

    @Test
    fun `TC-F05-02 payable without source does not touch balances`() {
        val cash = source("Ví yên", 500_000L)
        val binh = person("Bình")
        val debt = debts.createDebt("payable", binh.id, 500_000L, today)
        assertEquals(500_000L, engine.balance.physical(cash))
        assertEquals(500_000L, debt.remainingAmount)
        assertEquals(500_000L, query.totals().payable)
    }

    @Test
    fun `TC-F05-03 split bill charges only my own share`() {
        val bank = source("Ngân hàng A", 1_000_000L)
        val an = person("An")
        val binh = person("Bình")
        val before = netWorth()
        debts.splitBill(
            totalAmount = 500_000L,
            ownShare = 100_000L,
            sourceId = bank,
            debtors = listOf(BillDebtor(an.id, 200_000L), BillDebtor(binh.id, 200_000L)),
            tagId = engine.tags.defaultTagId("expense"),
            businessDay = today
        )
        assertEquals(500_000L, engine.balance.physical(bank))
        assertEquals(100_000L, engine.reports.todayTotals(today).totalExpense)
        assertEquals(400_000L, query.totals().receivable)
        // Only my own share leaves net worth: the rest becomes a receivable.
        assertEquals(before - 100_000L, netWorth())
    }

    @Test
    fun `TC-F05-04 non-cash payable adds expense and payable only`() {
        val cash = source("Ví mua thiếu", 300_000L)
        val chi = person("Chi")
        debts.createNonCashPayable(50_000L, chi.id, today, engine.tags.defaultTagId("expense"))
        assertEquals(300_000L, engine.balance.physical(cash))
        assertEquals(50_000L, engine.reports.todayTotals(today).totalExpense)
        assertEquals(50_000L, query.totals().payable)
    }

    @Test
    fun `TC-F05-05 recording payment adds money and rejects overpay`() {
        val cash = source("Ví thu nợ", 0L)
        val an = person("An")
        val debt = debts.createDebt("receivable", an.id, 300_000L, today)
        payments.recordDebtPayment(debt.id, 100_000L, cash, today)
        assertEquals(100_000L, engine.balance.physical(cash))
        assertEquals(200_000L, debts.repository.require(debt.id).remainingAmount)
        val entries = db.query("SELECT * FROM entries WHERE debt_movement_id IS NOT NULL")
        assertEquals(1, entries.size)
        assertEquals("debt_payment", entries.first().string("income_type"))
        assertThrows(DomainException::class.java) {
            payments.recordDebtPayment(debt.id, 250_000L, cash, today)
        }
    }

    @Test
    fun `TC-F05-06 paying the rest settles the debt`() {
        val cash = source("Ví tất toán", 0L)
        val an = person("An")
        val debt = debts.createDebt("receivable", an.id, 50_000L, today)
        payments.recordDebtPayment(debt.id, 50_000L, cash, today)
        assertEquals("settled", debts.repository.require(debt.id).status)
        assertThrows(DomainException::class.java) {
            payments.recordDebtPayment(debt.id, 1L, cash, today)
        }
    }

    @Test
    fun `TC-F05-07 payment from an empty source rolls back`() {
        val borrowed = source("Ví vay", 0L)
        val empty = source("Ví rỗng", 0L)
        val binh = person("Bình")
        val debt = debts.createDebt("payable", binh.id, 500_000L, today, sourceId = borrowed)
        assertEquals(500_000L, engine.balance.physical(borrowed))
        assertThrows(DomainException::class.java) {
            payments.recordDebtPayment(debt.id, 200_000L, empty, today)
        }
        assertEquals(0L, engine.balance.physical(empty))
        assertEquals(500_000L, debts.repository.require(debt.id).remainingAmount)
        assertEquals(0L, db.queryLong("SELECT COUNT(*) AS c FROM debt_movements WHERE kind = 'payment'"))
        assertEquals(0L, db.queryLong("SELECT COUNT(*) AS c FROM entries WHERE kind = 'expense'"))
    }

    @Test
    fun `TC-F05-08 cancel restores money and split debts cannot be cancelled`() {
        val cash = source("Ví hủy", 700_000L)
        val an = person("An")
        val debt = debts.createDebt("receivable", an.id, 200_000L, today, sourceId = cash)
        assertEquals(500_000L, engine.balance.physical(cash))
        settlement.cancelDebt(debt.id, "ghi nhầm")
        assertEquals(700_000L, engine.balance.physical(cash))
        assertEquals("cancelled", debts.repository.require(debt.id).status)

        val bank = source("Ngân hàng B", 1_000_000L)
        val binh = person("Bình")
        val splitDebt = debts.splitBill(
            200_000L, 0L, bank, listOf(BillDebtor(binh.id, 200_000L)),
            engine.tags.defaultTagId("expense"), today
        ).first()
        assertThrows(DomainException::class.java) { settlement.cancelDebt(splitDebt.id) }
    }

    @Test
    fun `TC-F05-09 offset reduces both sides without cash`() {
        val an = person("An")
        debts.createDebt("receivable", an.id, 150_000L, today)
        debts.createDebt("payable", an.id, 60_000L, today)
        val before = netWorth()
        settlement.offsetDebts(an.id, 60_000L, today)
        val totals = query.totals()
        assertEquals(90_000L, totals.receivable)
        assertEquals(0L, totals.payable)
        assertEquals(before, netWorth())
        val offsets = db.query(
            "SELECT offset_group_id, COUNT(*) AS c FROM debt_movements WHERE kind = 'offset' GROUP BY offset_group_id"
        )
        assertEquals(1, offsets.size)
        assertEquals(2L, offsets.first().long("c"))
    }

    @Test
    fun `TC-F05-10 write off hits income and expense correctly`() {
        val an = person("An")
        val receivable = debts.createDebt("receivable", an.id, 90_000L, today)
        payments.recordDebtPayment(
            receivable.id, 85_000L,
            engine.sources.createSource("Ví 1", "cash", 0L, false).id, today
        )
        val beforeExpense = engine.reports.todayTotals(today).totalExpense
        settlement.writeOffDebt(receivable.id, 5_000L, today)
        assertEquals(beforeExpense + 5_000L, engine.reports.todayTotals(today).totalExpense)
        assertEquals(0L, query.totals().receivable)
        assertEquals("settled", debts.repository.require(receivable.id).status)

        val binh = person("Bình")
        val payable = debts.createDebt("payable", binh.id, 20_000L, today)
        val beforeIncome = engine.reports.todayTotals(today).totalIncome
        settlement.writeOffDebt(payable.id, 20_000L, today)
        assertEquals(beforeIncome + 20_000L, engine.reports.todayTotals(today).totalIncome)
        assertEquals(0L, query.totals().payable)
    }

    @Test
    fun `TC-F05-11 net by person and overdue filter`() {
        val an = person("An")
        debts.createDebt("receivable", an.id, 200_000L, "2026-01-01", dueDate = "2026-01-10")
        debts.createDebt("receivable", an.id, 100_000L, "2026-02-01")
        debts.createDebt("payable", an.id, 50_000L, "2026-02-02", dueDate = "2026-12-31")
        val balance = query.byCounterparty(an.id)!!
        assertEquals(250_000L, balance.net)
        assertTrue(balance.label.contains("còn nợ ròng"))
        val overdue = query.overdue("2026-03-01")
        assertEquals(1, overdue.size)
        assertEquals(200_000L, overdue.first().remainingAmount)
    }

    @Test
    fun `TC-F05-12 debt payment entry is locked in F03 and correctable in F05`() {
        val cash = source("Ví sửa nợ", 0L)
        val an = person("An")
        val debt = debts.createDebt("receivable", an.id, 300_000L, today)
        payments.recordDebtPayment(debt.id, 100_000L, cash, today)
        val entry = engine.entries.recent(1).first()
        assertThrows(DomainException::class.java) {
            engine.entries.updateEntry(entry.id, "income", "Đổi", 120_000L, cash, businessDay = today)
        }
        assertThrows(DomainException::class.java) { engine.entries.moveEntryToTrash(entry.id) }

        val movement = db.query("SELECT * FROM debt_movements WHERE kind = 'payment'").first()
        payments.correctDebtPayment(movement.string("id"), 150_000L, cash, today)
        assertEquals(150_000L, engine.balance.physical(cash))
        assertEquals(150_000L, debts.repository.require(debt.id).remainingAmount)
        val active = db.query("SELECT * FROM entries WHERE deleted_at IS NULL AND debt_movement_id IS NOT NULL")
        assertEquals(1, active.size)
        assertEquals(150_000L, active.first().long("amount"))
    }

    @Test
    fun `remaining always matches the formula`() {
        val cash = source("Ví công thức", 2_000_000L)
        val an = person("An")
        val debt = debts.createDebt("receivable", an.id, 500_000L, today, sourceId = cash)
        payments.recordDebtPayment(debt.id, 100_000L, cash, today)
        payments.recordDebtPayment(debt.id, 50_000L, cash, today)
        assertEquals(350_000L, debts.repository.computedRemaining(debt.id))
        assertEquals(350_000L, debts.repository.require(debt.id).remainingAmount)
    }
}
