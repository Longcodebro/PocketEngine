package com.pocketengine.core.f04

import com.pocketengine.core.DomainException
import com.pocketengine.core.db.AuditLog
import com.pocketengine.core.db.Seed
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.insert
import com.pocketengine.core.db.queryLong
import com.pocketengine.core.db.update
import com.pocketengine.core.util.Ids
import com.pocketengine.core.util.Time

/** Tag CRUD and the single archive path (SPEC F04). */
class TagService(
    private val db: SqlDatabase,
    private val audit: AuditLog
) {

    private val repository = TagRepository(db)

    fun list(flow: String? = null): List<Tag> = repository.findAll(flow)

    fun listAll(): List<Tag> = repository.findAll(includeArchived = true)

    fun find(id: String): Tag? = repository.find(id)

    fun createTag(name: String, flow: String, color: String, now: String = Time.nowIso()): Tag {
        val trimmed = validateName(name, flow)
        validateColor(color)
        if (repository.nameExists(trimmed, flow)) throw DomainException("Tag \"$trimmed\" đã tồn tại.")
        val id = Ids.next("tag")
        db.transaction {
            db.insert(
                "tags",
                linkedMapOf(
                    "id" to id,
                    "name" to trimmed,
                    "flow" to flow,
                    "color" to color,
                    "is_default" to 0,
                    "is_archived" to 0,
                    "created_at" to now
                )
            )
            audit.record("tag", id, "create", "Tạo tag $trimmed", null, null, now)
        }
        return repository.find(id)!!
    }

    fun updateTag(id: String, name: String, color: String, now: String = Time.nowIso()): Tag {
        val tag = repository.find(id) ?: throw DomainException("Tag không tồn tại.")
        val trimmed = validateName(name, tag.flow)
        validateColor(color)
        if (repository.nameExists(trimmed, tag.flow, excludeId = id)) {
            throw DomainException("Tag \"$trimmed\" đã tồn tại.")
        }
        db.transaction {
            db.update("tags", linkedMapOf("name" to trimmed, "color" to color), "id = ?", listOf(id))
            audit.record("tag", id, "update", "Sửa tag $trimmed", null, null, now)
        }
        return repository.find(id)!!
    }

    /** The only delete path for tags: archive and move entries to the flow default. */
    fun archiveTag(id: String, now: String = Time.nowIso()) {
        val tag = repository.find(id) ?: throw DomainException("Tag không tồn tại.")
        if (Seed.systemTags.contains(id) || tag.isDefault) throw DomainException("Không thể xóa tag hệ thống.")
        if (tag.isArchived) throw DomainException("Tag đã được lưu trữ.")

        val fallback = repository.defaultTagId(tag.flow)
        db.transaction {
            val wrongFlow = db.queryLong(
                "SELECT COUNT(*) AS c FROM entries WHERE tag_id = ? AND kind <> ?",
                listOf(id, tag.flow)
            )
            if (wrongFlow > 0) throw DomainException("Dữ liệu tag không nhất quán, không thể lưu trữ.")

            db.execute(
                "UPDATE entries SET tag_id = ? WHERE tag_id = ? AND deleted_at IS NULL AND kind = ?",
                listOf(fallback, id, tag.flow)
            )
            db.update("tags", linkedMapOf("is_archived" to 1), "id = ?", listOf(id))
            audit.record("tag", id, "archive_tag", "Lưu trữ tag ${tag.name}", null, null, now)
        }
    }

    private fun validateName(name: String, flow: String): String {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) throw DomainException("Hãy nhập tên tag.")
        if (flow !in setOf("expense", "income")) throw DomainException("Loại tag không hợp lệ.")
        return trimmed
    }

    private fun validateColor(color: String) {
        if (!Regex("^#[0-9A-Fa-f]{6}$").matches(color)) throw DomainException("Mã màu không hợp lệ.")
    }
}
