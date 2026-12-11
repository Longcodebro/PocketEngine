package com.pocketengine.core.f06

import com.pocketengine.core.DomainException
import com.pocketengine.core.db.AuditLog
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.insert
import com.pocketengine.core.db.queryLong
import com.pocketengine.core.db.update
import com.pocketengine.core.f03.Entry
import com.pocketengine.core.f03.EntryService
import com.pocketengine.core.util.Ids
import com.pocketengine.core.util.Time

/** Session order log and in-session entries (SPEC F06). Orders never move money. */
class SessionOrders(
    private val db: SqlDatabase,
    private val sessions: SessionService,
    private val entries: EntryService,
    private val audit: AuditLog
) {

    fun orders(sessionId: String): List<SessionOrder> =
        db.query(
            "SELECT * FROM session_orders WHERE session_id = ? AND deleted_at IS NULL ORDER BY created_at",
            listOf(sessionId)
        ).map(SessionOrder::from)

    fun addSessionOrder(
        sessionId: String,
        orderType: String,
        expectedFee: Long,
        orderRef: String? = null,
        orderCount: Long = 1L,
        note: String? = null,
        now: String = Time.nowIso()
    ): SessionOrder {
        val session = sessions.require(sessionId)
        if (session.status != "active") throw DomainException("Phiên không ở trạng thái đang chạy.")
        if (orderType !in setOf("hub", "parttime")) throw DomainException("Loại đơn không hợp lệ.")
        if (expectedFee <= 0) throw DomainException("Tiền công phải lớn hơn 0.")
        if (orderCount < 1 || orderCount > 5) throw DomainException("Nhóm đơn chỉ gồm 1 đến 5 đơn.")
        val id = Ids.next("sor")
        db.transaction {
            db.insert(
                "session_orders",
                linkedMapOf(
                    "id" to id,
                    "session_id" to sessionId,
                    "order_type" to orderType,
                    "order_ref" to orderRef,
                    "order_count" to orderCount,
                    "expected_fee" to expectedFee,
                    "note" to note,
                    "created_at" to now,
                    "deleted_at" to null
                )
            )
            audit.record("session_order", id, "create", "Thêm đơn vào phiên", null, expectedFee, now)
        }
        return orders(sessionId).first { it.id == id }
    }

    fun deleteSessionOrder(orderId: String, now: String = Time.nowIso()) {
        val row = db.queryLong("SELECT COUNT(*) AS c FROM session_orders WHERE id = ?", listOf(orderId))
        if (row == 0L) throw DomainException("Đơn không tồn tại.")
        val sessionId = db.query("SELECT session_id FROM session_orders WHERE id = ?", listOf(orderId))
            .first().string("session_id")
        val session = sessions.require(sessionId)
        if (session.status != "active") throw DomainException("Phiên không ở trạng thái đang chạy.")
        db.transaction {
            db.update("session_orders", linkedMapOf("deleted_at" to now), "id = ?", listOf(orderId))
            audit.record("session_order", orderId, "delete", "Xóa đơn khỏi phiên", null, null, now)
        }
    }

    fun addDuringSessionEntry(
        sessionId: String,
        kind: String,
        name: String,
        amount: Long,
        sourceId: String,
        tagId: String? = null,
        businessDay: String = Time.today(),
        isVehicleCost: Boolean = false,
        now: String = Time.nowIso()
    ): Entry = entries.addDuringSessionEntry(
        sessionId = sessionId,
        kind = kind,
        name = name,
        amount = amount,
        sourceId = sourceId,
        tagId = tagId,
        businessDay = businessDay,
        isVehicleCost = isVehicleCost,
        now = now
    )

    fun parttimeExpected(sessionId: String): Long =
        db.queryLong(
            "SELECT COALESCE(SUM(expected_fee), 0) AS total FROM session_orders " +
                "WHERE session_id = ? AND order_type = 'parttime' AND deleted_at IS NULL",
            listOf(sessionId)
        )

    fun hubExpected(sessionId: String): Long =
        db.queryLong(
            "SELECT COALESCE(SUM(expected_fee), 0) AS total FROM session_orders " +
                "WHERE session_id = ? AND order_type = 'hub' AND deleted_at IS NULL",
            listOf(sessionId)
        )
}
