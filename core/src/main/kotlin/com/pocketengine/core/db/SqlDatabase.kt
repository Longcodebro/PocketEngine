package com.pocketengine.core.db

/**
 * Thin SQL abstraction. `:core` never imports android.*; `:app` supplies
 * the Android implementation.
 */
interface SqlDatabase {
    fun query(sql: String, args: List<Any?> = emptyList()): List<DbRow>
    fun execute(sql: String, args: List<Any?> = emptyList()): Int

    /**
     * Runs [block] in one atomic transaction (BEGIN IMMEDIATE … COMMIT).
     * Nested calls join the outer transaction.
     */
    fun <T> transaction(block: () -> T): T
}

fun SqlDatabase.queryOne(sql: String, args: List<Any?> = emptyList()): DbRow? =
    query(sql, args).firstOrNull()

fun SqlDatabase.queryLong(sql: String, args: List<Any?> = emptyList()): Long =
    queryOne(sql, args)?.long(0) ?: 0L

/** One result row: column name -> value (Long / String / Double / null). */
class DbRow(private val values: Map<String, Any?>) {
    fun raw(name: String): Any? = values[name]

    fun string(name: String): String = when (val v = values[name]) {
        is String -> v
        null -> ""
        else -> v.toString()
    }

    fun stringOrNull(name: String): String? = values[name] as? String

    fun long(name: String): Long = normalize(values[name]) ?: 0L

    fun longOrNull(name: String): Long? = normalize(values[name])

    fun int(name: String): Int = long(name).toInt()

    fun intOrNull(name: String): Int? = longOrNull(name)?.toInt()

    fun bool(name: String): Boolean = long(name) != 0L

    fun long(index: Int): Long = normalize(values.values.elementAt(index)) ?: 0L

    fun names(): Set<String> = values.keys

    private fun normalize(v: Any?): Long? = when (v) {
        null -> null
        is Long -> v
        is Int -> v.toLong()
        is Number -> v.toLong()
        is Boolean -> if (v) 1L else 0L
        is String -> v.toLongOrNull()
        else -> null
    }
}

fun SqlDatabase.insert(table: String, values: Map<String, Any?>) {
    val cols = values.keys.toList()
    val sql = "INSERT INTO $table (${cols.joinToString(", ")}) VALUES (${cols.joinToString(", ") { "?" }})"
    execute(sql, cols.map { values[it] })
}

fun SqlDatabase.update(table: String, values: Map<String, Any?>, where: String, whereArgs: List<Any?>) {
    val sets = values.keys.joinToString(", ") { "$it = ?" }
    execute("UPDATE $table SET $sets WHERE $where", values.values.toList() + whereArgs)
}
