package com.pocketengine.core.f04

import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.queryLong
import com.pocketengine.core.db.queryOne

data class TagStat(
    val groupId: String,
    val name: String,
    val color: String,
    val total: Long,
    val count: Long,
    val isOtherGroup: Boolean = false
)

data class TagStatsResult(val stats: List<TagStat>, val total: Long, val count: Long)

/**
 * Tag statistics and the matching entry list share one definition of the
 * "Khác" bucket (SPEC F04, fix for old bug 5.9).
 */
class TagStats(private val db: SqlDatabase) {

    fun tagStats(flow: String, fromDay: String, toDay: String): TagStatsResult {
        val otherTag = db.queryOne(
            "SELECT id FROM tags WHERE flow = ? AND is_default = 1", listOf(flow)
        )?.string("id")

        val rows = db.query(
            """
            SELECT e.tag_id AS tag_id, t.name AS tag_name, t.color AS tag_color,
                   t.is_archived AS tag_archived, SUM(e.amount) AS total, COUNT(*) AS c
            FROM entries e
            LEFT JOIN tags t ON t.id = e.tag_id
            WHERE e.kind = ? AND e.deleted_at IS NULL AND e.is_debt_principal = 0
              AND e.business_day BETWEEN ? AND ?
            GROUP BY e.tag_id
            """.trimIndent(),
            listOf(flow, fromDay, toDay)
        )

        val otherTotal = rows.filter { row ->
            val tagId = row.stringOrNull("tag_id")
            tagId == null || row.bool("tag_archived") || tagId == otherTag
        }.sumOf { it.long("total") }
        val otherCount = rows.filter { row ->
            val tagId = row.stringOrNull("tag_id")
            tagId == null || row.bool("tag_archived") || tagId == otherTag
        }.sumOf { it.long("c") }

        val buckets = LinkedHashMap<String, TagStat>()
        rows.forEach { row ->
            val tagId = row.stringOrNull("tag_id")
            val archived = row.bool("tag_archived")
            if (tagId == null || archived || tagId == otherTag) return@forEach
            buckets[tagId] = TagStat(
                groupId = tagId,
                name = row.string("tag_name"),
                color = row.string("tag_color"),
                total = row.long("total"),
                count = row.long("c")
            )
        }
        if (otherCount > 0 || otherTag != null) {
            val otherRow = db.queryOne("SELECT * FROM tags WHERE id = ?", listOf(otherTag))
            buckets[if (otherTag != null) otherTag else "other"] = TagStat(
                groupId = if (otherTag != null) otherTag else "other",
                name = otherRow?.string("name") ?: "Khác",
                color = otherRow?.string("color") ?: "#94A3B8",
                total = otherTotal,
                count = otherCount,
                isOtherGroup = true
            )
        }

        val sorted = buckets.values.sortedWith(compareByDescending<TagStat> { it.total }.thenBy { it.name })
        return TagStatsResult(sorted, sorted.sumOf { it.total }, sorted.sumOf { it.count })
    }

    /** Entry list for a tag group; same rules as [tagStats] so numbers always match. */
    fun listEntriesByTag(flow: String, groupId: String, fromDay: String, toDay: String): List<com.pocketengine.core.f03.Entry> {
        val otherTag = db.queryOne(
            "SELECT id FROM tags WHERE flow = ? AND is_default = 1", listOf(flow)
        )?.string("id")

        val rows = db.query(
            """
            SELECT e.* FROM entries e
            LEFT JOIN tags t ON t.id = e.tag_id
            WHERE e.kind = ? AND e.deleted_at IS NULL AND e.is_debt_principal = 0
              AND e.business_day BETWEEN ? AND ?
              AND (e.tag_id = ? OR e.tag_id IS NULL OR t.is_archived = 1)
            ORDER BY e.business_day DESC, e.created_at DESC
            """.trimIndent(),
            listOf(flow, fromDay, toDay, groupId)
        )
        return rows.map { com.pocketengine.core.f03.Entry.from(it) }
    }

    fun entryCountInRange(flow: String, fromDay: String, toDay: String): Long =
        db.queryLong(
            "SELECT COUNT(*) AS c FROM entries WHERE kind = ? AND deleted_at IS NULL " +
                "AND is_debt_principal = 0 AND business_day BETWEEN ? AND ?",
            listOf(flow, fromDay, toDay)
        )
}
