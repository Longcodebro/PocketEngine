package com.pocketengine.core.db

/** Creates schema v1 and keeps `PRAGMA user_version` in sync. Idempotent. */
object MigrationRunner {

    const val CURRENT_VERSION = 1

    fun migrate(db: SqlDatabase) {
        val current = db.queryOne("PRAGMA user_version")?.long(0) ?: 0L
        if (current >= CURRENT_VERSION) return
        if (current < 1) {
            db.transaction {
                SchemaV1.statements.forEach { db.execute(it) }
            }
        }
        db.execute("PRAGMA user_version = $CURRENT_VERSION")
    }

    fun version(db: SqlDatabase): Long = db.queryOne("PRAGMA user_version")?.long(0) ?: 0L
}
