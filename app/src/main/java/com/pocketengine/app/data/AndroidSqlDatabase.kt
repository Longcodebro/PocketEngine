package com.pocketengine.app.data

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.pocketengine.core.db.DbRow
import com.pocketengine.core.db.MigrationRunner
import com.pocketengine.core.db.SchemaV1
import com.pocketengine.core.db.Seed
import com.pocketengine.core.db.SqlDatabase

/**
 * On-device SQLite. WAL is on, foreign keys are enforced, and the schema
 * comes from `:core` so tests and the app share one definition.
 */
class AndroidSqlDatabase(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION), SqlDatabase {

    private var depth = 0

    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        SchemaV1.statements.forEach { db.execSQL(it) }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Schema version 1 only. Future migrations belong in :core MigrationRunner.
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        if (!db.isReadOnly) db.enableWriteAheadLogging()
        MigrationRunner.migrate(this)
        Seed.run(this)
    }

    override fun query(sql: String, args: List<Any?>): List<DbRow> {
        val binds = args.map { it?.toString() }.toTypedArray()
        readableDatabase.rawQuery(sql, if (binds.isEmpty()) null else binds).use { cursor ->
            return readAll(cursor)
        }
    }

    override fun execute(sql: String, args: List<Any?>): Int {
        val db = writableDatabase
        if (args.isEmpty()) {
            db.execSQL(sql)
            return 1
        }
        return db.compileStatement(sql).use { statement ->
            args.forEachIndexed { index, value ->
                val position = index + 1
                when (value) {
                    null -> statement.bindNull(position)
                    is Long -> statement.bindLong(position, value)
                    is Int -> statement.bindLong(position, value.toLong())
                    is Boolean -> statement.bindLong(position, if (value) 1L else 0L)
                    is Double -> statement.bindDouble(position, value)
                    else -> statement.bindString(position, value.toString())
                }
            }
            statement.executeUpdateDelete()
        }
    }

    override fun <T> transaction(block: () -> T): T {
        val db = writableDatabase
        val outer = depth == 0
        if (outer) db.beginTransactionNonExclusive()
        depth++
        try {
            val result = block()
            depth--
            if (outer) db.setTransactionSuccessful()
            return result
        } finally {
            depth--
            if (outer) db.endTransaction()
        }
    }

    private fun readAll(cursor: Cursor): List<DbRow> {
        val names = cursor.columnNames
        val rows = ArrayList<DbRow>(cursor.count)
        while (cursor.moveToNext()) {
            val map = LinkedHashMap<String, Any?>(names.size)
            names.forEachIndexed { index, name ->
                map[name] = when (cursor.getType(index)) {
                    Cursor.FIELD_TYPE_NULL -> null
                    Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(index)
                    Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(index)
                    else -> cursor.getString(index)
                }
            }
            rows.add(DbRow(map))
        }
        return rows
    }

    companion object {
        const val DB_NAME = "pocketengine.db"
        const val DB_VERSION = 1
    }
}
