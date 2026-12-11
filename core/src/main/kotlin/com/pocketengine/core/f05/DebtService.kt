package com.pocketengine.core.f05

import com.pocketengine.core.DomainException
import com.pocketengine.core.db.AuditLog
import com.pocketengine.core.db.Seed
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.insert
import com.pocketengine.core.db.queryOne
import com.pocketengine.core.db.update
import com.pocketengine.core.f01.MoneyGuard
import com.pocketengine.core.f03.EntryService
import com.pocketengine.core.util.Ids
import com.pocketengine.core.util.Time

data class BillDebtor(val counterpartyId: String, val amount: Long)

/**
 * Creating debts: counterparties, loans, split bills and non-cash payables
 * (SPEC F05). Opening a debt never changes income or expense (G19).
 */
class DebtService(
    private val db: SqlDatabase,
    private val guard: MoneyGuard,
    private val entries: EntryService,
    private val audit: AuditLog
) {

    val repository = DebtRepository(db)

    fun createCounterparty(name: String, note: String? = null, now: String = Time.nowIso()): Counterparty {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) throw DomainException("Hãy nhập tên đối tượng.")
        if (repository.counterpartyNameExists(trimmed)) throw DomainException("Đối tượng đã tồn tại.")
        val id = Ids.next("cpp")
        db.transaction {
            db.insert(
                "counterparties",
                linkedMapOf(
                    "id" to id,
                    "name" to trimmed,
                    "note" to note,
                    "created_at" to now,
                    "deleted_at" to null
                )
            )
            audit.record("counterparty", id, "create", "Tạo đối tượng $trimmed", null, null, now)
        }
        return repository.findCounterparty(id)!!
    }

    fun createDebt(
        direction: String,
        counterpartyId: String,
        amount: Long,
        openedDay: String = Time.today(),
        note: String? = null,
        sourceId: String? = null,
        dueDate: String? = null,
        now: String = Time.nowIso()
    ): Debt {
        if (direction !in setOf("receivable", "payable")) throw DomainException("Hướng nợ không hợp lệ.")
        repository.findCounterparty(counterpartyId) ?: throw DomainException("Đối tượng nợ không tồn tại.")
        if (amount <= 0) throw DomainException("Số tiền phải lớn hơn 0.")
        if (!Time.isValidDay(openedDay)) throw DomainException("Ngày ghi sổ không hợp lệ.")
        if (dueDate != null) {
            if (!Time.isValidDay(dueDate)) throw DomainException("Hạn trả không hợp lệ.")
            if (dueDate < openedDay) throw DomainException("Hạn trả phải sau ngày mở nợ.")
        }
        if (sourceId != null) {
            val source = db.queryOne("SELECT * FROM money_sources WHERE id = ?", listOf(sourceId))
                ?: throw DomainException("Nguồn tiền không hợp lệ.")
            if (source.bool("is_archived")) throw DomainException("Nguồn tiền đã bị ẩn.")
        }

        val id = Ids.next("dbt")
        db.transaction {
            db.insert(
                "debts",
                linkedMapOf(
                    "id" to id,
                    "direction" to direction,
                    "counterparty_id" to counterpartyId,
                    "original_amount" to amount,
                    "remaining_amount" to amount,
                    "opened_day" to openedDay,
                    "due_date" to dueDate,
                    "note" to note,
                    "status" to "active",
                    "created_at" to now,
                    "closed_at" to null
                )
            )
            val movementId = insertMovement(id, "opening", amount, sourceId, null, null, openedDay, now)
            if (sourceId != null) {
                if (direction == "receivable") {
                    guard.requireSpendable(sourceId, amount)
                    post(sourceId, -amount, movementId, openedDay, now)
                } else {
                    post(sourceId, amount, movementId, openedDay, now)
                }
            }
            audit.record("debt", id, "create_debt", "Mở khoản nợ $amount", null, amount, now)
        }
        return repository.require(id)
    }

    /**
     * Group bill: I pay the whole bill from one source, my own share is a
     * normal expense, each debtor becomes a receivable.
     */
    fun splitBill(
        totalAmount: Long,
        ownShare: Long,
        sourceId: String,
        debtors: List<BillDebtor>,
        tagId: String = Seed.TAG_EXP_OTHER,
        businessDay: String = Time.today(),
        name: String = "Trả hộ nhóm",
        now: String = Time.nowIso()
    ): List<Debt> {
        if (totalAmount <= 0) throw DomainException("Số tiền phải lớn hơn 0.")
        if (ownShare < 0) throw DomainException("Phần của bạn không hợp lệ.")
        if (debtors.isEmpty()) throw DomainException("Hãy chọn người trả hộ.")
        if (debtors.any { it.amount <= 0 }) throw DomainException("Số tiền phải lớn hơn 0.")
        if (debtors.sumOf { it.amount } + ownShare != totalAmount) {
            throw DomainException("Tổng các phần phải bằng tổng hóa đơn.")
        }
        debtors.forEach { debtor ->
            repository.findCounterparty(debtor.counterpartyId)
                ?: throw DomainException("Đối tượng nợ không tồn tại.")
        }

        val ids = mutableListOf<String>()
        db.transaction {
            guard.requireSpendable(sourceId, totalAmount)
            val borrowedPart = totalAmount - ownShare
            if (borrowedPart > 0) {
                val refId = Ids.next("dsp")
                post(sourceId, -borrowedPart, refId, businessDay, now)
            }
            debtors.forEach { debtor ->
                val debtId = Ids.next("dbt")
                ids.add(debtId)
                db.insert(
                    "debts",
                    linkedMapOf(
                        "id" to debtId,
                        "direction" to "receivable",
                        "counterparty_id" to debtor.counterpartyId,
                        "original_amount" to debtor.amount,
                        "remaining_amount" to debtor.amount,
                        "opened_day" to businessDay,
                        "due_date" to null,
                        "note" to name,
                        "status" to "active",
                        "created_at" to now,
                        "closed_at" to null
                    )
                )
                insertMovement(debtId, "opening", debtor.amount, null, null, null, businessDay, now)
            }
            if (ownShare > 0) {
                entries.addEntry(
                    kind = "expense",
                    name = name,
                    amount = ownShare,
                    sourceId = sourceId,
                    tagId = tagId,
                    businessDay = businessDay,
                    now = now
                )
            }
            audit.record("debt", ids.firstOrNull() ?: "split", "create_debt", "Trả hộ nhóm", null, borrowedPart, now)
        }
        return ids.map { repository.require(it) }
    }

    /** Someone else paid for me: expense today, payable created, no cash moves. */
    fun createNonCashPayable(
        amount: Long,
        counterpartyId: String,
        businessDay: String = Time.today(),
        tagId: String = Seed.TAG_EXP_DEBT,
        name: String = "Mua thiếu",
        now: String = Time.nowIso()
    ): Debt {
        repository.findCounterparty(counterpartyId) ?: throw DomainException("Đối tượng nợ không tồn tại.")
        if (amount <= 0) throw DomainException("Số tiền phải lớn hơn 0.")
        val id = Ids.next("dbt")
        db.transaction {
            db.insert(
                "debts",
                linkedMapOf(
                    "id" to id,
                    "direction" to "payable",
                    "counterparty_id" to counterpartyId,
                    "original_amount" to amount,
                    "remaining_amount" to amount,
                    "opened_day" to businessDay,
                    "due_date" to null,
                    "note" to name,
                    "status" to "active",
                    "created_at" to now,
                    "closed_at" to null
                )
            )
            val movementId = insertMovement(id, "opening", amount, null, null, null, businessDay, now)
            val entry = entries.addEntry(
                kind = "expense",
                name = name,
                amount = amount,
                sourceId = null,
                tagId = tagId,
                businessDay = businessDay,
                isNonCash = true,
                now = now
            )
            entries.setDebtMovement(entry.id, movementId)
            db.update("debt_movements", linkedMapOf("entry_id" to entry.id), "id = ?", listOf(movementId))
            audit.record("debt", id, "create_debt", "Mua thiếu $name", null, amount, now)
        }
        return repository.require(id)
    }

    internal fun insertMovement(
        debtId: String,
        kind: String,
        amount: Long,
        sourceId: String?,
        entryId: String?,
        offsetGroupId: String?,
        businessDay: String,
        now: String
    ): String {
        val id = Ids.next("dmv")
        db.insert(
            "debt_movements",
            linkedMapOf(
                "id" to id,
                "debt_id" to debtId,
                "kind" to kind,
                "amount" to amount,
                "source_id" to sourceId,
                "entry_id" to entryId,
                "offset_group_id" to offsetGroupId,
                "business_day" to businessDay,
                "created_at" to now
            )
        )
        return id
    }

    internal fun post(sourceId: String, delta: Long, movementId: String, day: String, now: String) {
        db.insert(
            "ledger_postings",
            linkedMapOf(
                "id" to Ids.next("pst"),
                "source_id" to sourceId,
                "delta" to delta,
                "reason" to "debt",
                "entry_id" to null,
                "ref_type" to "debt_movement",
                "ref_id" to movementId,
                "reverses_posting_id" to null,
                "business_day" to day,
                "created_at" to now
            )
        )
    }
}
