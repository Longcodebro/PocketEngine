package com.pocketengine.core.f05

import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.queryLong
import com.pocketengine.core.util.Time

data class DebtTotals(val receivable: Long, val payable: Long) {
    val net: Long get() = receivable - payable
}

data class CounterpartyBalance(
    val counterpartyId: String,
    val name: String,
    val receivable: Long,
    val payable: Long
) {
    /** > 0: they owe me; < 0: I owe them. */
    val net: Long get() = receivable - payable
    val label: String
        get() = when {
            net > 0 -> "$name còn nợ ròng $net"
            net < 0 -> "Mình còn nợ $name ${-net}"
            else -> "$name đã hết nợ"
        }
}

class DebtQuery(private val db: SqlDatabase) {

    fun list(
        direction: String? = null,
        status: String? = null,
        counterpartyId: String? = null,
        overdueOnly: Boolean = false,
        today: String = Time.today()
    ): List<Debt> {
        val parts = mutableListOf<String>()
        val args = mutableListOf<Any?>()
        if (direction != null) {
            parts.add("direction = ?")
            args.add(direction)
        }
        if (status != null) {
            parts.add("status = ?")
            args.add(status)
        }
        if (counterpartyId != null) {
            parts.add("counterparty_id = ?")
            args.add(counterpartyId)
        }
        if (overdueOnly) {
            parts.add("status = 'active' AND due_date IS NOT NULL AND due_date < ?")
            args.add(today)
        }
        val where = if (parts.isEmpty()) "" else " WHERE " + parts.joinToString(" AND ")
        return db.query("SELECT * FROM debts$where ORDER BY opened_day DESC, created_at DESC", args)
            .map(Debt::from)
    }

    fun totals(): DebtTotals {
        val receivable = db.queryLong(
            "SELECT COALESCE(SUM(remaining_amount), 0) AS total FROM debts " +
                "WHERE direction = 'receivable' AND status = 'active'"
        )
        val payable = db.queryLong(
            "SELECT COALESCE(SUM(remaining_amount), 0) AS total FROM debts " +
                "WHERE direction = 'payable' AND status = 'active'"
        )
        return DebtTotals(receivable, payable)
    }

    fun listByCounterparty(): List<CounterpartyBalance> {
        val counterparties = db.query("SELECT * FROM counterparties WHERE deleted_at IS NULL ORDER BY name")
        return counterparties.map { row ->
            val id = row.string("id")
            CounterpartyBalance(
                counterpartyId = id,
                name = row.string("name"),
                receivable = db.queryLong(
                    "SELECT COALESCE(SUM(remaining_amount), 0) AS total FROM debts " +
                        "WHERE counterparty_id = ? AND direction = 'receivable' AND status = 'active'",
                    listOf(id)
                ),
                payable = db.queryLong(
                    "SELECT COALESCE(SUM(remaining_amount), 0) AS total FROM debts " +
                        "WHERE counterparty_id = ? AND direction = 'payable' AND status = 'active'",
                    listOf(id)
                )
            )
        }
    }

    fun byCounterparty(counterpartyId: String): CounterpartyBalance? =
        listByCounterparty().firstOrNull { it.counterpartyId == counterpartyId }

    fun overdue(today: String = Time.today()): List<Debt> = list(overdueOnly = true, today = today)

    fun netWorth(today: String = Time.today()): Long {
        val cash = db.query("SELECT id FROM money_sources WHERE is_archived = 0")
            .sumOf { source ->
                val id = source.string("id")
                val physical = db.queryLong(
                    "SELECT COALESCE(SUM(delta), 0) AS total FROM ledger_postings WHERE source_id = ?",
                    listOf(id)
                )
                val locked = db.queryLong(
                    "SELECT COALESCE(SUM(fo.fund_delta), 0) AS total FROM fund_operations fo " +
                        "JOIN funds f ON f.id = fo.fund_id " +
                        "WHERE f.storage_source_id = ? AND f.is_archived = 0",
                    listOf(id)
                )
                physical - locked
            }
        val totals = totals()
        return cash + totals.receivable - totals.payable
    }
}
