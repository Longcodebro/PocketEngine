package com.pocketengine.app.ui

import com.pocketengine.app.ui.debts.DebtViewModel
import com.pocketengine.app.ui.entries.EntryFormViewModel
import com.pocketengine.app.ui.funds.FundViewModel
import com.pocketengine.app.ui.home.HomeViewModel
import com.pocketengine.app.ui.search.SearchViewModel
import com.pocketengine.app.ui.session.SessionViewModel
import com.pocketengine.core.Engine
import com.pocketengine.core.db.JvmSqliteDatabase
import com.pocketengine.core.db.Seed
import com.pocketengine.app.ui.sources.SourceViewModel
import kotlinx.coroutines.Dispatchers
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * UI State & ViewModel integration tests for the 4 critical forms/flows
 * (EntryForm, Fund, Debt, Session) plus Home & Search (PLAN 2.13).
 *
 * Verifies ViewModel state transitions, error surfacing, and zero lag/freeze
 * on background execution against a real in-memory SQLite Engine.
 */
class UiStateTest {

    @BeforeEach
    fun setUp() {
        BaseViewModel.testDispatcher = Dispatchers.Unconfined
    }

    @AfterEach
    fun tearDown() {
        BaseViewModel.testDispatcher = null
    }

    private fun newEngine(): Engine = Engine(JvmSqliteDatabase.seeded())

