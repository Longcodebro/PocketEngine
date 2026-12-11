package com.pocketengine.core.f05

import com.pocketengine.core.DomainException
import com.pocketengine.core.db.AuditLog
import com.pocketengine.core.db.Seed
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.insert
import com.pocketengine.core.db.queryLong
import com.pocketengine.core.db.queryOne
import com.pocketengine.core.db.update
import com.pocketengine.core.f01.BalanceQuery
import com.pocketengine.core.f01.MoneySourceRepository
import com.pocketengine.core.f03.EntryService
import com.pocketengine.core.util.Ids
import com.pocketengine.core.util.Time

/** Offset, write-off and cancel (SPEC F05). None of these move cash except cancel. */
class DebtSettlement(
    private val db: SqlDatabase,
    private val debts: DebtRepository,
    private val entries: EntryService,
    private val balance: BalanceQuery,
    private val audit: AuditLog
) {

    private val sources = MoneySourceRepository(db)

    fun offsetDebts(
        counterpartyId: String,
        amount: Long,
        businessDay: String = Time.today(),
        now: String = Time.nowIso()
    ): String {
        if (amount <= 0) throw DomainException("Số tiền phải lớn hơn 0.")
        val receivables = activeDebts(counterpartyId, "receivable", newestFirst = true)
        val payables = activeDebts(counterpartyId, "payable", newestFirst = false)
        if (receivables.isEmpty() || payables.isEmpty()) {
            throw DomainException("Cần có cả nợ phải thu và phải trả của cùng một người.")
        }
        val totalReceivable = receivables.sumOf { it.remainingAmount }
        val totalPayable = payables.sumOf { it.remainingAmount }
        if (amount > minOf(totalReceivable, totalPayable)) {
            throw DomainException("Số tiền bù trừ vượt quá công nợ của hai bên.")
        }

        val groupId = Ids.next("ofg")
        db.transaction {
            allocate(receivables, amount, groupId, businessDay, now)
            allocate(payables, amount, groupId, businessDay, now)
            audit.record("counterparty", counterpartyId, "debt_offset", "Bù trừ công nợ", null, amount, now)
        }
        return groupId
    }

    fun writeOffDebt(
        debtId: String,
        amount: Long,
        businessDay: String = Time.today(),
        note: String? = null,
        now: String = Time.nowIso()
    ): Debt {
        val debt = debts.require(debtId)
        if (debt.status == "cancelled") throw DomainException("Khoản nợ đã hủy.")
        if (debt.status != "active") throw DomainException("Khoản nợ này đã tất toán.")
        if (amount <= 0) throw DomainException("Số tiền phải lớn hơn 0.")
        if (amount > debt.remainingAmount) throw DomainException("Số tiền xóa không được lớn hơn số còn nợ.")
        val name = debts.findCounterparty(debt.counterpartyId)?.name ?: ""

        db.transaction {
            val movementId = Ids.next("dmv")
            db.insert(
                "debt_movements",
                linkedMapOf(
                    "id" to movementId,
                    "debt_id" to debtId,
                    "kind" to "writeoff",
                    "amount" to amount,
                    "source_id" to null,
                    "entry_id" to null,
                    "offset_group_id" to null,
                    "business_day" to businessDay,
                    "created_at" to now
                )
            )
            val entry = entries.addEntry(
                kind = if (debt.isReceivable) "expense" else "income",
                name = "Xóa nợ · $name",
                amount = amount,
                sourceId = null,
                tagId = if (debt.isReceivable) Seed.TAG_EXP_DEBT else Seed.TAG_INC_DEBT,
                businessDay = businessDay,
                isNonCash = true,
                now = now
            )
            entries.setDebtMovement(entry.id, movementId)
            db.update("debt_movements", linkedMapOf("entry_id" to entry.id), "id = ?", listOf(movementId))

            val remaining = debt.remainingAmount - amount
            db.update(
                "debts",
                linkedMapOf(
                    "remaining_amount" to remaining,
                    "status" to if (remaining == 0L) "settled" else "active",
                    "closed_at" to if (remaining == 0L) now else null
                ),
                "id = ?",
                listOf(debtId)
            )
            audit.record("debt", debtId, "debt_writeoff", "Xóa nợ ${note ?: ""}", debt.remainingAmount, remaining, now)
        }
        return debts.require(debtId)
    }

    fun cancelDebt(debtId: String, reason: String? = null, now: String = Time.nowIso()): Debt {
        val debt = debts.require(debtId)
        if (debt.status != "active") throw DomainException("Chỉ hủy được khoản nợ đang mở.")
        val used = db.queryLong(
            "SELECT COUNT(*) AS c FROM debt_movements WHERE debt_id = ? AND kind IN ('payment','offset','writeoff')",
            listOf(debtId)
        )
        if (used > 0L) throw DomainException("Khoản nợ đã có giao dịch. Hãy dùng xóa nợ.")
        val opening = debts.movements(debtId).firstOrNull { it.kind == "opening" }
            ?: throw DomainException("Khoản nợ không có bản ghi mở.")
        if (opening.sourceId == null) {
            throw DomainException("Khoản nợ này được tạo từ chia hóa đơn hoặc mua thiếu. Hãy dùng xóa nợ.")
        }

        db.transaction {
            db.insert(
                "debt_movements",
                linkedMapOf(
                    "id" to Ids.next("dmv"),
                    "debt_id" to debtId,
                    "kind" to "cancel",
                    "amount" to debt.remainingAmount,
                    "source_id" to opening.sourceId,
                    "entry_id" to null,
                    "offset_group_id" to null,
                    "business_day" to Time.today(),
                    "created_at" to now
                )
            )
            db.query(
                "SELECT * FROM ledger_postings WHERE ref_type = 'debt_movement' AND ref_id = ? " +
                    "AND reverses_posting_id IS NULL",
                listOf(opening.id)
            ).forEach { posting ->
                val already = db.queryLong(
                    "SELECT COUNT(*) AS c FROM ledger_postings WHERE reverses_posting_id = ?",
                    listOf(posting.string("id"))
                )
                if (already > 0L) return@forEach
                val sourceId = posting.string("source_id")
                val delta = -posting.long("delta")
                if (delta < 0) {
                    val source = sources.require(sourceId)
                    if (!source.allowNegative && balance.physical(sourceId) + delta < 0) {
                        throw DomainException("${source.name} không đủ tiền để hủy khoản nợ.")
                    }
                }
                db.insert(
                    "ledger_postings",
                    linkedMapOf(
                        "id" to Ids.next("pst"),
                        "source_id" to sourceId,
                        "delta" to delta,
                        "reason" to "debt",
                        "entry_id" to null,
                        "ref_type" to "debt_movement",
                        "ref_id" to opening.id,
                        "reverses_posting_id" to posting.string("id"),
                        "business_day" to Time.today(),
                        "created_at" to now
                    )
                )
            }
            db.update(
                "debts",
                linkedMapOf("status" to "cancelled", "closed_at" to now),
                "id = ?",
                listOf(debtId)
            )
            audit.record("debt", debtId, "debt_cancel", "Hủy khoản nợ ${reason ?: ""}", debt.remainingAmount, debt.remainingAmount, now)
        }
        return debts.require(debtId)
    }

    private fun activeDebts(counterpartyId: String, direction: String, newestFirst: Boolean): List<Debt> {
        val order = if (newestFirst) "opened_day DESC, created_at DESC" else "opened_day ASC, created_at ASC"
        return db.query(
            "SELECT * FROM debts WHERE counterparty_id = ? AND direction = ? AND status = 'active' " +
                "AND remaining_amount > 0 ORDER BY $order",
            listOf(counterpartyId, direction)
        ).map(Debt::from)
    }

    private fun allocate(debtsToUse: List<Debt>, total: Long, groupId: String, day: String, now: String) {
        var left = total
        debtsToUse.forEach { debt ->
            if (left <= 0L) return@forEach
            val part = minOf(left, debt.remainingAmount)
            if (part <= 0L) return@forEach
            db.insert(
                "debt_movements",
                linkedMapOf(
                    "id" to Ids.next("dmv"),
                    "debt_id" to debt.id,
                    "kind" to "offset",
                    "amount" to part,
                    "source_id" to null,
                    "entry_id" to null,
                    "offset_group_id" to groupId,
                    "business_day" to day,
                    "created_at" to now
                )
            )
            val remaining = debt.remainingAmount - part
            db.update(
                "debts",
                linkedMapOf(
                    "remaining_amount" to remaining,
                    "status" to if (remaining == 0L) "settled" else "active",
                    "closed_at" to if (remaining == 0L) now else null
                ),
                "id = ?",
                listOf(debt.id)
            )
            left -= part
        }
    }
}
