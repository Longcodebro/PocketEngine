package com.pocketengine.core.db

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MigrationRunnerTest {

    @Test
    fun setsUserVersion() {
        val db = JvmSqliteDatabase.inMemory()
        MigrationRunner.migrate(db)
        assertEquals(1L, MigrationRunner.version(db))
    }

    @Test
    fun isIdempotent() {
        val db = JvmSqliteDatabase.inMemory()
        MigrationRunner.migrate(db)
        MigrationRunner.migrate(db)
        MigrationRunner.migrate(db)
        assertEquals(1L, MigrationRunner.version(db))
        assertEquals(15, db.query("SELECT name FROM sqlite_master WHERE type = 'table'")
            .map { it.string("name") }
            .count { SchemaV1.tableNames.contains(it) })
    }

    @Test
    fun transactionRollsBackOnError() {
        val db = JvmSqliteDatabase.inMemory()
        MigrationRunner.migrate(db)
        Seed.run(db)
        assertThrows(IllegalStateException::class.java) {
            db.transaction {
                db.insert(
                    "audit_events",
                    linkedMapOf(
                        "id" to "aud_1",
                        "entity_type" to "x",
                        "entity_id" to "1",
                        "action" to "create",
                        "summary" to "boom",
                        "created_at" to "2026-01-01T00:00:00+07:00"
                    )
                )
                error("fail")
            }
        }
        assertEquals(0L, db.queryLong("SELECT COUNT(*) AS c FROM audit_events"))
    }

    @Test
    fun transactionCommitsAndSupportsNesting() {
        val db = JvmSqliteDatabase.inMemory()
        MigrationRunner.migrate(db)
        db.transaction {
            db.transaction {
                db.insert(
                    "audit_events",
                    linkedMapOf(
                        "id" to "aud_1",
                        "entity_type" to "x",
                        "entity_id" to "1",
                        "action" to "create",
                        "summary" to "ok",
                        "created_at" to "2026-01-01T00:00:00+07:00"
                    )
                )
            }
        }
        assertEquals(1L, db.queryLong("SELECT COUNT(*) AS c FROM audit_events"))
    }

    @Test
    fun auditLogWrites() {
        val db = JvmSqliteDatabase.seeded()
        val audit = AuditLog(db)
        db.transaction {
            audit.record("entry", "ent_1", "create", "Tạo giao dịch", null, 1000)
        }
        assertEquals(1L, audit.count())
        val row = db.queryOne("SELECT * FROM audit_events")
        assertEquals(1000L, row?.long("amount_after"))
    }

    @Test
    fun writesAreDurableInOneConnection() {
        val db = JvmSqliteDatabase.seeded()
        db.transaction {
            db.insert(
                "audit_events",
                linkedMapOf(
                    "id" to "aud_1",
                    "entity_type" to "x",
                    "entity_id" to "1",
                    "action" to "create",
                    "summary" to "ok",
                    "created_at" to "2026-01-01T00:00:00+07:00"
                )
            )
        }
        assertTrue(db.queryLong("SELECT COUNT(*) AS c FROM audit_events") == 1L)
    }
}