    private fun waitUntil(timeoutMs: Long = 3_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) {
                throw AssertionError("Timed out waiting for ViewModel state update")
            }
            Thread.sleep(15)
        }
    }

    @Test
    fun `entry form viewmodel validates, saves expense, and updates home state`() {
        val engine = newEngine()
        engine.reconcile.reconcileBalance(Seed.CASH_ID, 200_000L, "init")

        val formVm = EntryFormViewModel(engine)
        formVm.update {
            it.copy(
                kind = "expense",
                name = "Đổ xăng A95",
                amountText = "50000",
                sourceId = Seed.CASH_ID,
                tagId = Seed.TAG_EXP_FUEL,
                vehicleCost = true
            )
        }
        formVm.save()
        waitUntil { formVm.saved }

        assertNull(formVm.message)
        assertEquals(150_000L, engine.balance.physical(Seed.CASH_ID))

        val homeVm = HomeViewModel(engine)
        waitUntil { homeVm.state.recent.isNotEmpty() }
        assertEquals(150_000L, homeVm.state.totalPersonal)
        assertEquals(50_000L, homeVm.state.todayExpense)
        assertEquals("Đổ xăng A95", homeVm.state.recent.first().name)
    }

    @Test
    fun `entry form viewmodel surfaces error on invalid amount without crashing`() {
        val engine = newEngine()
        val formVm = EntryFormViewModel(engine)
        formVm.update { it.copy(name = "Test", amountText = "abc") }
        formVm.save()
        waitUntil { formVm.message != null }

        assertNotNull(formVm.message)
        assertEquals(false, formVm.saved)
    }

    @Test
    fun `fund viewmodel creates fund, earmarks, and reduces personal spendable`() {
        val engine = newEngine()
        engine.reconcile.reconcileBalance(Seed.CASH_ID, 500_000L, "init")

        val fundVm = FundViewModel(engine)
        waitUntil { fundVm.state.sources.isNotEmpty() }

        fundVm.create("Quỹ bảo dưỡng", Seed.CASH_ID)
        waitUntil { fundVm.state.funds.size == 1 }

        val fundId = fundVm.state.funds.first().id
        fundVm.earmark(fundId, "100000")
        waitUntil { fundVm.state.totalLocked == 100_000L }

        assertEquals(400_000L, engine.balance.personalSpendable(Seed.CASH_ID))
        assertEquals(100_000L, fundVm.state.funds.first().balance)
    }

    @Test
    fun `debt viewmodel creates counterparty, debt, and records payment`() {
        val engine = newEngine()
        engine.reconcile.reconcileBalance(Seed.CASH_ID, 300_000L, "init")

        val debtVm = DebtViewModel(engine)
        waitUntil { debtVm.state.sources.isNotEmpty() }

        debtVm.createCounterparty("Anh Minh")
        waitUntil { debtVm.state.counterparties.size == 1 }

        val cpId = debtVm.state.counterparties.first().counterpartyId
        debtVm.createDebt("receivable", cpId, "100000", Seed.CASH_ID, "Cho mượn")
        waitUntil { debtVm.state.debts.size == 1 && debtVm.state.totals.receivable == 100_000L }

        val debtId = debtVm.state.debts.first().id
        debtVm.recordPayment(debtId, "40000", Seed.CASH_ID)
        waitUntil { debtVm.state.totals.receivable == 60_000L }

        assertEquals(240_000L, engine.balance.physical(Seed.CASH_ID))
    }

    @Test
    fun `session viewmodel starts session, logs order, and closes with actual balance`() {
        val engine = newEngine()
        engine.reconcile.reconcileBalance(Seed.CASH_ID, 100_000L, "init")

        val sessionVm = SessionViewModel(engine)
        waitUntil { sessionVm.state.allSources.isNotEmpty() }

        sessionVm.start(listOf(Seed.CASH_ID))
        waitUntil { sessionVm.state.active != null }

        sessionVm.addOrder("parttime", "35000", "1", "ORD-01")
        waitUntil { sessionVm.state.orders.size == 1 }

        sessionVm.close(mapOf(Seed.SPF_ID to "0", Seed.CASH_ID to "135000"), null)
        waitUntil { sessionVm.state.active == null && sessionVm.state.lastClose != null || sessionVm.message != null }
        assertNull(sessionVm.message, "Unexpected error: ${sessionVm.message}")

        assertEquals(35_000L, sessionVm.state.lastClose?.realizedIncome)
        assertEquals(135_000L, engine.balance.physical(Seed.CASH_ID))
    }

    @Test
    fun `search viewmodel finds accent-insensitive query`() {
        val engine = newEngine()
        engine.reconcile.reconcileBalance(Seed.CASH_ID, 200_000L, "init")
        engine.entries.addEntry("expense", "Đổ xăng Petrolimex", 60_000L, Seed.CASH_ID, tagId = Seed.TAG_EXP_FUEL)

        val searchVm = SearchViewModel(engine)
        searchVm.update(query = "do xang")
        waitUntil { searchVm.state.hits.any { it.title.contains("Đổ xăng") } }

        assertTrue(searchVm.state.hits.isNotEmpty())
        assertEquals(60_000L, searchVm.state.summary.totalExpense)
    }

    @Test
    fun `source viewmodel creates negative-allowed source with zero or negative balance`() {
        val engine = newEngine()
        val sourceVm = SourceViewModel(engine)
        waitUntil { sourceVm.state.sources.size == 2 }

        sourceVm.create("Thẻ tín dụng", "ewallet", "-50000", allowNegative = true)
        waitUntil { sourceVm.state.sources.size == 3 }

        val card = sourceVm.state.sources.first { it.name == "Thẻ tín dụng" }
        assertEquals(-50_000L, card.physical)
        assertTrue(card.allowNegative)

        sourceVm.reconcile(card.id, "0", "thanh toán hết")
        waitUntil { sourceVm.state.sources.first { it.id == card.id }.physical == 0L }
        assertNull(sourceVm.message)
    }

    @Test
    fun `home and search handle rapid refresh and keystroke bursts without lag or crash`() {
        val engine = newEngine()
        engine.reconcile.reconcileBalance(Seed.CASH_ID, 5_000_000L, "init")
        repeat(40) { idx ->
            engine.entries.addEntry("expense", "Giao dịch #$idx Đổ xăng", 25_000L, Seed.CASH_ID, tagId = Seed.TAG_EXP_FUEL)
        }

        val start = System.currentTimeMillis()
        val homeVm = HomeViewModel(engine)
        val searchVm = SearchViewModel(engine)
        repeat(15) { i ->
            homeVm.refresh()
            searchVm.update(query = if (i % 2 == 0) "do xang" else "giao dich")
        }
        waitUntil { homeVm.state.recent.size == 15 && searchVm.state.hits.isNotEmpty() }
        val elapsedMs = System.currentTimeMillis() - start

        assertTrue(elapsedMs < 3_000L, "Rapid UI state updates took too long: ${elapsedMs}ms")
        assertEquals(4_000_000L, homeVm.state.totalPersonal)
    }
}
