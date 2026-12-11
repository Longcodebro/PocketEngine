package com.pocketengine.core.invariants

import com.pocketengine.core.DomainException
import com.pocketengine.core.Engine
import com.pocketengine.core.db.JvmSqliteDatabase
import com.pocketengine.core.db.Seed
import com.pocketengine.core.db.queryLong
import com.pocketengine.core.f08.SearchFilters
import com.pocketengine.core.f08.SearchSummary
import com.pocketengine.core.util.Time
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

/**
 * PLAN 3.3: Runs 250+ random operations across F01..F07 and verifies all financial invariants
 * (G01, G02, G04, G06, G07, G08, G13, G14, G16, G19, G20) after every single operation.
 */
class InvariantFuzzTest {

    @Test
    fun `all financial invariants hold across 250 random operations`() {
        val db = JvmSqliteDatabase.seeded()
        val engine = Engine(db)
        val rng = Random(20260301L)
        val today = Time.today()
        val now = Time.nowIso()

        val sourceIds = mutableListOf(Seed.SPF_ID, Seed.CASH_ID)
        val fundIds = mutableListOf<String>()
        val counterpartyIds = mutableListOf<String>()
        val debtIds = mutableListOf<String>()
        val entryIds = mutableListOf<String>()
        val closedSessionIds = mutableListOf<String>()
        var sourceCounter = 1
        var fundCounter = 1
        var personCounter = 1

        // Seed initial cash so early operations have funds to work with
        engine.sources.createSource("Ngân hàng", type = "bank", initialBalance = 5_000_000L, allowNegative = false, now = now).let {
            sourceIds.add(it.id)
        }
        engine.entries.addEntry("income", "Lương khởi tạo", 2_000_000L, Seed.CASH_ID, tagId = Seed.TAG_INC_SALARY, businessDay = today, now = now).let {
            entryIds.add(it.id)
        }

        val totalOps = 250
        for (step in 1..totalOps) {
            val op = rng.nextInt(18)
            try {
                when (op) {
                    0 -> { // Create source
                        val allowNeg = rng.nextBoolean()
                        val init = if (allowNeg) rng.nextLong(-50_000L, 500_000L) else rng.nextLong(0L, 1_000_000L)
                        val s = engine.sources.createSource("Nguồn ${sourceCounter++}", type = "bank", initialBalance = init, allowNegative = allowNeg, now = now)
                        sourceIds.add(s.id)
                    }
                    1 -> { // Archive / restore random source
                        val sId = sourceIds[rng.nextInt(sourceIds.size)]
                        if (rng.nextBoolean()) engine.sources.archiveSource(sId, now)
                        else engine.sources.restoreSource(sId, now)
                    }
                    2 -> { // Create fund
                        val sId = sourceIds[rng.nextInt(sourceIds.size)]
                        val f = engine.funds.createFund("Quỹ ${fundCounter++}", sId, now = now)
                        fundIds.add(f.id)
                    }
                    3 -> if (fundIds.isNotEmpty()) { // Fund in
                        val fId = fundIds[rng.nextInt(fundIds.size)]
                        engine.funds.fundIn(fId, rng.nextLong(10_000L, 300_000L), today, now = now)
                    }
                    4 -> if (fundIds.isNotEmpty()) { // Fund out
                        val fId = fundIds[rng.nextInt(fundIds.size)]
                        engine.funds.fundOut(fId, rng.nextLong(5_000L, 200_000L), today, now = now)
                    }
                    5 -> if (fundIds.isNotEmpty()) { // Earmark or release
                        val fId = fundIds[rng.nextInt(fundIds.size)]
                        val amt = rng.nextLong(5_000L, 200_000L)
                        if (rng.nextBoolean()) engine.funds.earmark(fId, amt, today, now = now)
                        else engine.funds.release(fId, amt, today, now = now)
                    }
                    6 -> if (fundIds.isNotEmpty()) { // Move fund storage or archive fund
                        val fId = fundIds[rng.nextInt(fundIds.size)]
                        if (rng.nextInt(4) == 0) {
                            engine.funds.archiveFund(fId, now)
                        } else {
                            val targetId = sourceIds[rng.nextInt(sourceIds.size)]
                            engine.funds.moveFundStorage(fId, targetId, today, now = now)
                        }
                    }
                    7 -> { // Add expense / income / transfer entry
                        val kinds = listOf("expense", "income", "transfer")
                        val kind = kinds[rng.nextInt(kinds.size)]
                        val sId = sourceIds[rng.nextInt(sourceIds.size)]
                        val destId = if (kind == "transfer") sourceIds[rng.nextInt(sourceIds.size)] else null
                        val tagId = when (kind) {
                            "expense" -> Seed.TAG_EXP_OTHER
                            "income" -> Seed.TAG_INC_OTHER
                            else -> null
                        }
                        val e = engine.entries.addEntry(
                            kind = kind,
                            name = "GD ngẫu nhiên #$step",
                            amount = rng.nextLong(1_000L, 250_000L),
                            sourceId = sId,
                            destinationSourceId = destId,
                            tagId = tagId,
                            businessDay = today,
                            now = now
                        )
                        entryIds.add(e.id)
                    }
                    8 -> if (entryIds.isNotEmpty()) { // Update / soft-delete / restore entry
                        val eId = entryIds[rng.nextInt(entryIds.size)]
                        when (rng.nextInt(3)) {
                            0 -> engine.entries.updateEntry(
                                id = eId,
                                kind = "expense",
                                name = "Sửa #$step",
                                amount = rng.nextLong(1_000L, 100_000L),
                                sourceId = sourceIds[rng.nextInt(sourceIds.size)],
                                tagId = Seed.TAG_EXP_OTHER,
                                businessDay = today,
                                now = now
                            )
                            1 -> engine.entries.moveEntryToTrash(eId, now)
                            else -> engine.entries.restoreEntry(eId, now)
                        }
                    }
                    9 -> { // Create counterparty + debt
                        val cpId = if (counterpartyIds.isEmpty() || rng.nextInt(3) == 0) {
                            engine.debts.createCounterparty("Người ${personCounter++}", now = now).also {
                                counterpartyIds.add(it.id)
                            }.id
                        } else {
                            counterpartyIds[rng.nextInt(counterpartyIds.size)]
                        }
                        val dir = if (rng.nextBoolean()) "receivable" else "payable"
                        val sId = if (rng.nextBoolean()) sourceIds[rng.nextInt(sourceIds.size)] else null
                        val d = engine.debts.createDebt(
                            direction = dir,
                            counterpartyId = cpId,
                            amount = rng.nextLong(10_000L, 300_000L),
                            openedDay = today,
                            sourceId = sId,
                            now = now
                        )
                        debtIds.add(d.id)
                    }
                    10 -> if (debtIds.isNotEmpty()) { // Record debt payment
                        val dId = debtIds[rng.nextInt(debtIds.size)]
                        val sId = sourceIds[rng.nextInt(sourceIds.size)]
                        engine.debtPayments.recordDebtPayment(dId, rng.nextLong(5_000L, 150_000L), sId, today, now)
                    }
                    11 -> if (counterpartyIds.isNotEmpty()) { // Offset debts
                        val cpId = counterpartyIds[rng.nextInt(counterpartyIds.size)]
                        engine.debtSettlement.offsetDebts(cpId, rng.nextLong(5_000L, 100_000L), today, now)
                    }
                    12 -> if (debtIds.isNotEmpty()) { // Write off or cancel debt
                        val dId = debtIds[rng.nextInt(debtIds.size)]
                        if (rng.nextBoolean()) {
                            engine.debtSettlement.writeOffDebt(dId, rng.nextLong(1_000L, 50_000L), today, now = now)
                        } else {
                            engine.debtSettlement.cancelDebt(dId, now = now)
                        }
                    }
                    13 -> { // Start session or add order / during-session entry
                        val active = engine.sessions.active()
                        if (active == null) {
                            engine.sessions.startSession(listOf(Seed.CASH_ID), startTime = now, now = now)
                        } else if (rng.nextBoolean()) {
                            val type = if (rng.nextBoolean()) "hub" else "parttime"
                            engine.sessionOrders.addSessionOrder(active.id, type, rng.nextLong(15_000L, 80_000L), now = now)
                        } else {
                            val e = engine.sessionOrders.addDuringSessionEntry(
                                sessionId = active.id,
                                kind = "expense",
                                name = "Xăng trong phiên",
                                amount = rng.nextLong(5_000L, 50_000L),
                                sourceId = Seed.CASH_ID,
                                tagId = Seed.TAG_EXP_VEHICLE,
                                isVehicleCost = true,
                                businessDay = today,
                                now = now
                            )
                            entryIds.add(e.id)
                        }
                    }
                    14 -> { // Close or cancel active session
                        val active = engine.sessions.active()
                        if (active != null) {
                            if (rng.nextInt(5) == 0) {
                                engine.sessions.cancelActiveSession(active.id, now = now)
                            } else {
                                val actuals = engine.sessions.sessionSources(active.id).associate { ss ->
                                    val cur = engine.balance.physical(ss.sourceId)
                                    val delta = rng.nextLong(0L, 100_000L)
                                    ss.sourceId to (cur + delta)
                                }
                                val hubExp = if (rng.nextBoolean()) rng.nextLong(50_000L, 200_000L) else null
                                engine.sessionClose.closeSession(active.id, actuals, hubExp, now)
                                closedSessionIds.add(active.id)
                            }
                        }
                    }
                    15 -> if (closedSessionIds.isNotEmpty()) { // Confirm or cancel hub
                        val sId = closedSessionIds[rng.nextInt(closedSessionIds.size)]
                        if (rng.nextBoolean()) {
                            engine.hub.confirmHub(sId, rng.nextLong(50_000L, 200_000L), now, today)
                        } else {
                            engine.hub.cancelHub(sId, now = now)
                        }
                    }
                    16 -> { // Reconcile balance
                        val sId = sourceIds[rng.nextInt(sourceIds.size)]
                        val cur = engine.balance.physical(sId)
                        val target = cur + rng.nextLong(-50_000L, 100_000L)
                        engine.reconcile.reconcileBalance(sId, target, "Fuzz reconcile #$step", now)
                    }
                    17 -> { // Toggle allow_spend_locked_funds occasionally
                        engine.settings.setBool(
                            com.pocketengine.core.db.SettingsStore.ALLOW_SPEND_LOCKED_FUNDS,
                            rng.nextBoolean()
                        )
                    }
                }
            } catch (_: DomainException) {
                // Expected when random operation violates a business rule; transaction must have rolled back cleanly.
            }

            assertAllInvariants(db, engine, today, step)
        }

        // G14: Export and restore round-trip on the final fuzzed state
        val exported = engine.backupExporter.export(now)
        val restoredDb = JvmSqliteDatabase.inMemory().also { com.pocketengine.core.db.MigrationRunner.migrate(it) }
        val restoredEngine = Engine(restoredDb)
        restoredEngine.backupRestorer.restore(exported, confirmed = true)

        assertEquals(engine.balance.totalPhysical(), restoredEngine.balance.totalPhysical())
        assertEquals(engine.balance.totalLockedFund(), restoredEngine.balance.totalLockedFund())
        assertEquals(engine.balance.totalPersonalCash(), restoredEngine.balance.totalPersonalCash())
        assertEquals(engine.debtQuery.netWorth(), restoredEngine.debtQuery.netWorth())
        assertAllInvariants(restoredDb, restoredEngine, today, step = 999)
    }

