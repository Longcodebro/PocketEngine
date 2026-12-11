package com.pocketengine.core.f03

import com.pocketengine.core.DomainException
import com.pocketengine.core.db.AuditLog
import com.pocketengine.core.db.DbRow
import com.pocketengine.core.db.SettingsStore
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.insert
import com.pocketengine.core.db.queryLong
import com.pocketengine.core.db.queryOne
import com.pocketengine.core.db.update
import com.pocketengine.core.f01.BalanceQuery
import com.pocketengine.core.f01.MoneySourceRepository
import com.pocketengine.core.f04.TagRepository
import com.pocketengine.core.util.Ids
import com.pocketengine.core.util.Time

/**
 * Entry (expense / income / transfer) rules from SPEC F03.
 * Wrong data is fixed with reversal postings, never by edits (G04).
 */
class EntryService(
    private val db: SqlDatabase,
    private val balance: BalanceQuery,
    private val settings: SettingsStore,
    private val audit: AuditLog,
    private val tags: TagRepository = TagRepository(db)
) {

    private val sources = MoneySourceRepository(db)
    private val guard = com.pocketengine.core.f01.MoneyGuard(db, balance, settings)
    private val repository = EntryRepository(db)
    private val reversal = EntryReversal(db, balanceReverse = { id -> balance.physical(id) }, sources = sources)

    fun find(id: String): Entry? = repository.find(id)

    fun require(id: String): Entry = repository.require(id)

    fun recent(limit: Int = 15): List<Entry> = repository.recent(limit)

    fun inRange(fromDay: String, toDay: String, includeTrash: Boolean = false): List<Entry> =
        repository.inRange(fromDay, toDay, includeTrash)

    fun trash(): List<Entry> = repository.trash()

    fun addEntry(
        kind: String,
        name: String,
        amount: Long,
        sourceId: String?,
        destinationSourceId: String? = null,
        tagId: String? = null,
        photoUri: String? = null,
        businessDay: String = Time.today(),
        isVehicleCost: Boolean = false,
        duringSessionId: String? = null,
        incomeType: String? = null,
        isDebtPrincipal: Boolean = false,
        sessionId: String? = null,
        isNonCash: Boolean = false,
        now: String = Time.nowIso()
    ): Entry {
        val trimmed = validate(kind, name, amount, sourceId, destinationSourceId, tagId, businessDay, isVehicleCost, isNonCash)
        if (duringSessionId != null) validateDuringSession(duringSessionId, sourceId)
        val resolvedIncomeType = when {
            kind != "income" -> null
            incomeType != null -> incomeType
            else -> "manual"
        }

        val id = Ids.next("ent")
        db.transaction {
            // Balance checks happen inside the transaction, right before writing.
            if (!isNonCash && sourceId != null) {
                when (kind) {
                    "expense", "transfer" -> guard.requireSpendable(sourceId, amount)
                    "income" -> guard.requirePhysicalDelta(sourceId, amount)
                }
            }
            db.insert(
                "entries",
                linkedMapOf(
                    "id" to id,
                    "kind" to kind,
                    "name" to trimmed,
                    "amount" to amount,
                    "source_id" to sourceId,
                    "destination_source_id" to destinationSourceId,
                    "tag_id" to if (kind == "transfer") null else tagId,
                    "photo_uri" to photoUri,
                    "is_non_cash" to if (isNonCash) 1 else 0,
                    "is_vehicle_cost" to if (isVehicleCost && kind == "expense") 1 else 0,
                    "session_id" to sessionId,
                    "during_session_id" to duringSessionId,
                    "income_type" to resolvedIncomeType,
                    "debt_movement_id" to null,
                    "is_debt_principal" to if (isDebtPrincipal) 1 else 0,
                    "business_day" to businessDay,
                    "created_at" to now,
                    "deleted_at" to null
                )
            )
            if (!isNonCash && sourceId != null) {
                when (kind) {
                    "expense" -> post(sourceId, -amount, id, businessDay, now)
                    "income" -> post(sourceId, amount, id, businessDay, now)
                    "transfer" -> {
                        post(sourceId, -amount, id, businessDay, now)
                        post(destinationSourceId!!, amount, id, businessDay, now)
                    }
                }
            }
            audit.record("entry", id, "create", "Thêm giao dịch $trimmed", null, amount, now)
        }
        return repository.require(id)
    }

    fun updateEntry(
        id: String,
        kind: String,
        name: String,
        amount: Long,
        sourceId: String?,
        destinationSourceId: String? = null,
        tagId: String? = null,
        photoUri: String? = null,
        businessDay: String = Time.today(),
        isVehicleCost: Boolean = false,
        now: String = Time.nowIso()
    ): Entry {
        val existing = repository.require(id)
        if (existing.isDeleted) throw DomainException("Giao dịch đã nằm trong thùng rác.")
        if (existing.sessionId != null || existing.debtMovementId != null ||
            existing.incomeType == "hub_payout" || existing.incomeType == "debt_payment"
        ) {
            throw DomainException("Giao dịch này chỉ sửa được ở màn hình tương ứng.")
        }
        if (existing.duringSessionId != null && sessionStatus(existing.duringSessionId) != "active") {
            throw DomainException("Phiên đã chốt. Hãy dùng chức năng sửa số dư cuối ca của phiên.")
        }
        val trimmed = validate(kind, name, amount, sourceId, destinationSourceId, tagId, businessDay, isVehicleCost, false)
        val oldAmount = existing.amount

        db.transaction {
            reversal.reverseEffective(id, now)
            when (kind) {
                "expense", "transfer" -> guard.requireSpendable(sourceId!!, amount)
                "income" -> guard.requirePhysicalDelta(sourceId!!, amount)
            }
            when (kind) {
                "expense" -> post(sourceId!!, -amount, id, businessDay, now)
                "income" -> post(sourceId!!, amount, id, businessDay, now)
                "transfer" -> {
                    post(sourceId!!, -amount, id, businessDay, now)
                    post(destinationSourceId!!, amount, id, businessDay, now)
                }
            }
            db.update(
                "entries",
                linkedMapOf(
                    "kind" to kind,
                    "name" to trimmed,
                    "amount" to amount,
                    "source_id" to sourceId,
                    "destination_source_id" to destinationSourceId,
                    "tag_id" to if (kind == "transfer") null else tagId,
                    "photo_uri" to photoUri,
                    "is_vehicle_cost" to if (isVehicleCost && kind == "expense") 1 else 0,
                    "business_day" to businessDay
                ),
                "id = ?",
                listOf(id)
            )
            audit.record("entry", id, "update", "Sửa giao dịch $trimmed", oldAmount, amount, now)
        }
        return repository.require(id)
    }

    fun moveEntryToTrash(id: String, now: String = Time.nowIso()) {
        val entry = repository.require(id)
        if (entry.isDeleted) throw DomainException("Giao dịch đã nằm trong thùng rác.")
        if (entry.sessionId != null || entry.debtMovementId != null ||
            entry.incomeType == "hub_payout" || entry.incomeType == "debt_payment"
        ) {
            throw DomainException("Giao dịch này chỉ xóa được ở màn hình tương ứng.")
        }
        if (entry.duringSessionId != null && sessionStatus(entry.duringSessionId) != "active") {
            throw DomainException("Phiên đã chốt. Hãy dùng chức năng sửa số dư cuối ca của phiên.")
        }
        db.transaction {
            reversal.reverseEffective(id, now)
            db.update("entries", linkedMapOf("deleted_at" to now), "id = ?", listOf(id))
            audit.record("entry", id, "delete", "Xóa giao dịch ${entry.name}", entry.amount, null, now)
        }
    }

    fun restoreEntry(id: String, now: String = Time.nowIso()) {
        val entry = repository.require(id)
        if (!entry.isDeleted) throw DomainException("Giao dịch chưa bị xóa.")
        val tag = entry.tagId?.let { tags.find(it) }
        val newTagId = when {
            tag == null -> null
            tag.isArchived -> tags.defaultTagId(tag.flow)
            else -> tag.id
        }
        db.transaction {
            reversal.reverseEffective(id, now)
            db.update(
                "entries",
                linkedMapOf("deleted_at" to null, "tag_id" to newTagId),
                "id = ?",
                listOf(id)
            )
            audit.record("entry", id, "restore", "Khôi phục giao dịch ${entry.name}", entry.amount, entry.amount, now)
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
    ): Entry = addEntry(
        kind = kind,
        name = name,
        amount = amount,
        sourceId = sourceId,
        tagId = tagId,
        businessDay = businessDay,
        isVehicleCost = isVehicleCost,
        duringSessionId = sessionId,
        now = now
    )

    /**
     * Soft delete used by owner modules (F05/F06), because G09 blocks their
     * entries from the normal F03 path. Reverses postings, never deletes rows.
     */
    fun softDeleteForModule(entryId: String, now: String = Time.nowIso()) {
        val entry = repository.require(entryId)
        if (entry.isDeleted) return
        db.transaction {
            reversal.reverseEffective(entryId, now)
            db.update("entries", linkedMapOf("deleted_at" to now), "id = ?", listOf(entryId))
            audit.record("entry", entryId, "delete", "Xóa giao dịch ${entry.name}", entry.amount, null, now)
        }
    }

    /** Used by F05/F06 to attach their entries without re-validating user input twice. */
    fun setDebtMovement(entryId: String, movementId: String) {
        db.update("entries", linkedMapOf("debt_movement_id" to movementId), "id = ?", listOf(entryId))
    }

    // ---------- validation ----------

    private fun validate(
        kind: String,
        name: String,
        amount: Long,
        sourceId: String?,
        destinationSourceId: String?,
        tagId: String?,
        businessDay: String,
        isVehicleCost: Boolean,
        isNonCash: Boolean
    ): String {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) throw DomainException("Hãy nhập tên giao dịch.")
        if (amount <= 0) throw DomainException("Số tiền phải lớn hơn 0.")
        if (!Time.isValidDay(businessDay)) throw DomainException("Ngày ghi sổ không hợp lệ.")
        if (Time.isFuture(businessDay)) throw DomainException("Ngày ghi sổ không được ở tương lai.")
        if (kind !in setOf("expense", "income", "transfer")) throw DomainException("Loại giao dịch không hợp lệ.")

        if (sourceId == null) {
            if (!isNonCash) throw DomainException("Hãy chọn nguồn tiền.")
        } else {
            val source = sources.find(sourceId)
            if (source == null || source.isArchived) throw DomainException("Nguồn tiền không hợp lệ.")
        }

        if (kind == "transfer") {
            if (destinationSourceId == null) throw DomainException("Hãy chọn nguồn nhận tiền.")
            if (destinationSourceId == sourceId) throw DomainException("Hai nguồn chuyển tiền phải khác nhau.")
            val destination = sources.find(destinationSourceId)
            if (destination == null || destination.isArchived) throw DomainException("Nguồn nhận tiền không hợp lệ.")
            if (isVehicleCost) throw DomainException("Chuyển khoản không phải chi phí chạy xe.")
        }

        if (tagId != null) {
            val tag = tags.find(tagId)
            if (tag == null || tag.isArchived) throw DomainException("Tag không hợp lệ.")
            val expectedFlow = if (kind == "expense") "expense" else "income"
            if (kind != "transfer" && tag.flow != expectedFlow) {
                throw DomainException("Tag không đúng loại thu hoặc chi.")
            }
        }
        return trimmed
    }

    private fun validateDuringSession(sessionId: String, sourceId: String?) {
        val status = sessionStatus(sessionId)
        if (status != "active") throw DomainException("Phiên không ở trạng thái đang chạy.")
        val exists = db.queryLong(
            "SELECT COUNT(*) AS c FROM session_sources WHERE session_id = ? AND source_id = ?",
            listOf(sessionId, sourceId)
        )
        if (exists == 0L) throw DomainException("Nguồn tiền không nằm trong phiên này.")
    }

    private fun sessionStatus(sessionId: String): String? =
        db.queryOne("SELECT status FROM work_sessions WHERE id = ?", listOf(sessionId))?.string("status")

    private fun post(sourceId: String, delta: Long, entryId: String, day: String, now: String) {
        db.insert(
            "ledger_postings",
            linkedMapOf(
                "id" to Ids.next("pst"),
                "source_id" to sourceId,
                "delta" to delta,
                "reason" to "entry",
                "entry_id" to entryId,
                "ref_type" to "entry",
                "ref_id" to entryId,
                "reverses_posting_id" to null,
                "business_day" to day,
                "created_at" to now
            )
        )
    }
}

