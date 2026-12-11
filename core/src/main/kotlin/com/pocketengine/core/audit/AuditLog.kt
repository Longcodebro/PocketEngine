package com.pocketengine.core.audit

import com.pocketengine.core.db.AuditLog
import com.pocketengine.core.db.DbRow
import com.pocketengine.core.db.SqlDatabase

/**
 * Read side of the audit trail. Writes go through [AuditLog] so every
 * money change is recorded in the same transaction (SPEC G10).
 */
class AuditQuery(private val db: SqlDatabase) {

    fun latest(limit: Int = 100): List<DbRow> =
        db.query("SELECT * FROM audit_events ORDER BY created_at DESC, rowid DESC LIMIT ?", listOf(limit))
}

object AuditActions {
    const val CREATE = "create"
    const val UPDATE = "update"
    const val DELETE = "delete"
    const val RESTORE = "restore"
    const val RECONCILE = "reconcile"
}
