package com.pocketengine.core.f05

import com.pocketengine.core.db.DbRow
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.queryLong
import com.pocketengine.core.db.queryOne

data class Counterparty(
    val id: String,
    val name: String,
    val note: String?,
    val createdAt: String,
    val deletedAt: String?
) {
    companion object {
        fun from(row: DbRow) = Counterparty(
            id = row.string("id"),
            name = row.string("name"),
            note = row.stringOrNull("note"),
            createdAt = row.string("created_at"),
            deletedAt = row.stringOrNull("deleted_at")
        )
    }
}

data class Debt(
    val id: String,
    val direction: String,
    val counterpartyId: String,
    val originalAmount: Long,
    val remainingAmount: Long,
    val openedDay: String,
    val dueDate: String?,
    val note: String?,
    val status: String,
    val createdAt: String,
    val closedAt: String?
) {
    val isReceivable: Boolean get() = direction == "receivable"

    companion object {
        fun from(row: DbRow) = Debt(
            id = row.string("id"),
            direction = row.string("direction"),
            counterpartyId = row.string("counterparty_id"),
            originalAmount = row.long("original_amount"),
            remainingAmount = row.long("remaining_amount"),
            openedDay = row.string("opened_day"),
            dueDate = row.stringOrNull("due_date"),
            note = row.stringOrNull("note"),
            status = row.string("status"),
            createdAt = row.string("created_at"),
            closedAt = row.stringOrNull("closed_at")
        )
    }
}

data class DebtMovement(
    val id: String,
    val debtId: String,
    val kind: String,
    val amount: Long,
    val sourceId: String?,
    val entryId: String?,
    val offsetGroupId: String?,
    val businessDay: String,
    val createdAt: String
) {
    companion object {
        fun from(row: DbRow) = DebtMovement(
            id = row.string("id"),
            debtId = row.string("debt_id"),
            kind = row.string("kind"),
            amount = row.long("amount"),
            sourceId = row.stringOrNull("source_id"),
            entryId = row.stringOrNull("entry_id"),
            offsetGroupId = row.stringOrNull("offset_group_id"),
            businessDay = row.string("business_day"),
            createdAt = row.string("created_at")
        )
    }
}

class DebtRepository(private val db: SqlDatabase) {

    fun find(id: String): Debt? =
        db.queryOne("SELECT * FROM debts WHERE id = ?", listOf(id))?.let(Debt::from)

    fun require(id: String): Debt =
        find(id) ?: throw com.pocketengine.core.DomainException("Khoản nợ không tồn tại.")

    fun movements(debtId: String): List<DebtMovement> =
        db.query("SELECT * FROM debt_movements WHERE debt_id = ? ORDER BY created_at", listOf(debtId))
            .map(DebtMovement::from)

    fun findMovement(id: String): DebtMovement? =
        db.queryOne("SELECT * FROM debt_movements WHERE id = ?", listOf(id))?.let(DebtMovement::from)

    fun sumMovements(debtId: String, kinds: List<String>): Long {
        if (kinds.isEmpty()) return 0L
        val placeholders = kinds.joinToString(", ") { "?" }
        return db.queryLong(
            "SELECT COALESCE(SUM(amount), 0) AS total FROM debt_movements " +
                "WHERE debt_id = ? AND kind IN ($placeholders)",
            listOf(debtId) + kinds
        )
    }

    /** remaining = original − Σ payment − Σ offset − Σ writeoff (SPEC F05). */
    fun computedRemaining(debtId: String): Long {
        val debt = require(debtId)
        return debt.originalAmount - sumMovements(debtId, listOf("payment", "offset", "writeoff"))
    }

    fun findCounterparty(id: String): Counterparty? =
        db.queryOne("SELECT * FROM counterparties WHERE id = ?", listOf(id))?.let(Counterparty::from)

    fun counterparties(includeDeleted: Boolean = false): List<Counterparty> {
        val sql = if (includeDeleted) {
            "SELECT * FROM counterparties ORDER BY name"
        } else {
            "SELECT * FROM counterparties WHERE deleted_at IS NULL ORDER BY name"
        }
        return db.query(sql).map(Counterparty::from)
    }

    fun counterpartyNameExists(name: String, excludeId: String? = null): Boolean {
        val target = name.trim().lowercase()
        return db.query("SELECT id, name FROM counterparties WHERE deleted_at IS NULL")
            .any { row ->
                row.string("id") != excludeId && row.string("name").trim().lowercase() == target
            }
    }
}
