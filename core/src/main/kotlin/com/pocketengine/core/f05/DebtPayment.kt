package com.pocketengine.core.f05

import com.pocketengine.core.DomainException
import com.pocketengine.core.db.AuditLog
import com.pocketengine.core.db.Seed
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.insert
import com.pocketengine.core.db.queryLong
import com.pocketengine.core.db.update
import com.pocketengine.core.f03.EntryService
import com.pocketengine.core.util.Time

/** Debt payments and the correction path (SPEC F05). */
class DebtPayment(
    private val db: SqlDatabase,
    private val debts: DebtRepository,
    private val entries: EntryService,
    private val audit: AuditLog
) {

    fun recordDebtPayment(
        debtId: String,
        amount: Long,
        sourceId: String,
        businessDay: String = Time.today(),
        now: String = Time.nowIso()
    ): Debt {
        val debt = debts.require(debtId)
        if (debt.status != "active") throw DomainException("Khoản nợ này đã tất toán.")
        if (amount <= 0) throw DomainException("Số tiền phải lớn hơn 0.")
        if (amount > debt.remainingAmount) throw DomainException("Số tiền trả không được lớn hơn số còn nợ.")
        val counterpartyName = debts.findCounterparty(debt.counterpartyId)?.name ?: ""

        db.transaction {
            val income = debt.isReceivable
            val entry = entries.addEntry(
                kind = if (income) "income" else "expense",
                name = if (income) "Nhận trả nợ · $counterpartyName" else "Trả nợ · $counterpartyName",
                amount = amount,
                sourceId = sourceId,
                tagId = if (income) Seed.TAG_INC_DEBT else Seed.TAG_EXP_DEBT,
                businessDay = businessDay,
                incomeType = if (income) "debt_payment" else null,
                isDebtPrincipal = true,
                now = now
            )
            val movementId = insertPaymentMovement(debtId, amount, sourceId, entry.id, businessDay, now)
            entries.setDebtMovement(entry.id, movementId)

            val remaining = debt.remainingAmount - amount
            updateRemaining(debtId, remaining, now)
            audit.record(
                "debt", debtId, "debt_payment", "Ghi nhận trả nợ",
                debt.remainingAmount, remaining, now
            )
        }
        return debts.require(debtId)
    }

    fun correctDebtPayment(
        movementId: String,
        newAmount: Long,
        newSourceId: String,
        newBusinessDay: String = Time.today(),
        now: String = Time.nowIso()
    ): Debt {
        val movement = debts.findMovement(movementId)
            ?: throw DomainException("Lần trả nợ không tồn tại.")
        if (movement.kind != "payment") throw DomainException("Chỉ sửa được lần trả nợ.")
        val debt = debts.require(movement.debtId)
        if (debt.status == "cancelled") throw DomainException("Khoản nợ đã hủy.")
        if (newAmount <= 0) throw DomainException("Số tiền phải lớn hơn 0.")
        if (newAmount > debt.remainingAmount + movement.amount) {
            throw DomainException("Số tiền trả không được lớn hơn số còn nợ.")
        }

        db.transaction {
            movement.entryId?.let { entries.softDeleteForModule(it, now) }
            db.update(
                "debts",
                linkedMapOf("remaining_amount" to debt.remainingAmount + movement.amount, "status" to "active", "closed_at" to null),
                "id = ?",
                listOf(debt.id)
            )
            recordDebtPayment(debt.id, newAmount, newSourceId, newBusinessDay, now)
            audit.record("debt", debt.id, "debt_payment_update", "Sửa lần trả nợ", movement.amount, newAmount, now)
        }
        return debts.require(debt.id)
    }

    internal fun insertPaymentMovement(
        debtId: String,
        amount: Long,
        sourceId: String,
        entryId: String,
        businessDay: String,
        now: String
    ): String {
        val id = com.pocketengine.core.util.Ids.next("dmv")
        db.insert(
            "debt_movements",
            linkedMapOf(
                "id" to id,
                "debt_id" to debtId,
                "kind" to "payment",
                "amount" to amount,
                "source_id" to sourceId,
                "entry_id" to entryId,
                "offset_group_id" to null,
                "business_day" to businessDay,
                "created_at" to now
            )
        )
        return id
    }

    internal fun updateRemaining(debtId: String, remaining: Long, now: String) {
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
    }

    fun remainingOf(debtId: String): Long = debts.computedRemaining(debtId)

    fun paymentCount(debtId: String): Long =
        db.queryLong("SELECT COUNT(*) AS c FROM debt_movements WHERE debt_id = ? AND kind = 'payment'", listOf(debtId))
}
