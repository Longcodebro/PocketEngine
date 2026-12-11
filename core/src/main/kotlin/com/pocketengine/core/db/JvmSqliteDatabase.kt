package com.pocketengine.core.db

import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet

/**
 * In-memory SQLite used only by `:core` tests. Real app data lives in
 * `AndroidSqlDatabase` on the device.
 */
class JvmSqliteDatabase private constructor(private val conn: Connection) : SqlDatabase {

    private var depth = 0

    override fun query(sql: String, args: List<Any?>): List<DbRow> =
        conn.prepareStatement(sql).use { ps ->
            bind(ps, args)
            ps.executeQuery().use { rs -> readAll(rs) }
        }

    override fun execute(sql: String, args: List<Any?>): Int =
        if (args.isEmpty()) {
            conn.createStatement().use { it.executeUpdate(sql) }
        } else {
            conn.prepareStatement(sql).use { ps ->
                bind(ps, args)
                ps.executeUpdate()
            }
        }

    override fun <T> transaction(block: () -> T): T {
        val outer = depth == 0
        if (outer) conn.createStatement().use { it.execute("BEGIN IMMEDIATE") }
        depth++
        try {
            val result = block()
            depth--
            if (outer) conn.createStatement().use { it.execute("COMMIT") }
            return result
        } catch (t: Throwable) {
            depth--
            if (outer) {
                runCatching { conn.createStatement().use { it.execute("ROLLBACK") } }
            }
            throw t
        }
    }

    fun close() {
        conn.close()
    }

    private fun bind(ps: PreparedStatement, args: List<Any?>) {
        args.forEachIndexed { index, value ->
            ps.setObject(index + 1, value)
        }
    }

    private fun readAll(rs: ResultSet): List<DbRow> {
        val meta = rs.metaData
        val count = meta.columnCount
        val labels = (1..count).map { meta.getColumnLabel(it) }
        val rows = ArrayList<DbRow>()
        while (rs.next()) {
            val map = LinkedHashMap<String, Any?>(count)
            for (i in 1..count) {
                map[labels[i - 1]] = rs.getObject(i)
            }
            rows.add(DbRow(map))
        }
        return rows
    }

    companion object {
        fun inMemory(): JvmSqliteDatabase {
            val conn = DriverManager.getConnection("jdbc:sqlite::memory:")
            conn.createStatement().use { it.execute("PRAGMA foreign_keys = ON") }
            return JvmSqliteDatabase(conn)
        }

        /** A database with schema v1 and default seed, ready for business tests. */
        fun seeded(): JvmSqliteDatabase {
            val db = inMemory()
            MigrationRunner.migrate(db)
            Seed.run(db)
            return db
        }
    }
}
