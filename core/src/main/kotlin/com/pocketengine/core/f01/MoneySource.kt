package com.pocketengine.core.f01

import com.pocketengine.core.db.DbRow
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.queryLong
import com.pocketengine.core.db.queryOne

data class MoneySource(
    val id: String,
    val name: String,
    val type: String,
    val allowNegative: Boolean,
    val isSystem: Boolean,
    val isArchived: Boolean,
    val archivedAt: String?,
    val sortOrder: Long,
    val createdAt: String
) {
    val isActive: Boolean get() = !isArchived

    companion object {
        fun from(row: DbRow) = MoneySource(
            id = row.string("id"),
            name = row.string("name"),
            type = row.string("type"),
            allowNegative = row.bool("allow_negative"),
            isSystem = row.bool("is_system"),
            isArchived = row.bool("is_archived"),
            archivedAt = row.stringOrNull("archived_at"),
            sortOrder = row.long("sort_order"),
            createdAt = row.string("created_at")
        )
    }
}

class MoneySourceRepository(private val db: SqlDatabase) {

    fun findAll(includeArchived: Boolean = false): List<MoneySource> {
        val sql = if (includeArchived) {
            "SELECT * FROM money_sources ORDER BY sort_order, created_at"
        } else {
            "SELECT * FROM money_sources WHERE is_archived = 0 ORDER BY sort_order, created_at"
        }
        return db.query(sql).map(MoneySource::from)
    }

    fun find(id: String): MoneySource? =
        db.queryOne("SELECT * FROM money_sources WHERE id = ?", listOf(id))?.let(MoneySource::from)

    fun require(id: String): MoneySource =
        find(id) ?: throw com.pocketengine.core.DomainException("Nguồn tiền không tồn tại.")

    fun requireActive(id: String): MoneySource {
        val source = require(id)
        if (source.isArchived) throw com.pocketengine.core.DomainException("Nguồn tiền đã bị ẩn.")
        return source
    }

    /** Case-insensitive for Vietnamese: SQLite LOWER() only folds ASCII. */
    fun nameExists(name: String, excludeId: String? = null): Boolean {
        val target = name.trim().lowercase()
        return db.query("SELECT id, name FROM money_sources WHERE is_archived = 0")
            .any { row ->
                row.string("id") != excludeId && row.string("name").trim().lowercase() == target
            }
    }

    fun systemSource(): MoneySource? =
        db.queryOne("SELECT * FROM money_sources WHERE is_system = 1").let { it?.let(MoneySource::from) }

    fun nextSortOrder(): Long =
        db.queryLong("SELECT COALESCE(MAX(sort_order), 0) AS c FROM money_sources") + 1
}
