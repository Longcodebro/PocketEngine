package com.pocketengine.core.f06

import com.pocketengine.core.DomainException
import com.pocketengine.core.db.AuditLog
import com.pocketengine.core.db.DbRow
import com.pocketengine.core.db.Seed
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.insert
import com.pocketengine.core.db.queryLong
import com.pocketengine.core.db.queryOne
import com.pocketengine.core.db.update
import com.pocketengine.core.f01.BalanceQuery
import com.pocketengine.core.f01.MoneySourceRepository
import com.pocketengine.core.util.Ids
import com.pocketengine.core.util.Time

data class WorkSession(
    val id: String,
    val startedAt: String,
    val endedAt: String?,
    val status: String,
    val hubStatus: String,
    val hubExpectedAmount: Long?,
    val hubConfirmedAmount: Long?,
    val hubIncomeEntryId: String?,
    val hubConfirmedAt: String?,
    val note: String?,
    val createdAt: String,
    val deletedAt: String?
) {
    val businessDay: String get() = Time.dayOf(startedAt)

    companion object {
        fun from(row: DbRow) = WorkSession(
            id = row.string("id"),
            startedAt = row.string("started_at"),
            endedAt = row.stringOrNull("ended_at"),
            status = row.string("status"),
            hubStatus = row.string("hub_status"),
            hubExpectedAmount = row.longOrNull("hub_expected_amount"),
            hubConfirmedAmount = row.longOrNull("hub_confirmed_amount"),
            hubIncomeEntryId = row.stringOrNull("hub_income_entry_id"),
            hubConfirmedAt = row.stringOrNull("hub_confirmed_at"),
            note = row.stringOrNull("note"),
            createdAt = row.string("created_at"),
            deletedAt = row.stringOrNull("deleted_at")
        )
    }
}

data class SessionSource(
    val sessionId: String,
    val sourceId: String,
    val openingBalance: Long,
    val closingAppBalance: Long?,
    val closingActualBalance: Long?,
    val delta: Long?
) {
    companion object {
        fun from(row: DbRow) = SessionSource(
            sessionId = row.string("session_id"),
            sourceId = row.string("source_id"),
            openingBalance = row.long("opening_balance"),
            closingAppBalance = row.longOrNull("closing_app_balance"),
            closingActualBalance = row.longOrNull("closing_actual_balance"),
            delta = row.longOrNull("delta")
        )
    }
}

data class SessionOrder(
    val id: String,
    val sessionId: String,
    val orderType: String,
    val orderRef: String?,
    val orderCount: Long,
    val expectedFee: Long,
    val note: String?,
    val createdAt: String,
    val deletedAt: String?
) {
    companion object {
        fun from(row: DbRow) = SessionOrder(
            id = row.string("id"),
            sessionId = row.string("session_id"),
            orderType = row.string("order_type"),
            orderRef = row.stringOrNull("order_ref"),
            orderCount = row.long("order_count"),
            expectedFee = row.long("expected_fee"),
            note = row.stringOrNull("note"),
            createdAt = row.string("created_at"),
            deletedAt = row.stringOrNull("deleted_at")
        )
    }
}

