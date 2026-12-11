package com.pocketengine.core.f03

import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.queryLong

data class ReportTotals(
    val count: Long,
    val totalIncome: Long,
    val totalExpense: Long
) {
    val net: Long get() = totalIncome - totalExpense
}

data class DayTotal(val day: String, val total: Long)

/**
 * The only place totals are computed (SPEC G08). Transfers and debt
 * principal never count as income or expense (G19, G20).
 */
class ReportEngine(private val db: SqlDatabase) {

    fun reportTotals(fromDay: String, toDay: String, includeTrash: Boolean = false): ReportTotals {
        val trashClause = if (includeTrash) "" else " AND deleted_at IS NULL"
        val row = db.query(
            """
            SELECT COUNT(*) AS c,
                   COALESCE(SUM(CASE WHEN kind = 'income'  AND is_debt_principal = 0 THEN amount ELSE 0 END), 0) AS income,
                   COALESCE(SUM(CASE WHEN kind = 'expense' AND is_debt_principal = 0 THEN amount ELSE 0 END), 0) AS expense
            FROM entries
            WHERE business_day BETWEEN ? AND ?$trashClause
            """.trimIndent(),
            listOf(fromDay, toDay)
        ).first()
        return ReportTotals(
            count = row.long("c"),
            totalIncome = row.long("income"),
            totalExpense = row.long("expense")
        )
    }

    fun totalsByKind(kind: String, fromDay: String, toDay: String): Long =
        db.queryLong(
            "SELECT COALESCE(SUM(amount), 0) AS total FROM entries " +
                "WHERE kind = ? AND deleted_at IS NULL AND is_debt_principal = 0 " +
                "AND business_day BETWEEN ? AND ?",
            listOf(kind, fromDay, toDay)
        )

    fun sumByDay(kind: String, fromDay: String, toDay: String): List<DayTotal> =
        db.query(
            """
            SELECT business_day, COALESCE(SUM(amount), 0) AS total
            FROM entries
            WHERE kind = ? AND deleted_at IS NULL AND is_debt_principal = 0
              AND business_day BETWEEN ? AND ?
            GROUP BY business_day
            ORDER BY business_day
            """.trimIndent(),
            listOf(kind, fromDay, toDay)
        ).map { DayTotal(it.string("business_day"), it.long("total")) }

    /**
     * Same exclusion rules for an already filtered entry list, so search and
     * reports can never disagree (G20).
     */
    fun totalsForEntries(entries: List<Entry>, countAll: Boolean = false): ReportTotals {
        val counted = entries.filter { !it.isDeleted }
        val income = counted.filter { it.kind == "income" && !it.isDebtPrincipal }.sumOf { it.amount }
        val expense = counted.filter { it.kind == "expense" && !it.isDebtPrincipal }.sumOf { it.amount }
        return ReportTotals(
            count = if (countAll) counted.size.toLong() else counted.count { it.kind != "transfer" }.toLong(),
            totalIncome = income,
            totalExpense = expense
        )
    }

    fun todayTotals(today: String): ReportTotals = reportTotals(today, today)

    fun monthTotals(monthPrefix: String): ReportTotals =
        reportTotals("$monthPrefix-01", "$monthPrefix-31")
}
