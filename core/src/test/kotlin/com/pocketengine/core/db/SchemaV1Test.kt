package com.pocketengine.core.db

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SchemaV1Test {

    private fun db(): JvmSqliteDatabase {
        val database = JvmSqliteDatabase.inMemory()
        MigrationRunner.migrate(database)
        return database
    }

    @Test
    fun createsFifteenTables() {
        val database = db()
        val names = database.query("SELECT name FROM sqlite_master WHERE type = 'table'")
            .map { it.string("name") }
            .toSet()
        SchemaV1.tableNames.forEach { table ->
            assertTrue(names.contains(table), "missing table $table")
        }
        assertEquals(15, SchemaV1.tableNames.size)
    }

    @Test
    fun foreignKeysAreOn() {
        val database = db()
        assertEquals(1L, database.queryOne("PRAGMA foreign_keys")?.long(0))
    }

    @Test
    fun moneySourcesHasNoBalanceColumn() {
        val database = db()
        val columns = database.query("PRAGMA table_info(money_sources)").map { it.string("name") }
        assertFalse(columns.contains("balance"), "money_sources must not store balance")
        assertTrue(columns.contains("is_archived"))
        assertFalse(columns.contains("is_deleted"))
    }

    @Test
    fun moneyColumnsAreInteger() {
        val database = db()
        val ledger = database.query("PRAGMA table_info(ledger_postings)")
            .associate { it.string("name") to it.string("type") }
        assertEquals("INTEGER", ledger["delta"])
        val entries = database.query("PRAGMA table_info(entries)")
            .associate { it.string("name") to it.string("type") }
        assertEquals("INTEGER", entries["amount"])
        val funds = database.query("PRAGMA table_info(fund_operations)")
            .associate { it.string("name") to it.string("type") }
        assertEquals("INTEGER", funds["fund_delta"])
    }

    @Test
    fun entriesRequirePositiveAmount() {
        val database = db()
        Seed.run(database)
        val failed = runCatching {
            database.insert(
                "entries",
                linkedMapOf(
                    "id" to "ent_x",
                    "kind" to "expense",
                    "name" to "bad",
                    "amount" to 0,
                    "is_non_cash" to 0,
                    "is_vehicle_cost" to 0,
                    "is_debt_principal" to 0,
                    "business_day" to "2026-01-01",
                    "created_at" to "2026-01-01T00:00:00+07:00"
                )
            )
        }
        assertTrue(failed.isFailure)
    }

    @Test
    fun onlyOneActiveSessionAllowed() {
        val database = db()
        Seed.run(database)
        val insertSession = { id: String ->
            database.insert(
                "work_sessions",
                linkedMapOf(
                    "id" to id,
                    "started_at" to "2026-01-01T08:00:00+07:00",
                    "status" to "active",
                    "hub_status" to "none",
                    "created_at" to "2026-01-01T08:00:00+07:00"
                )
            )
        }
        insertSession("ses_1")
        val second = runCatching { insertSession("ses_2") }
        assertTrue(second.isFailure)
        assertNotNull(database.queryOne("SELECT id FROM work_sessions WHERE status = 'active'"))
    }

    @Test
    fun reversePostingIsUnique() {
        val database = db()
        Seed.run(database)
        val original = "pst_1"
        database.insert(
            "ledger_postings",
            linkedMapOf(
                "id" to original,
                "source_id" to Seed.CASH_ID,
                "delta" to 100L,
                "reason" to "opening",
                "business_day" to "2026-01-01",
                "created_at" to "2026-01-01T00:00:00+07:00"
            )
        )
        val first = runCatching {
            database.insert(
                "ledger_postings",
                linkedMapOf(
                    "id" to "pst_2",
                    "source_id" to Seed.CASH_ID,
                    "delta" to -100L,
                    "reason" to "entry_reversal",
                    "reverses_posting_id" to original,
                    "business_day" to "2026-01-01",
                    "created_at" to "2026-01-01T00:00:00+07:00"
                )
            )
        }
        assertTrue(first.isSuccess)
        val second = runCatching {
            database.insert(
                "ledger_postings",
                linkedMapOf(
                    "id" to "pst_3",
                    "source_id" to Seed.CASH_ID,
                    "delta" to -100L,
                    "reason" to "entry_reversal",
                    "reverses_posting_id" to original,
                    "business_day" to "2026-01-01",
                    "created_at" to "2026-01-01T00:00:00+07:00"
                )
            )
        }
        assertTrue(second.isFailure)
    }
}
