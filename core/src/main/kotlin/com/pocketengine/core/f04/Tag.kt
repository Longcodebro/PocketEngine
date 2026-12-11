package com.pocketengine.core.f04

import com.pocketengine.core.db.DbRow
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.queryOne

data class Tag(
    val id: String,
    val name: String,
    val flow: String,
    val color: String,
    val isDefault: Boolean,
    val isArchived: Boolean,
    val createdAt: String
) {
    companion object {
        fun from(row: DbRow) = Tag(
            id = row.string("id"),
            name = row.string("name"),
            flow = row.string("flow"),
            color = row.string("color"),
            isDefault = row.bool("is_default"),
            isArchived = row.bool("is_archived"),
            createdAt = row.string("created_at")
        )
    }
}

class TagRepository(private val db: SqlDatabase) {

    fun findAll(flow: String? = null, includeArchived: Boolean = false): List<Tag> {
        val parts = mutableListOf<String>()
        val args = mutableListOf<Any?>()
        if (!includeArchived) parts.add("is_archived = 0")
        if (flow != null) {
            parts.add("flow = ?")
            args.add(flow)
        }
        val where = if (parts.isEmpty()) "" else " WHERE " + parts.joinToString(" AND ")
        return db.query("SELECT * FROM tags$where ORDER BY name", args).map(Tag::from)
    }

    fun find(id: String): Tag? =
        db.queryOne("SELECT * FROM tags WHERE id = ?", listOf(id))?.let(Tag::from)

    /** All tags including archived (used to resolve history rows). */
    fun findAny(id: String): Tag? = find(id)

    fun requireActive(id: String): Tag? {
        val tag = find(id) ?: return null
        return if (tag.isArchived) null else tag
    }

    fun defaultTagId(flow: String): String =
        db.queryOne("SELECT id FROM tags WHERE flow = ? AND is_default = 1", listOf(flow))!!.string("id")

    fun defaultTag(flow: String): Tag = find(defaultTagId(flow))!!

    fun nameExists(name: String, flow: String, excludeId: String? = null): Boolean {
        val target = name.trim().lowercase()
        return db.query("SELECT id, name FROM tags WHERE flow = ?", listOf(flow))
            .any { row ->
                row.string("id") != excludeId && row.string("name").trim().lowercase() == target
            }
    }
}
