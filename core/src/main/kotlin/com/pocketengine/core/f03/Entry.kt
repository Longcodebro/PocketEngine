package com.pocketengine.core.f03

import com.pocketengine.core.db.DbRow
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.queryOne

data class Entry(
    val id: String,
    val kind: String,
    val name: String,
    val amount: Long,
    val sourceId: String?,
    val destinationSourceId: String?,
    val tagId: String?,
    val photoUri: String?,
    val isNonCash: Boolean,
    val isVehicleCost: Boolean,
    val sessionId: String?,
    val duringSessionId: String?,
    val incomeType: String?,
    val debtMovementId: String?,
    val isDebtPrincipal: Boolean,
    val businessDay: String,
    val createdAt: String,
    val deletedAt: String?
) {
    val isDeleted: Boolean get() = deletedAt != null
    val isTransfer: Boolean get() = kind == "transfer"

    companion object {
        fun from(row: DbRow) = Entry(
            id = row.string("id"),
            kind = row.string("kind"),
            name = row.string("name"),
            amount = row.long("amount"),
            sourceId = row.stringOrNull("source_id"),
            destinationSourceId = row.stringOrNull("destination_source_id"),
            tagId = row.stringOrNull("tag_id"),
            photoUri = row.stringOrNull("photo_uri"),
            isNonCash = row.bool("is_non_cash"),
            isVehicleCost = row.bool("is_vehicle_cost"),
            sessionId = row.stringOrNull("session_id"),
            duringSessionId = row.stringOrNull("during_session_id"),
            incomeType = row.stringOrNull("income_type"),
            debtMovementId = row.stringOrNull("debt_movement_id"),
            isDebtPrincipal = row.bool("is_debt_principal"),
            businessDay = row.string("business_day"),
            createdAt = row.string("created_at"),
            deletedAt = row.stringOrNull("deleted_at")
        )
    }
}

class EntryRepository(private val db: SqlDatabase) {

    fun find(id: String): Entry? =
        db.queryOne("SELECT * FROM entries WHERE id = ?", listOf(id))?.let(Entry::from)

    fun require(id: String): Entry =
        find(id) ?: throw com.pocketengine.core.DomainException("Giao dịch không tồn tại.")

    fun recent(limit: Int = 15): List<Entry> =
        db.query(
            "SELECT * FROM entries WHERE deleted_at IS NULL " +
                "ORDER BY business_day DESC, created_at DESC LIMIT ?",
            listOf(limit)
        ).map(Entry::from)

    fun inRange(fromDay: String, toDay: String, includeTrash: Boolean = false): List<Entry> {
        val sql = buildString {
            append("SELECT * FROM entries WHERE business_day BETWEEN ? AND ?")
            if (!includeTrash) append(" AND deleted_at IS NULL")
            append(" ORDER BY business_day DESC, created_at DESC")
        }
        return db.query(sql, listOf(fromDay, toDay)).map(Entry::from)
    }

    fun trash(): List<Entry> =
        db.query("SELECT * FROM entries WHERE deleted_at IS NOT NULL ORDER BY deleted_at DESC")
            .map(Entry::from)

    fun byTag(tagGroup: String, fromDay: String, toDay: String): List<Entry> =
        db.query(
            """
            SELECT e.* FROM entries e
            LEFT JOIN tags t ON t.id = e.tag_id
            WHERE e.deleted_at IS NULL AND e.business_day BETWEEN ? AND ?
              AND (e.tag_id = ? OR e.tag_id IS NULL OR t.is_archived = 1)
            ORDER BY e.business_day DESC, e.created_at DESC
            """.trimIndent(),
            listOf(fromDay, toDay, tagGroup)
        ).map(Entry::from)
}
