package com.pocketengine.core.f02

import com.pocketengine.core.DomainException
import com.pocketengine.core.db.AuditLog
import com.pocketengine.core.db.JvmSqliteDatabase
import com.pocketengine.core.db.Seed
import com.pocketengine.core.db.queryLong
import com.pocketengine.core.f01.BalanceQuery
import com.pocketengine.core.f01.SourceService
import com.pocketengine.core.util.Time
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class F02FundTest {

    private val db = JvmSqliteDatabase.seeded()
    private val fundsRepo = FundRepository(db)
    private val balance = BalanceQuery(db, fundsRepo)
    private val audit = AuditLog(db)
    private val sources = SourceService(db, balance, fundsRepo, audit)
    private val funds = FundService(db, balance, fundsRepo, audit)
    private val today = Time.today()

    @Test
    fun `TC-F02-01 create empty fund`() {
        val total = balance.totalPersonalCash()
        val fund = funds.createFund("Quỹ lớp", Seed.CASH_ID)
        assertEquals(0L, funds.fundBalance(fund.id))
        assertEquals(0L, db.queryLong("SELECT COUNT(*) AS c FROM ledger_postings"))
        assertEquals(total, balance.totalPersonalCash())
    }

    @Test
    fun `TC-F02-02 fund in from outside`() {
        val fund = funds.createFund("Quỹ lớp", Seed.CASH_ID)
        funds.fundIn(fund.id, 500_000L, today)
        assertEquals(500_000L, balance.physical(Seed.CASH_ID))
        assertEquals(500_000L, funds.fundBalance(fund.id))
        assertEquals(0L, balance.personalSpendable(Seed.CASH_ID))
        assertEquals(0L, db.queryLong("SELECT COUNT(*) AS c FROM entries"))
    }

    @Test
    fun `TC-F02-03 fund out cannot exceed fund balance`() {
        val fund = funds.createFund("Quỹ lớp", Seed.CASH_ID)
        funds.fundIn(fund.id, 500_000L, today)
        funds.fundOut(fund.id, 200_000L, today)
        assertEquals(300_000L, balance.physical(Seed.CASH_ID))
        assertEquals(300_000L, funds.fundBalance(fund.id))
        assertThrows(DomainException::class.java) {
            funds.fundOut(fund.id, 400_000L, today)
        }
    }

    @Test
    fun `TC-F02-04 earmark does not move physical money`() {
        val source = sources.createSource("Ví", "ewallet", 1_000_000L, false)
        val fund = funds.createFund("Quỹ lớp", source.id)
        val postingsBefore = db.queryLong("SELECT COUNT(*) AS c FROM ledger_postings")
        funds.earmark(fund.id, 300_000L, today)
        assertEquals(1_000_000L, balance.physical(source.id))
        assertEquals(300_000L, funds.fundBalance(fund.id))
        assertEquals(700_000L, balance.personalSpendable(source.id))
        assertEquals(postingsBefore, db.queryLong("SELECT COUNT(*) AS c FROM ledger_postings"))
    }

    @Test
    fun `TC-F02-05 earmark is limited by spendable`() {
        val source = sources.createSource("Ví", "ewallet", 1_000_000L, false)
        val fund = funds.createFund("Quỹ lớp", source.id)
        funds.earmark(fund.id, 900_000L, today)
        assertEquals(100_000L, balance.personalSpendable(source.id))
        assertThrows(DomainException::class.java) {
            funds.earmark(fund.id, 200_000L, today)
        }
    }

    @Test
    fun `TC-F02-06 release returns money to personal`() {
        val source = sources.createSource("Ví", "ewallet", 1_000_000L, false)
        val fund = funds.createFund("Quỹ lớp", source.id)
        funds.earmark(fund.id, 300_000L, today)
        funds.release(fund.id, 100_000L, today)
        assertEquals(1_000_000L, balance.physical(source.id))
        assertEquals(200_000L, funds.fundBalance(fund.id))
        assertEquals(800_000L, balance.personalSpendable(source.id))
    }

    @Test
    fun `TC-F02-07 move storage keeps both spendable balances`() {
        val cash = sources.createSource("Tiền mặt 2", "cash", 500_000L, false)
        val bank = sources.createSource("Ngân hàng A", "bank", 0L, false)
        val fund = funds.createFund("Quỹ lớp", cash.id)
        funds.earmark(fund.id, 300_000L, today)

        val cashSpendable = balance.personalSpendable(cash.id)
        val bankSpendable = balance.personalSpendable(bank.id)

        funds.moveFundStorage(fund.id, bank.id, today)

        assertEquals(200_000L, balance.physical(cash.id))
        assertEquals(300_000L, balance.physical(bank.id))
        assertEquals(cashSpendable, balance.personalSpendable(cash.id))
        assertEquals(bankSpendable, balance.personalSpendable(bank.id))
        assertEquals(bank.id, fundsRepo.require(fund.id).storageSourceId)

        // rollback mid transaction
        val snapshotCash = balance.physical(bank.id)
        assertThrows(IllegalStateException::class.java) {
            db.transaction {
                funds.moveFundStorage(fund.id, cash.id, today)
                error("boom")
            }
        }
        assertEquals(snapshotCash, balance.physical(bank.id))
        assertEquals(bank.id, fundsRepo.require(fund.id).storageSourceId)
    }

    @Test
    fun `TC-F02-08 cannot archive source holding a fund`() {
        val cash = sources.createSource("Tiền mặt 3", "cash", 200_000L, false)
        val fund = funds.createFund("Quỹ lớp", cash.id)
        funds.earmark(fund.id, 200_000L, today)
        val error = assertThrows(DomainException::class.java) { sources.archiveSource(cash.id) }
        assertTrue(error.message!!.contains("quỹ"))
    }

    @Test
    fun `TC-F02-09 archive fund requires zero balance`() {
        val source = sources.createSource("Tiền mặt 4", "cash", 100_000L, false)
        val fund = funds.createFund("Quỹ lớp", source.id)
        funds.earmark(fund.id, 50_000L, today)
        assertThrows(DomainException::class.java) { funds.archiveFund(fund.id) }
        funds.release(fund.id, 50_000L, today)
        funds.archiveFund(fund.id)
        assertEquals(0L, balance.lockedFund(source.id))
    }

    @Test
    fun `TC-F02-10 source breakdown lists all funds`() {
        val source = sources.createSource("Tiền mặt 5", "cash", 900_000L, false)
        val a = funds.createFund("Quỹ A", source.id)
        val b = funds.createFund("Quỹ B", source.id)
        val c = funds.createFund("Quỹ C", source.id)
        funds.earmark(a.id, 100_000L, today)
        funds.earmark(b.id, 200_000L, today)
        funds.earmark(c.id, 300_000L, today)
        val breakdown = funds.breakdown(source.id)
        assertEquals(3, breakdown.funds.size)
        assertEquals(600_000L, breakdown.lockedTotal)
        assertEquals(300_000L, balance.personalSpendable(source.id))
    }

    @Test
    fun `move fund with zero balance does not create operations`() {
        val cash = sources.createSource("Tiền mặt 6", "cash", 0L, false)
        val bank = sources.createSource("Ngân hàng B", "bank", 0L, false)
        val fund = funds.createFund("Quỹ rỗng", cash.id)
        val op = funds.moveFundStorage(fund.id, bank.id, today)
        assertNull(op)
        assertEquals(0L, db.queryLong("SELECT COUNT(*) AS c FROM fund_operations"))
        assertEquals(bank.id, fundsRepo.require(fund.id).storageSourceId)
    }

    @Test
    fun `reverse operation restores fund balance`() {
        val source = sources.createSource("Tiền mặt 7", "cash", 400_000L, false)
        val fund = funds.createFund("Quỹ lớp", source.id)
        val op = funds.earmark(fund.id, 100_000L, today)
        funds.reverseFundOperation(op.id)
        assertEquals(0L, funds.fundBalance(fund.id))
        assertEquals(400_000L, balance.personalSpendable(source.id))
        assertThrows(DomainException::class.java) { funds.reverseFundOperation(op.id) }
    }

    @Test
    fun `fund operations never change income or expense`() {
        val source = sources.createSource("Tiền mặt 8", "cash", 500_000L, false)
        val fund = funds.createFund("Quỹ lớp", source.id)
        funds.fundIn(fund.id, 200_000L, today)
        funds.fundOut(fund.id, 50_000L, today)
        funds.earmark(fund.id, 100_000L, today)
        funds.release(fund.id, 50_000L, today)
        assertEquals(0L, db.queryLong("SELECT COUNT(*) AS c FROM entries"))
        assertNotNull(funds.breakdown(source.id))
    }
}
