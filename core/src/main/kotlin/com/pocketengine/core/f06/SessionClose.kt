package com.pocketengine.core.f06

import com.pocketengine.core.DomainException
import com.pocketengine.core.db.AuditLog
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.insert
import com.pocketengine.core.db.queryLong
import com.pocketengine.core.db.update
import com.pocketengine.core.f01.BalanceQuery
import com.pocketengine.core.f01.MoneySourceRepository
import com.pocketengine.core.util.Ids
import com.pocketengine.core.util.Time

data class SessionCloseResult(
    val realizedIncome: Long,
    val parttimeExpected: Long,
    val parttimeVariance: Long,
    val hubPending: Long,
    val totalEstimated: Long,
    val deltas: Map<String, Long>
)

/** Closing and re-settling a session (SPEC F06). One posting per real delta. */
class SessionClose(
    private val db: SqlDatabase,
    private val balance: BalanceQuery,
    private val sessions: SessionService,
    private val orders: SessionOrders,
    private val audit: AuditLog
) {

    private val sources = MoneySourceRepository(db)

    fun closeSession(
        sessionId: String,
        actualBalances: Map<String, Long> = emptyMap(),
        hubExpectedAmount: Long? = null,
        now: String = Time.nowIso()
    ): SessionCloseResult {
        val session = sessions.require(sessionId)
        if (session.status != "active") throw DomainException("Phiên không ở trạng thái đang chạy.")
        val sessionDay = session.businessDay
        val sourceRows = sessions.sessionSources(sessionId)

        val app = sourceRows.associate { it.sourceId to balance.physical(it.sourceId) }
        val actual = sourceRows.associate { row ->
            row.sourceId to (actualBalances[row.sourceId] ?: app.getValue(row.sourceId))
        }

        actual.forEach { (sourceId, value) ->
            val source = sources.require(sourceId)
            if (value < 0 && !source.allowNegative) {
                throw DomainException("Số dư thực tế không được âm.")
            }
        }

        val deltas = sourceRows.associate { row -> row.sourceId to actual.getValue(row.sourceId) - app.getValue(row.sourceId) }
        val realized = deltas.values.sum()
        val parttimeExpected = orders.parttimeExpected(sessionId)
        val parttimeVariance = realized - parttimeExpected
        val hubPending = hubExpectedAmount ?: orders.hubExpected(sessionId)

        db.transaction {
            sourceRows.forEach { row ->
                val actualValue = actual.getValue(row.sourceId)
                val appValue = app.getValue(row.sourceId)
                val delta = actualValue - appValue
                db.update(
                    "session_sources",
                    linkedMapOf(
                        "closing_app_balance" to appValue,
                        "closing_actual_balance" to actualValue,
                        "delta" to delta
                    ),
                    "session_id = ? AND source_id = ?",
                    listOf(sessionId, row.sourceId)
                )
                if (delta != 0L) {
                    db.insert(
                        "ledger_postings",
                        linkedMapOf(
                            "id" to Ids.next("pst"),
                            "source_id" to row.sourceId,
                            "delta" to delta,
                            "reason" to "session_settlement",
                            "entry_id" to null,
                            "ref_type" to "session",
                            "ref_id" to sessionId,
                            "reverses_posting_id" to null,
                            "business_day" to sessionDay,
                            "created_at" to now
                        )
                    )
                }
            }
            db.update(
                "work_sessions",
                linkedMapOf(
                    "hub_status" to if (hubPending > 0L) "pending" else "none",
                    "hub_expected_amount" to if (hubPending > 0L) hubPending else null,
                    "ended_at" to now,
                    "status" to "completed"
                ),
                "id = ?",
                listOf(sessionId)
            )
            audit.record("session", sessionId, "close_session", "Chốt phiên", null, realized, now)
        }

        return SessionCloseResult(
            realizedIncome = realized,
            parttimeExpected = parttimeExpected,
            parttimeVariance = parttimeVariance,
            hubPending = hubPending,
            totalEstimated = realized + hubPending,
            deltas = deltas
        )
    }

    fun resettleSession(
        sessionId: String,
        newActuals: Map<String, Long>,
        now: String = Time.nowIso()
    ) {
        val session = sessions.require(sessionId)
        if (session.status != "completed") throw DomainException("Chỉ sửa được phiên đã chốt.")
        if (sessions.active() != null) throw DomainException("Hãy chốt phiên đang chạy trước.")

        db.transaction {
            sessions.sessionSources(sessionId).forEach { row ->
                val oldActual = row.closingActualBalance ?: row.closingAppBalance ?: row.openingBalance
                val newActual = newActuals[row.sourceId] ?: oldActual
                val diff = newActual - oldActual
                if (diff != 0L) {
                    val source = sources.require(row.sourceId)
                    if (!source.allowNegative && balance.physical(row.sourceId) + diff < 0) {
                        throw DomainException("Số dư nguồn ${source.name} không đủ để sửa lại.")
                    }
                    db.insert(
                        "ledger_postings",
                        linkedMapOf(
                            "id" to Ids.next("pst"),
                            "source_id" to row.sourceId,
                            "delta" to diff,
                            "reason" to "reconcile",
                            "entry_id" to null,
                            "ref_type" to "session",
                            "ref_id" to sessionId,
                            "reverses_posting_id" to null,
                            "business_day" to session.businessDay,
                            "created_at" to now
                        )
                    )
                }
                db.update(
                    "session_sources",
                    linkedMapOf(
                        "closing_actual_balance" to newActual,
                        "delta" to newActual - (row.closingAppBalance ?: row.openingBalance)
                    ),
                    "session_id = ? AND source_id = ?",
                    listOf(sessionId, row.sourceId)
                )
            }
            audit.record("session", sessionId, "resettle_session", "Sửa số dư cuối ca", null, null, now)
        }
    }

    fun settlementTotal(sessionId: String): Long =
        db.queryLong(
            "SELECT COALESCE(SUM(delta), 0) AS total FROM ledger_postings " +
                "WHERE ref_type = 'session' AND ref_id = ? AND reason IN ('session_settlement','reconcile')",
            listOf(sessionId)
        )
}
