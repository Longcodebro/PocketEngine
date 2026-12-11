package com.pocketengine.core.f01

import com.pocketengine.core.DomainException
import com.pocketengine.core.db.AuditLog
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.insert
import com.pocketengine.core.db.queryOne
import com.pocketengine.core.db.update
import com.pocketengine.core.f02.FundRepository
import com.pocketengine.core.util.Ids
import com.pocketengine.core.util.Time

/** Guards F01 archive against sources used by a running session (owned by F06). */
fun interface ActiveSessionSourceGuard {
    fun isSourceInActiveSession(sourceId: String): Boolean
}

class SourceService(
    private val db: SqlDatabase,
    private val balance: BalanceQuery,
    private val funds: FundRepository,
    private val audit: AuditLog,
    private val sessionGuard: ActiveSessionSourceGuard = ActiveSessionSourceGuard { false }
) {

    private val repository = MoneySourceRepository(db)

    fun list(includeArchived: Boolean = false): List<MoneySource> = repository.findAll(includeArchived)

    fun get(id: String): MoneySource = repository.require(id)

    fun systemSource(): MoneySource = repository.systemSource()
        ?: throw DomainException("Chưa có nguồn SPF.")

    fun createSource(
        name: String,
        type: String,
        initialBalance: Long = 0L,
        allowNegative: Boolean = false,
        now: String = Time.nowIso()
    ): MoneySource {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) throw DomainException("Hãy nhập tên nguồn tiền.")
        if (trimmed.equals("SPF", ignoreCase = true)) throw DomainException("Tên SPF được dành riêng.")
        if (type !in ALLOWED_TYPES) throw DomainException("Loại nguồn tiền không hợp lệ.")
        if (repository.nameExists(trimmed)) throw DomainException("Tên nguồn tiền đã tồn tại.")
        if (!allowNegative && initialBalance < 0) throw DomainException("Nguồn không cho phép số dư âm.")

        val id = Ids.next("src")
        db.transaction {
            db.insert(
                "money_sources",
                linkedMapOf(
                    "id" to id,
                    "name" to trimmed,
                    "type" to type,
                    "allow_negative" to if (allowNegative) 1 else 0,
                    "is_system" to 0,
                    "is_archived" to 0,
                    "archived_at" to null,
                    "sort_order" to repository.nextSortOrder(),
                    "created_at" to now
                )
            )
            if (initialBalance != 0L) {
                db.insert(
                    "ledger_postings",
                    linkedMapOf(
                        "id" to Ids.next("pst"),
                        "source_id" to id,
                        "delta" to initialBalance,
                        "reason" to "opening",
                        "entry_id" to null,
                        "ref_type" to "money_source",
                        "ref_id" to id,
                        "reverses_posting_id" to null,
                        "business_day" to Time.today(),
                        "created_at" to now
                    )
                )
            }
            audit.record(
                "money_source", id, "create", "Tạo nguồn $trimmed", 0, initialBalance, now
            )
        }
        return repository.require(id)
    }

    fun updateSource(
        id: String,
        name: String,
        allowNegative: Boolean,
        now: String = Time.nowIso()
    ): MoneySource {
        val source = repository.require(id)
        if (source.isSystem) throw DomainException("Không thể sửa nguồn hệ thống.")
        val trimmed = name.trim()
        if (trimmed.isEmpty()) throw DomainException("Hãy nhập tên nguồn tiền.")
        if (trimmed.equals("SPF", ignoreCase = true)) throw DomainException("Tên SPF được dành riêng.")
        if (repository.nameExists(trimmed, excludeId = id)) throw DomainException("Tên nguồn tiền đã tồn tại.")
        if (!allowNegative && balance.physical(id) < 0) {
            throw DomainException("Số dư đang âm, không thể tắt cho phép âm.")
        }
        db.transaction {
            db.update(
                "money_sources",
                linkedMapOf("name" to trimmed, "allow_negative" to if (allowNegative) 1 else 0),
                "id = ?",
                listOf(id)
            )
            audit.record("money_source", id, "update", "Sửa nguồn $trimmed", null, null, now)
        }
        return repository.require(id)
    }

    fun archiveSource(id: String, now: String = Time.nowIso()) {
        val source = repository.require(id)
        if (source.isSystem) throw DomainException("Không thể ẩn nguồn hệ thống.")
        if (balance.lockedFund(id) > 0) {
            throw DomainException("Nguồn đang giữ tiền quỹ. Hãy chuyển quỹ sang nguồn khác trước.")
        }
        if (balance.physical(id) != 0L) throw DomainException("Chỉ ẩn được nguồn có số dư bằng 0.")
        if (sessionGuard.isSourceInActiveSession(id)) {
            throw DomainException("Nguồn đang được dùng trong phiên chưa kết thúc.")
        }
        db.transaction {
            db.update(
                "money_sources",
                linkedMapOf("is_archived" to 1, "archived_at" to now),
                "id = ?",
                listOf(id)
            )
            audit.record("money_source", id, "archive", "Ẩn nguồn ${source.name}", null, null, now)
        }
    }

    fun restoreSource(id: String, now: String = Time.nowIso()): MoneySource {
        val source = repository.require(id)
        if (!source.isArchived) throw DomainException("Nguồn tiền đang hoạt động.")
        if (repository.nameExists(source.name, excludeId = id)) throw DomainException("Tên nguồn tiền đã tồn tại.")
        db.transaction {
            db.update(
                "money_sources",
                linkedMapOf("is_archived" to 0, "archived_at" to null),
                "id = ?",
                listOf(id)
            )
            audit.record("money_source", id, "restore", "Khôi phục nguồn ${source.name}", null, null, now)
        }
        return repository.require(id)
    }

    fun exists(id: String): Boolean = repository.find(id) != null

    companion object {
        val ALLOWED_TYPES = setOf("cash", "bank", "ewallet", "deposit")
    }
}
