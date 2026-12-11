package com.pocketengine.core.f01

import com.pocketengine.core.f02.FundRepository
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.db.queryLong

/**
 * The three money numbers of a source (SPEC G16). Never cached, never stored.
 */
class BalanceQuery(
    private val db: SqlDatabase,
    private val funds: FundRepository
) {

    fun physical(sourceId: String): Long =
        db.queryLong(
            "SELECT COALESCE(SUM(delta), 0) AS total FROM ledger_postings WHERE source_id = ?",
            listOf(sourceId)
        )

    fun lockedFund(sourceId: String): Long = funds.lockedBySource(sourceId)

    fun personalSpendable(sourceId: String): Long = physical(sourceId) - lockedFund(sourceId)

    fun totalPersonalCash(): Long =
        db.query("SELECT id FROM money_sources WHERE is_archived = 0")
            .sumOf { personalSpendable(it.string("id")) }

    fun totalPhysical(): Long =
        db.query("SELECT id FROM money_sources WHERE is_archived = 0")
            .sumOf { physical(it.string("id")) }

    fun totalLockedFund(): Long =
        db.query("SELECT id FROM money_sources WHERE is_archived = 0")
            .sumOf { lockedFund(it.string("id")) }
}
