package com.pocketengine.core.db

import com.pocketengine.core.util.Ids
import com.pocketengine.core.util.Time

/** Everything that changes money must run inside [SqlDatabase.transaction]. */
inline fun <T> SqlDatabase.atomic(crossinline block: () -> T): T = transaction { block() }

/**
 * Append-only audit trail (SPEC G10). One row per money-changing action.
 */
class AuditLog(private val db: SqlDatabase) {

    fun record(
        entityType: String,
        entityId: String,
        action: String,
        summary: String,
        amountBefore: Long? = null,
        amountAfter: Long? = null,
        at: String = Time.nowIso()
    ) {
        db.insert(
            "audit_events",
            linkedMapOf(
                "id" to Ids.next("aud"),
                "entity_type" to entityType,
                "entity_id" to entityId,
                "action" to action,
                "summary" to summary,
                "amount_before" to amountBefore,
                "amount_after" to amountAfter,
                "created_at" to at
            )
        )
    }

    fun count(): Long = db.queryLong("SELECT COUNT(*) AS c FROM audit_events")
}
