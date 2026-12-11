package com.pocketengine.core.f06

import com.pocketengine.core.DomainException
import com.pocketengine.core.db.AuditLog
import com.pocketengine.core.db.Seed
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.update
import com.pocketengine.core.f03.Entry
import com.pocketengine.core.f03.EntryService
import com.pocketengine.core.util.Time

/** Hub shift pay: confirmed the next day, corrected by reversal (SPEC F06, G18). */
class HubService(
    private val db: SqlDatabase,
    private val sessions: SessionService,
    private val entries: EntryService,
    private val audit: AuditLog
) {

    fun confirmHub(
        sessionId: String,
        amount: Long,
        now: String = Time.nowIso(),
        today: String = Time.today()
    ): WorkSession {
        if (sessions.active() != null) {
            throw DomainException("Hãy chốt phiên đang chạy trước khi xác nhận tiền ca Hub.")
        }
        val session = sessions.require(sessionId)
        if (session.status != "completed") throw DomainException("Chỉ xác nhận được phiên đã chốt.")
        if (session.hubStatus !in setOf("pending", "confirmed")) {
            throw DomainException("Phiên này không có tiền ca Hub chờ nhận.")
        }
        if (amount <= 0) throw DomainException("Số tiền phải lớn hơn 0.")

        db.transaction {
            if (session.hubStatus == "confirmed") {
                session.hubIncomeEntryId?.let { entries.softDeleteForModule(it, now) }
                audit.record("session", sessionId, "hub_cancel", "Hủy tiền ca Hub cũ", null, null, now)
            }
            val spf = sessions.spfSourceId()
            val entry = entries.addEntry(
                kind = "income",
                name = "Tiền ca Hub",
                amount = amount,
                sourceId = spf,
                tagId = Seed.TAG_INC_OTHER,
                businessDay = today,
                incomeType = "hub_payout",
                sessionId = sessionId,
                now = now
            )
            db.update(
                "work_sessions",
                linkedMapOf(
                    "hub_status" to "confirmed",
                    "hub_expected_amount" to (session.hubExpectedAmount ?: amount),
                    "hub_confirmed_amount" to amount,
                    "hub_income_entry_id" to entry.id,
                    "hub_confirmed_at" to now
                ),
                "id = ?",
                listOf(sessionId)
            )
            audit.record("session", sessionId, "hub_confirm", "Xác nhận tiền ca Hub", null, amount, now)
        }
        return sessions.require(sessionId)
    }

    fun cancelHub(
        sessionId: String,
        reason: String? = null,
        now: String = Time.nowIso()
    ): WorkSession {
        if (sessions.active() != null) {
            throw DomainException("Hãy chốt phiên đang chạy trước khi hủy tiền ca Hub.")
        }
        val session = sessions.require(sessionId)
        if (session.hubStatus != "confirmed") throw DomainException("Chưa có tiền ca Hub đã xác nhận.")

        db.transaction {
            session.hubIncomeEntryId?.let { entries.softDeleteForModule(it, now) }
            db.update(
                "work_sessions",
                linkedMapOf(
                    "hub_status" to "cancelled",
                    "hub_confirmed_amount" to null,
                    "hub_income_entry_id" to null,
                    "hub_confirmed_at" to null
                ),
                "id = ?",
                listOf(sessionId)
            )
            audit.record("session", sessionId, "hub_cancel", "Hủy tiền ca Hub ${reason ?: ""}", null, null, now)
        }
        return sessions.require(sessionId)
    }

    fun hubEntry(sessionId: String): Entry? {
        val session = sessions.require(sessionId)
        val entryId = session.hubIncomeEntryId ?: return null
        return entries.find(entryId)
    }

    fun pendingHubSessions(): List<WorkSession> =
        db.query("SELECT * FROM work_sessions WHERE hub_status = 'pending' ORDER BY started_at DESC")
            .map(WorkSession::from)
}