/** Opening, extending and cancelling sessions (SPEC F06). */
class SessionService(
    private val db: SqlDatabase,
    private val balance: BalanceQuery,
    private val audit: AuditLog
) {

    private val sources = MoneySourceRepository(db)

    fun find(id: String): WorkSession? =
        db.queryOne("SELECT * FROM work_sessions WHERE id = ?", listOf(id))?.let(WorkSession::from)

    fun require(id: String): WorkSession =
        find(id) ?: throw DomainException("Phiên không tồn tại.")

    fun active(): WorkSession? =
        db.queryOne("SELECT * FROM work_sessions WHERE status = 'active'").let { it?.let(WorkSession::from) }

    fun completed(limit: Int = 40): List<WorkSession> =
        db.query(
            "SELECT * FROM work_sessions WHERE status = 'completed' ORDER BY started_at DESC LIMIT ?",
            listOf(limit)
        ).map(WorkSession::from)

    fun all(): List<WorkSession> =
        db.query("SELECT * FROM work_sessions ORDER BY started_at DESC").map(WorkSession::from)

    fun sessionSources(sessionId: String): List<SessionSource> =
        db.query("SELECT * FROM session_sources WHERE session_id = ?", listOf(sessionId)).map(SessionSource::from)

    fun startSession(
        sourceIds: List<String>,
        startTime: String = Time.nowIso(),
        note: String? = null,
        now: String = Time.nowIso()
    ): WorkSession {
        if (active() != null) throw DomainException("Đang có một phiên chưa kết thúc.")
        val spf = sources.systemSource() ?: throw DomainException("Chưa có nguồn SPF.")
        val ids = (sourceIds + spf.id).distinct()
        ids.forEach { id ->
            val source = sources.find(id)
            if (source == null || source.isArchived) throw DomainException("Nguồn tiền không hợp lệ.")
        }

        val id = Ids.next("ses")
        db.transaction {
            if (active() != null) throw DomainException("Đang có một phiên chưa kết thúc.")
            db.insert(
                "work_sessions",
                linkedMapOf(
                    "id" to id,
                    "started_at" to startTime,
                    "ended_at" to null,
                    "status" to "active",
                    "hub_status" to "none",
                    "hub_expected_amount" to null,
                    "hub_confirmed_amount" to null,
                    "hub_income_entry_id" to null,
                    "hub_confirmed_at" to null,
                    "note" to note,
                    "created_at" to now,
                    "deleted_at" to null
                )
            )
            ids.forEach { sourceId ->
                db.insert(
                    "session_sources",
                    linkedMapOf(
                        "session_id" to id,
                        "source_id" to sourceId,
                        "opening_balance" to balance.physical(sourceId),
                        "closing_app_balance" to null,
                        "closing_actual_balance" to null,
                        "delta" to null
                    )
                )
            }
            audit.record("session", id, "open_session", "Mở phiên", null, null, now)
        }
        return require(id)
    }

    fun addSessionSource(sessionId: String, sourceId: String, now: String = Time.nowIso()) {
        val session = require(sessionId)
        if (session.status != "active") throw DomainException("Phiên không ở trạng thái đang chạy.")
        val source = sources.find(sourceId)
        if (source == null || source.isArchived) throw DomainException("Nguồn tiền không hợp lệ.")
        val exists = db.queryLong(
            "SELECT COUNT(*) AS c FROM session_sources WHERE session_id = ? AND source_id = ?",
            listOf(sessionId, sourceId)
        )
        if (exists > 0L) throw DomainException("Nguồn đã có trong phiên.")
        db.transaction {
            db.insert(
                "session_sources",
                linkedMapOf(
                    "session_id" to sessionId,
                    "source_id" to sourceId,
                    "opening_balance" to balance.physical(sourceId),
                    "closing_app_balance" to null,
                    "closing_actual_balance" to null,
                    "delta" to null
                )
            )
            audit.record("session", sessionId, "add_source", "Thêm nguồn vào phiên", null, null, now)
        }
    }

    fun cancelActiveSession(sessionId: String, reason: String? = null, now: String = Time.nowIso()) {
        val session = require(sessionId)
        if (session.status != "active") throw DomainException("Chỉ hủy được phiên đang chạy.")
        val orders = db.queryLong(
            "SELECT COUNT(*) AS c FROM session_orders WHERE session_id = ? AND deleted_at IS NULL",
            listOf(sessionId)
        )
        val linked = db.queryLong(
            "SELECT COUNT(*) AS c FROM entries WHERE session_id = ? OR during_session_id = ?",
            listOf(sessionId, sessionId)
        )
        if (orders > 0L || linked > 0L) {
            throw DomainException("Phiên đang có dữ liệu. Hãy chốt phiên thay vì hủy.")
        }
        db.transaction {
            db.update(
                "work_sessions",
                linkedMapOf("status" to "cancelled", "ended_at" to now, "deleted_at" to now),
                "id = ?",
                listOf(sessionId)
            )
            audit.record("session", sessionId, "cancel_session", "Hủy phiên ${reason ?: ""}", null, null, now)
        }
    }

    /** Live reconciliation table for an active session. */
    fun liveProof(sessionId: String): List<SessionProofRow> {
        val session = require(sessionId)
        return sessionSources(sessionId).map { row ->
            val app = balance.physical(row.sourceId)
            val actual = if (session.status == "active") null else row.closingActualBalance
            SessionProofRow(
                sourceId = row.sourceId,
                sourceName = sources.find(row.sourceId)?.name ?: row.sourceId,
                openingBalance = row.openingBalance,
                appBalance = app,
                actualBalance = actual,
                delta = actual?.minus(app)
            )
        }
    }

    fun isSourceInActiveSession(sourceId: String): Boolean =
        db.queryLong(
            """
            SELECT COUNT(*) AS c FROM session_sources ss
            JOIN work_sessions ws ON ws.id = ss.session_id
            WHERE ws.status = 'active' AND ss.source_id = ?
            """.trimIndent(),
            listOf(sourceId)
        ) > 0

    fun spfSourceId(): String = sources.systemSource()?.id ?: Seed.SPF_ID
}

data class SessionProofRow(
    val sourceId: String,
    val sourceName: String,
    val openingBalance: Long,
    val appBalance: Long,
    val actualBalance: Long?,
    val delta: Long?
)
