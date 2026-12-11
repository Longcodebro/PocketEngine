package com.pocketengine.core.f02

import com.pocketengine.core.db.DbRow
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.queryLong
import com.pocketengine.core.db.queryOne

data class Fund(
    val id: String,
    val name: String,
    val storageSourceId: String,
    val note: String?,
    val isArchived: Boolean,
    val archivedAt: String?,
    val createdAt: String
) {
    companion object {
        fun from(row: DbRow) = Fund(
            id = row.string("id"),
            name = row.string("name"),
            storageSourceId = row.string("storage_source_id"),
            note = row.stringOrNull("note"),
            isArchived = row.bool("is_archived"),
            archivedAt = row.stringOrNull("archived_at"),
            createdAt = row.string("created_at")
        )
    }
}

/** Fund balance is always derived: Σ fund_operations.fund_delta (SPEC G02). */
class FundRepository(private val db: SqlDatabase) {

    fun fundBalance(fundId: String): Long =
        db.queryLong(
            "SELECT COALESCE(SUM(fund_delta), 0) AS total FROM fund_operations WHERE fund_id = ?",
            listOf(fundId)
        )

    fun lockedBySource(sourceId: String): Long =
        db.queryLong(
            """
            SELECT COALESCE(SUM(fo.fund_delta), 0) AS total
            FROM fund_operations fo
            JOIN funds f ON f.id = fo.fund_id
            WHERE f.storage_source_id = ? AND f.is_archived = 0
            """.trimIndent(),
            listOf(sourceId)
        )

    fun find(id: String): Fund? =
        db.queryOne("SELECT * FROM funds WHERE id = ?", listOf(id))?.let(Fund::from)

    fun require(id: String): Fund =
        find(id) ?: throw com.pocketengine.core.DomainException("Quỹ không tồn tại.")

    fun findAll(includeArchived: Boolean = false): List<Fund> {
        val sql = if (includeArchived) {
            "SELECT * FROM funds ORDER BY created_at"
        } else {
            "SELECT * FROM funds WHERE is_archived = 0 ORDER BY created_at"
        }
        return db.query(sql).map(Fund::from)
    }

    fun findBySource(sourceId: String): List<Fund> =
        db.query(
            "SELECT * FROM funds WHERE storage_source_id = ? AND is_archived = 0 ORDER BY created_at",
            listOf(sourceId)
        ).map(Fund::from)

    /** Case-insensitive for Vietnamese: SQLite LOWER() only folds ASCII. */
    fun nameExists(name: String, excludeId: String? = null): Boolean {
        val target = name.trim().lowercase()
        return db.query("SELECT id, name FROM funds WHERE is_archived = 0")
            .any { row ->
                row.string("id") != excludeId && row.string("name").trim().lowercase() == target
            }
    }
}