    private fun assertAllInvariants(db: JvmSqliteDatabase, engine: Engine, today: String, step: Int) {
        // G13: At most one active work session
        val activeSessions = db.queryLong("SELECT COUNT(*) FROM work_sessions WHERE status = 'active'")
        assertTrue(activeSessions <= 1L, "Step $step G13 violated: activeSessions=$activeSessions")

        // G06: Every entry has strictly positive amount
        val badEntries = db.queryLong("SELECT COUNT(*) FROM entries WHERE amount <= 0")
        assertEquals(0L, badEntries, "Step $step G06 violated: entries with amount <= 0")

        // G04: No posting is reversed more than once (also enforced by UNIQUE index)
        val dupReversals = db.queryLong(
            "SELECT COUNT(*) FROM (SELECT reverses_posting_id FROM ledger_postings WHERE reverses_posting_id IS NOT NULL GROUP BY reverses_posting_id HAVING COUNT(*) > 1)"
        )
        assertEquals(0L, dupReversals, "Step $step G04 violated: duplicate posting reversal")

        // G02, G07, G16: Physical, Locked Fund, and Personal Spendable per source
        val allSources = engine.sources.list(includeArchived = true)
        var sumActivePersonal = 0L
        for (src in allSources) {
            val postingsSum = db.queryLong(
                "SELECT COALESCE(SUM(delta), 0) FROM ledger_postings WHERE source_id = ?",
                listOf(src.id)
            )
            val physical = engine.balance.physical(src.id)
            assertEquals(postingsSum, physical, "Step $step G02 physical mismatch for ${src.id}")

            if (!src.allowNegative) {
                assertTrue(physical >= 0L, "Step $step G07 violated: ${src.id} physical=$physical < 0")
            }

            val locked = engine.balance.lockedFund(src.id)
            val spendable = engine.balance.personalSpendable(src.id)
            assertEquals(physical - locked, spendable, "Step $step G16 spendable mismatch for ${src.id}")

            if (!src.isArchived) {
                sumActivePersonal += spendable
            }
        }
        assertEquals(sumActivePersonal, engine.balance.totalPersonalCash(), "Step $step G16 totalPersonalCash mismatch")

        // G02 & G16: Every fund balance >= 0 and equals SUM(fund_operations.fund_delta)
        for (fv in engine.funds.listAll()) {
            val opSum = db.queryLong(
                "SELECT COALESCE(SUM(fund_delta), 0) FROM fund_operations WHERE fund_id = ?",
                listOf(fv.fund.id)
            )
            assertEquals(opSum, fv.balance, "Step $step G02 fund_balance mismatch for ${fv.fund.id}")
            assertTrue(fv.balance >= 0L, "Step $step G16 fund_balance negative for ${fv.fund.id}: ${fv.balance}")
        }

        // G02 & G19: Every debt's remaining_amount matches formula
        val debtRows = db.query("SELECT id, original_amount, remaining_amount, status FROM debts")
        for (row in debtRows) {
            val dId = row.string("id")
            val amount = row.long("original_amount")
            val remaining = row.long("remaining_amount")
            val status = row.string("status")
            val settled = db.queryLong(
                """
                SELECT COALESCE(SUM(amount), 0) FROM debt_movements
                WHERE debt_id = ? AND kind IN ('payment','offset','writeoff')
                """.trimIndent(),
                listOf(dId)
            )
            val expectedRemaining = amount - settled
            assertEquals(expectedRemaining, remaining, "Step $step G02/G19 debt remaining mismatch for $dId")
            when (status) {
                "active" -> assertTrue(remaining > 0L, "Step $step active debt must have remaining > 0")
                "settled" -> assertEquals(0L, remaining, "Step $step settled debt must have remaining == 0")
                "cancelled" -> assertTrue(remaining > 0L, "Step $step cancelled debt must keep remaining > 0")
            }
        }

        // G08 & G20: SearchSummary matches ReportEngine for the same day
        val reportToday = engine.reports.reportTotals(today, today)
        val searchToday = SearchSummary.of(
            engine.search.search(SearchFilters(fromDay = today, toDay = today))
        )
        assertEquals(reportToday.totalIncome, searchToday.income, "Step $step G08/G20 income mismatch")
        assertEquals(reportToday.totalExpense, searchToday.expense, "Step $step G08/G20 expense mismatch")
        assertEquals(reportToday.net, searchToday.net, "Step $step G08/G20 net mismatch")
    }
}
