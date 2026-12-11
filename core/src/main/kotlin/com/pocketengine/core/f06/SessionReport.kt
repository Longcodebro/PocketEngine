package com.pocketengine.core.f06

import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.queryLong

data class SpfReport(
    val netIncome: Long,
    val vehicleCost: Long,
    val grossIncome: Long
)

/** One definition of ShopeeFood income (SPEC F06, G20). */
class SessionReport(private val db: SqlDatabase) {

    /** Σ delta of completed sessions in range + part-time + hub payouts. */
    fun netIncome(fromDay: String, toDay: String): Long {
        val sessionDeltas = db.queryLong(
            """
            SELECT COALESCE(SUM(ss.delta), 0) AS total
            FROM session_sources ss
            JOIN work_sessions ws ON ws.id = ss.session_id
            WHERE ws.status = 'completed'
              AND substr(ws.started_at, 1, 10) BETWEEN ? AND ?
            """.trimIndent(),
            listOf(fromDay, toDay)
        )
        val parttime = db.queryLong(
            "SELECT COALESCE(SUM(amount), 0) AS total FROM entries " +
                "WHERE kind = 'income' AND deleted_at IS NULL AND income_type = 'parttime_direct' " +
                "AND business_day BETWEEN ? AND ?",
            listOf(fromDay, toDay)
        )
        val hub = db.queryLong(
            "SELECT COALESCE(SUM(amount), 0) AS total FROM entries " +
                "WHERE kind = 'income' AND deleted_at IS NULL AND income_type = 'hub_payout' " +
                "AND business_day BETWEEN ? AND ?",
            listOf(fromDay, toDay)
        )
        return sessionDeltas + parttime + hub
    }

    fun vehicleCost(fromDay: String, toDay: String): Long =
        db.queryLong(
            "SELECT COALESCE(SUM(amount), 0) AS total FROM entries " +
                "WHERE kind = 'expense' AND deleted_at IS NULL AND is_vehicle_cost = 1 " +
                "AND business_day BETWEEN ? AND ?",
            listOf(fromDay, toDay)
        )

    fun report(fromDay: String, toDay: String): SpfReport {
        val net = netIncome(fromDay, toDay)
        val cost = vehicleCost(fromDay, toDay)
        return SpfReport(netIncome = net, vehicleCost = cost, grossIncome = net + cost)
    }

    fun sessionRealized(sessionId: String): Long =
        db.queryLong(
            "SELECT COALESCE(SUM(delta), 0) AS total FROM session_sources WHERE session_id = ?",
            listOf(sessionId)
        )

    fun sessionSummary(sessionId: String): SessionSummary {
        val realized = sessionRealized(sessionId)
        val parttimeExpected = db.queryLong(
            "SELECT COALESCE(SUM(expected_fee), 0) AS total FROM session_orders " +
                "WHERE session_id = ? AND order_type = 'parttime' AND deleted_at IS NULL",
            listOf(sessionId)
        )
        val hubPending = db.queryLong(
            "SELECT COALESCE(SUM(expected_fee), 0) AS total FROM session_orders " +
                "WHERE session_id = ? AND order_type = 'hub' AND deleted_at IS NULL",
            listOf(sessionId)
        )
        return SessionSummary(
            realizedIncome = realized,
            parttimeExpected = parttimeExpected,
            parttimeVariance = realized - parttimeExpected,
            hubPendingIncome = hubPending,
            totalEstimated = realized + hubPending
        )
    }
}

data class SessionSummary(
    val realizedIncome: Long,
    val parttimeExpected: Long,
    val parttimeVariance: Long,
    val hubPendingIncome: Long,
    val totalEstimated: Long
)
