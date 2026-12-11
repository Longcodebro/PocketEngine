package com.pocketengine.core.db

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SeedTest {

    @Test
    fun seedsTwoSources() {
        val db = JvmSqliteDatabase.seeded()
        val sources = db.query("SELECT * FROM money_sources ORDER BY sort_order")
        assertEquals(2, sources.size)
        val spf = sources.first { it.string("id") == Seed.SPF_ID }
        val cash = sources.first { it.string("id") == Seed.CASH_ID }
        assertEquals("SPF", spf.string("name"))
        assertEquals(1L, spf.long("allow_negative"))
        assertEquals(1L, spf.long("is_system"))
        assertEquals("Tiền mặt", cash.string("name"))
        assertEquals(0L, cash.long("is_system"))
    }

    @Test
    fun seedsEightTagsWithOneDefaultPerFlow() {
        val db = JvmSqliteDatabase.seeded()
        assertEquals(8L, db.queryLong("SELECT COUNT(*) AS c FROM tags"))
        val expenseDefaults = db.query(
            "SELECT id FROM tags WHERE flow = 'expense' AND is_default = 1"
        )
        val incomeDefaults = db.query(
            "SELECT id FROM tags WHERE flow = 'income' AND is_default = 1"
        )
        assertEquals(1, expenseDefaults.size)
        assertEquals(1, incomeDefaults.size)
        assertEquals(Seed.TAG_EXP_OTHER, expenseDefaults.first().string("id"))
        assertEquals(Seed.TAG_INC_OTHER, incomeDefaults.first().string("id"))
    }

    @Test
    fun seedsDefaultSettings() {
        val db = JvmSqliteDatabase.seeded()
        val settings = SettingsStore(db)
        assertEquals("300000", settings.get(SettingsStore.AUTO_LOCK_MS))
        assertEquals("0", settings.get(SettingsStore.ALLOW_SPEND_LOCKED_FUNDS))
        assertEquals(0L, settings.getLong(SettingsStore.PIN_FAILED_COUNT))
        assertEquals(null, settings.get(SettingsStore.PIN_HASH))
    }

    @Test
    fun runsOnlyOnce() {
        val db = JvmSqliteDatabase.seeded()
        Seed.run(db)
        Seed.run(db)
        assertEquals(2L, db.queryLong("SELECT COUNT(*) AS c FROM money_sources"))
        assertEquals(8L, db.queryLong("SELECT COUNT(*) AS c FROM tags"))
    }

    @Test
    fun newDatabaseHasNoBalanceColumnData() {
        val db = JvmSqliteDatabase.seeded()
        assertTrue(db.queryLong("SELECT COUNT(*) AS c FROM ledger_postings") == 0L)
    }
}
