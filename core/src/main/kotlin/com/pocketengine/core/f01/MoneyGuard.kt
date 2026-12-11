package com.pocketengine.core.f01

import com.pocketengine.core.DomainException
import com.pocketengine.core.db.SettingsStore
import com.pocketengine.core.db.SqlDatabase

/**
 * One definition of the spending rules (SPEC G07 + G16):
 * spending uses personal spendable money, never fund money, unless the
 * user turned on `allow_spend_locked_funds`.
 */
class MoneyGuard(
    db: SqlDatabase,
    private val balance: BalanceQuery,
    private val settings: SettingsStore
) {

    private val sources = MoneySourceRepository(db)

    fun requireSpendable(sourceId: String, amount: Long) {
        if (amount <= 0) return
        val spendable = balance.personalSpendable(sourceId)
        if (amount > spendable) {
            if (settings.getBool(SettingsStore.ALLOW_SPEND_LOCKED_FUNDS, false)) {
                requirePhysicalDelta(sourceId, -amount)
            } else {
                throw DomainException("Số tiền vượt quá tiền cá nhân khả dụng (tiền quỹ không được tính).")
            }
        } else {
            requirePhysicalDelta(sourceId, -amount)
        }
    }

    fun requirePhysicalDelta(sourceId: String, delta: Long) {
        if (delta >= 0) return
        val source = sources.require(sourceId)
        if (!source.allowNegative && balance.physical(sourceId) + delta < 0) {
            throw DomainException("${source.name} không đủ tiền cho giao dịch này.")
        }
    }
}