/** Appends reversal postings for whatever is currently effective (G04). */
class EntryReversal(
    private val db: SqlDatabase,
    private val balanceReverse: (String) -> Long,
    private val sources: MoneySourceRepository
) {

    fun effectivePostings(entryId: String): List<DbRow> {
        val reversed = db.query(
            "SELECT reverses_posting_id FROM ledger_postings WHERE reverses_posting_id IS NOT NULL"
        ).mapNotNull { it.stringOrNull("reverses_posting_id") }.toSet()
        return db.query("SELECT * FROM ledger_postings WHERE entry_id = ? ORDER BY created_at", listOf(entryId))
            .filter { !reversed.contains(it.string("id")) }
    }

    fun reverseEffective(entryId: String, now: String) {
        effectivePostings(entryId).forEach { posting ->
            val sourceId = posting.string("source_id")
            val delta = -posting.long("delta")
            if (delta < 0) {
                val source = sources.require(sourceId)
                if (!source.allowNegative && balanceReverse(sourceId) + delta < 0) {
                    throw DomainException("${source.name} không đủ tiền để hoàn tác giao dịch.")
                }
            }
            db.insert(
                "ledger_postings",
                linkedMapOf(
                    "id" to Ids.next("pst"),
                    "source_id" to sourceId,
                    "delta" to delta,
                    "reason" to "entry_reversal",
                    "entry_id" to entryId,
                    "ref_type" to "entry",
                    "ref_id" to entryId,
                    "reverses_posting_id" to posting.string("id"),
                    "business_day" to posting.string("business_day"),
                    "created_at" to now
                )
            )
        }
    }
}
