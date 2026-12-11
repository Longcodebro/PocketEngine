package com.pocketengine.core.f02

import com.pocketengine.core.DomainException
import com.pocketengine.core.db.AuditLog
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.insert
import com.pocketengine.core.db.queryOne
import com.pocketengine.core.db.update
import com.pocketengine.core.f01.BalanceQuery
import com.pocketengine.core.f01.MoneySourceRepository
import com.pocketengine.core.util.Ids
import com.pocketengine.core.util.Time

data class FundOperation(
    val id: String,
    val fundId: String,
    val kind: String,
    val amount: Long,
    val fundDelta: Long,
    val sourceId: String?,
    val destinationSourceId: String?,
    val businessDay: String,
    val reversesOperationId: String?
)

data class FundView(val fund: Fund, val balance: Long)

data class SourceFundBreakdown(val sourceId: String, val funds: List<FundView>, val lockedTotal: Long)

/**
 * Fund business rules (SPEC F02). Fund money never counts as income or
 * expense (G17); movements are recorded on the physical ledger only when
 * real cash moves.
 */
class FundService(
    private val db: SqlDatabase,
    private val balance: BalanceQuery,
    private val funds: FundRepository,
    private val audit: AuditLog
) {

    private val sources = MoneySourceRepository(db)

    fun list(): List<FundView> = funds.findAll().map { FundView(it, funds.fundBalance(it.id)) }

    fun listAll(): List<FundView> = funds.findAll(includeArchived = true).map { FundView(it, funds.fundBalance(it.id)) }

    fun fundBalance(fundId: String): Long = funds.fundBalance(fundId)

    fun breakdown(sourceId: String): SourceFundBreakdown =
        SourceFundBreakdown(
            sourceId = sourceId,
            funds = funds.findBySource(sourceId).map { FundView(it, funds.fundBalance(it.id)) },
            lockedTotal = funds.lockedBySource(sourceId)
        )

    fun createFund(
        name: String,
        storageSourceId: String,
        note: String? = null,
        now: String = Time.nowIso()
    ): Fund {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) throw DomainException("Hãy nhập tên quỹ.")
        if (funds.nameExists(trimmed)) throw DomainException("Tên quỹ đã tồn tại.")
        val source = sources.find(storageSourceId)
        if (source == null || source.isArchived) throw DomainException("Nguồn giữ quỹ không hợp lệ.")
        val id = Ids.next("fnd")
        db.transaction {
            db.insert(
                "funds",
                linkedMapOf(
                    "id" to id,
                    "name" to trimmed,
                    "storage_source_id" to storageSourceId,
                    "note" to note,
                    "is_archived" to 0,
                    "archived_at" to null,
                    "created_at" to now
                )
            )
            audit.record("fund", id, "create", "Tạo quỹ $trimmed", 0, 0, now)
        }
        return funds.require(id)
    }

    fun fundIn(fundId: String, amount: Long, day: String, note: String? = null, now: String = Time.nowIso()): FundOperation {
        val fund = funds.require(fundId)
        checkAmount(amount)
        checkDay(day)
        return db.transaction {
            val source = sources.requireActive(fund.storageSourceId)
            guardPhysical(source.id, amount, source.allowNegative)
            val op = writeOperation(
                fundId = fund.id,
                kind = "in_external",
                amount = amount,
                fundDelta = amount,
                sourceId = source.id,
                destinationSourceId = null,
                day = day,
                note = note,
                now = now
            )
            post(source.id, amount, op.id, day, now)
            audit.record("fund", fund.id, "fund_in", "Nhận quỹ ${fund.name}", null, funds.fundBalance(fund.id), now)
            op
        }
    }

    fun fundOut(fundId: String, amount: Long, day: String, note: String? = null, now: String = Time.nowIso()): FundOperation {
        val fund = funds.require(fundId)
        checkAmount(amount)
        checkDay(day)
        return db.transaction {
            val current = funds.fundBalance(fund.id)
            if (amount > current) throw DomainException("Quỹ không đủ tiền.")
            val source = sources.requireActive(fund.storageSourceId)
            guardPhysical(source.id, -amount, source.allowNegative)
            val op = writeOperation(
                fundId = fund.id,
                kind = "out",
                amount = amount,
                fundDelta = -amount,
                sourceId = source.id,
                destinationSourceId = null,
                day = day,
                note = note,
                now = now
            )
            post(source.id, -amount, op.id, day, now)
            audit.record("fund", fund.id, "fund_out", "Chi quỹ ${fund.name}", current, current - amount, now)
            op
        }
    }

    fun earmark(fundId: String, amount: Long, day: String, note: String? = null, now: String = Time.nowIso()): FundOperation {
        val fund = funds.require(fundId)
        checkAmount(amount)
        checkDay(day)
        return db.transaction {
            val source = sources.requireActive(fund.storageSourceId)
            if (amount > balance.personalSpendable(source.id)) {
                throw DomainException("Vượt quá tiền cá nhân khả dụng của nguồn.")
            }
            val op = writeOperation(
                fundId = fund.id,
                kind = "earmark",
                amount = amount,
                fundDelta = amount,
                sourceId = source.id,
                destinationSourceId = null,
                day = day,
                note = note,
                now = now
            )
            audit.record("fund", fund.id, "earmark", "Trích tiền vào quỹ ${fund.name}", null, funds.fundBalance(fund.id), now)
            op
        }
    }

    fun release(fundId: String, amount: Long, day: String, note: String? = null, now: String = Time.nowIso()): FundOperation {
        val fund = funds.require(fundId)
        checkAmount(amount)
        checkDay(day)
        return db.transaction {
            val current = funds.fundBalance(fund.id)
            if (amount > current) throw DomainException("Quỹ không đủ tiền.")
            val source = sources.requireActive(fund.storageSourceId)
            val op = writeOperation(
                fundId = fund.id,
                kind = "release",
                amount = amount,
                fundDelta = -amount,
                sourceId = source.id,
                destinationSourceId = null,
                day = day,
                note = note,
                now = now
            )
            audit.record("fund", fund.id, "release", "Rút quỹ ${fund.name}", current, current - amount, now)
            op
        }
    }

    fun moveFundStorage(fundId: String, toSourceId: String, day: String, note: String? = null, now: String = Time.nowIso()): FundOperation? {
        val fund = funds.require(fundId)
        checkDay(day)
        return db.transaction {
            val from = sources.requireActive(fund.storageSourceId)
            val to = sources.find(toSourceId)
            if (to == null || to.isArchived) throw DomainException("Nguồn nhận quỹ không hợp lệ.")
            if (from.id == to.id) throw DomainException("Nguồn nhận quỹ phải khác nguồn hiện tại.")
            val amount = funds.fundBalance(fund.id)
            if (amount == 0L) {
                db.update("funds", linkedMapOf("storage_source_id" to to.id), "id = ?", listOf(fund.id))
                audit.record("fund", fund.id, "fund_move", "Chuyển nơi giữ quỹ ${fund.name}", 0, 0, now)
                return@transaction null
            }
            guardPhysical(from.id, -amount, from.allowNegative)
            val op = writeOperation(
                fundId = fund.id,
                kind = "move",
                amount = amount,
                fundDelta = 0,
                sourceId = from.id,
                destinationSourceId = to.id,
                day = day,
                note = note,
                now = now
            )
            post(from.id, -amount, op.id, day, now)
            post(to.id, amount, op.id, day, now)
            db.update("funds", linkedMapOf("storage_source_id" to to.id), "id = ?", listOf(fund.id))
            audit.record("fund", fund.id, "fund_move", "Chuyển nơi giữ quỹ ${fund.name}", null, amount, now)
            op
        }
    }

    fun archiveFund(fundId: String, now: String = Time.nowIso()) {
        val fund = funds.require(fundId)
        if (fund.isArchived) throw DomainException("Quỹ đã được lưu trữ.")
        if (funds.fundBalance(fundId) != 0L) {
            throw DomainException("Quỹ còn tiền. Hãy chi hết hoặc rút về tiền cá nhân trước.")
        }
        db.transaction {
            db.update(
                "funds",
                linkedMapOf("is_archived" to 1, "archived_at" to now),
                "id = ?",
                listOf(fundId)
            )
            audit.record("fund", fundId, "archive_fund", "Lưu trữ quỹ ${fund.name}", 0, 0, now)
        }
    }

    fun reverseFundOperation(operationId: String, now: String = Time.nowIso()): FundOperation {
        val original = findOperation(operationId)
            ?: throw DomainException("Thao tác quỹ không tồn tại.")
        val already = db.queryOne(
            "SELECT id FROM fund_operations WHERE reverses_operation_id = ?", listOf(operationId)
        )
        if (already != null) throw DomainException("Thao tác này đã được đảo.")
        return db.transaction {
            val fund = funds.require(original.fundId)
            val newDelta = -original.fundDelta
            val current = funds.fundBalance(fund.id)
            if (current + newDelta < 0) throw DomainException("Đảo thao tác sẽ làm quỹ âm.")

            if (original.sourceId != null && newDelta != 0L) {
                val source = sources.require(original.sourceId)
                guardPhysical(source.id, newDelta, source.allowNegative)
            }

            val reversal = writeOperation(
                fundId = fund.id,
                kind = "reversal",
                amount = original.amount,
                fundDelta = newDelta,
                sourceId = original.sourceId,
                destinationSourceId = original.destinationSourceId,
                day = original.businessDay,
                note = "Đảo thao tác ${original.id}",
                now = now,
                reversesOperationId = original.id
            )

            val originalPostings = db.query(
                "SELECT * FROM ledger_postings WHERE ref_type = 'fund_operation' AND ref_id = ? " +
                    "AND reverses_posting_id IS NULL",
                listOf(original.id)
            )
            originalPostings.forEach { posting ->
                val delta = -posting.long("delta")
                val source = sources.require(posting.string("source_id"))
                guardPhysical(source.id, delta, source.allowNegative)
                post(source.id, delta, reversal.id, original.businessDay, now, reverses = posting.string("id"))
            }
            audit.record("fund", fund.id, "reversal", "Đảo thao tác quỹ ${fund.name}", null, funds.fundBalance(fund.id), now)
            reversal
        }
    }

    fun findOperation(id: String): FundOperation? =
        db.queryOne("SELECT * FROM fund_operations WHERE id = ?", listOf(id))?.let { row ->
            FundOperation(
                id = row.string("id"),
                fundId = row.string("fund_id"),
                kind = row.string("kind"),
                amount = row.long("amount"),
                fundDelta = row.long("fund_delta"),
                sourceId = row.stringOrNull("source_id"),
                destinationSourceId = row.stringOrNull("destination_source_id"),
                businessDay = row.string("business_day"),
                reversesOperationId = row.stringOrNull("reverses_operation_id")
            )
        }

    fun operationsOf(fundId: String): List<FundOperation> =
        db.query("SELECT id FROM fund_operations WHERE fund_id = ? ORDER BY created_at", listOf(fundId))
            .mapNotNull { findOperation(it.string("id")) }

    private fun writeOperation(
        fundId: String,
        kind: String,
        amount: Long,
        fundDelta: Long,
        sourceId: String?,
        destinationSourceId: String?,
        day: String,
        note: String?,
        now: String,
        reversesOperationId: String? = null
    ): FundOperation {
        val id = Ids.next("fop")
        db.insert(
            "fund_operations",
            linkedMapOf(
                "id" to id,
                "fund_id" to fundId,
                "kind" to kind,
                "amount" to amount,
                "fund_delta" to fundDelta,
                "source_id" to sourceId,
                "destination_source_id" to destinationSourceId,
                "note" to note,
                "business_day" to day,
                "reverses_operation_id" to reversesOperationId,
                "created_at" to now
            )
        )
        return findOperation(id)!!
    }

    private fun post(
        sourceId: String,
        delta: Long,
        operationId: String,
        day: String,
        now: String,
        reverses: String? = null
    ) {
        db.insert(
            "ledger_postings",
            linkedMapOf(
                "id" to Ids.next("pst"),
                "source_id" to sourceId,
                "delta" to delta,
                "reason" to "fund",
                "entry_id" to null,
                "ref_type" to "fund_operation",
                "ref_id" to operationId,
                "reverses_posting_id" to reverses,
                "business_day" to day,
                "created_at" to now
            )
        )
    }

    private fun guardPhysical(sourceId: String, delta: Long, allowNegative: Boolean) {
        if (delta >= 0) return
        val current = balance.physical(sourceId)
        if (!allowNegative && current + delta < 0) {
            val name = sources.find(sourceId)?.name ?: sourceId
            throw DomainException("$name không đủ tiền cho thao tác này.")
        }
    }

    private fun checkAmount(amount: Long) {
        if (amount <= 0) throw DomainException("Số tiền phải lớn hơn 0.")
    }

    private fun checkDay(day: String) {
        if (!Time.isValidDay(day)) throw DomainException("Ngày ghi sổ không hợp lệ.")
        if (Time.isFuture(day)) throw DomainException("Ngày ghi sổ không được ở tương lai.")
    }
}
