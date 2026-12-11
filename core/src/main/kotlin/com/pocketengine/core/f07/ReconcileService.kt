package com.pocketengine.core.f07

import com.pocketengine.core.DomainException
import com.pocketengine.core.db.AuditLog
import com.pocketengine.core.db.DbRow
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.insert
import com.pocketengine.core.f01.BalanceQuery
import com.pocketengine.core.f01.MoneySourceRepository
import com.pocketengine.core.util.Ids
import com.pocketengine.core.util.Time

data class BalanceAdjustment(
    val id: String,
    val sourceId: String,
    val postingId: String,
    val previousBalance: Long,
    val actualBalance: Long,
    val note: String?,
    val createdAt: String
) {
    val delta: Long get() = actualBalance - previousBalance

    companion object {
        fun from(row: DbRow) = BalanceAdjustment(
            id = row.string("id"),
            sourceId = row.string("source_id"),
            postingId = row.string("posting_id"),
            previousBalance = row.long("previous_balance"),
            actualBalance = row.long("actual_balance"),
            note = row.stringOrNull("note"),
            createdAt = row.string("created_at")
        )
    }
}

/** Balance reconciliation: one posting, never an income or expense (SPEC F07). */
class ReconcileService(
    private val db: SqlDatabase,
    private val balance: BalanceQuery,
    private val audit: AuditLog
) {

    private val sources = MoneySourceRepository(db)

    fun reconcileBalance(
        sourceId: String,
        actualBalance: Long,
        note: String? = null,
        now: String = Time.nowIso()
    ): BalanceAdjustment {
        val source = sources.find(sourceId) ?: throw DomainException("Nguồn tiền không tồn tại.")
        if (source.isArchived) throw DomainException("Nguồn tiền đã bị ẩn.")
        val current = balance.physical(sourceId)
        val delta = actualBalance - current
        if (delta == 0L) throw DomainException("Số dư thực tế đã khớp, không cần đối soát.")
        val locked = balance.lockedFund(sourceId)
        if (locked > 0L && actualBalance < locked) {
            throw DomainException("Số dư thực tế thấp hơn tiền đang giữ trong quỹ. Hãy xử lý quỹ trước.")
        }
        if (delta < 0 && actualBalance < 0 && !source.allowNegative) {
            throw DomainException("Nguồn không cho phép số dư âm.")
        }

        val adjustmentId = Ids.next("adj")
        val postingId = Ids.next("pst")
        db.transaction {
            db.insert(
                "ledger_postings",
                linkedMapOf(
                    "id" to postingId,
                    "source_id" to sourceId,
                    "delta" to delta,
                    "reason" to "reconcile",
                    "entry_id" to null,
                    "ref_type" to "balance_adjustment",
                    "ref_id" to adjustmentId,
                    "reverses_posting_id" to null,
                    "business_day" to Time.today(),
                    "created_at" to now
                )
            )
            db.insert(
                "balance_adjustments",
                linkedMapOf(
                    "id" to adjustmentId,
                    "source_id" to sourceId,
                    "posting_id" to postingId,
                    "previous_balance" to current,
                    "actual_balance" to actualBalance,
                    "note" to note,
                    "created_at" to now
                )
            )
            audit.record("balance_adjustment", adjustmentId, "reconcile", "Đối soát ${source.name}", current, actualBalance, now)
        }
        return ReconcileHistory(db).find(adjustmentId)!!
    }
}

/** Latest 50 reconciliations, newest first (SPEC F07). */
class ReconcileHistory(private val db: SqlDatabase) {

    fun latest(limit: Int = 50): List<BalanceAdjustment> =
        db.query(
            "SELECT * FROM balance_adjustments ORDER BY created_at DESC, rowid DESC LIMIT ?",
            listOf(limit)
        ).map(BalanceAdjustment::from)

    fun ofSource(sourceId: String, limit: Int = 50): List<BalanceAdjustment> =
        db.query(
            "SELECT * FROM balance_adjustments WHERE source_id = ? ORDER BY created_at DESC, rowid DESC LIMIT ?",
            listOf(sourceId, limit)
        ).map(BalanceAdjustment::from)

    fun find(id: String): BalanceAdjustment? =
        db.query("SELECT * FROM balance_adjustments WHERE id = ?", listOf(id))
            .firstOrNull()?.let(BalanceAdjustment::from)
}
