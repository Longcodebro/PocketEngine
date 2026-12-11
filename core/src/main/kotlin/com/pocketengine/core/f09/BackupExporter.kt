package com.pocketengine.core.f09

import com.pocketengine.core.db.SchemaV1
import com.pocketengine.core.db.SettingsStore
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.util.Time
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.security.MessageDigest

/**
 * Backup format version 4: all 15 tables, row counts and a deterministic
 * SHA-256 checksum (SPEC F09).
 */
class BackupExporter(
    private val db: SqlDatabase,
    private val settings: SettingsStore
) {

    fun export(now: String = Time.nowIso()): String {
        val tablesMap = LinkedHashMap<String, JsonElement>()
        SchemaV1.tableNames.sorted().forEach { name -> tablesMap[name] = rowsOf(name) }
        val tables = JsonObject(tablesMap)

        val countsMap = LinkedHashMap<String, JsonElement>()
        SchemaV1.tableNames.sorted().forEach { name ->
            countsMap[name] = JsonPrimitive((tables[name] as JsonArray).size)
        }
        val counts = JsonObject(countsMap)

        val document = JsonObject(
            linkedMapOf(
                "format" to JsonPrimitive(FORMAT),
                "version" to JsonPrimitive(VERSION),
                "exported_at" to JsonPrimitive(now),
                "counts" to counts,
                "checksum" to JsonPrimitive(checksum(tables)),
                "tables" to tables
            )
        )
        return Json.encodeToString(JsonElement.serializer(), document)
    }

    private fun rowsOf(table: String): JsonArray {
        val includePin = settings.getBool(SettingsStore.BACKUP_INCLUDE_PIN, false)
        val rows = db.query("SELECT * FROM $table")
        val objects = rows.map { row ->
            val map = LinkedHashMap<String, JsonElement>()
            row.names().forEach { column ->
                map[column] = when (val value = row.raw(column)) {
                    null -> JsonNull
                    is Long -> JsonPrimitive(value)
                    is Int -> JsonPrimitive(value.toLong())
                    is Number -> JsonPrimitive(value.toLong())
                    is Boolean -> JsonPrimitive(if (value) 1L else 0L)
                    else -> JsonPrimitive(value.toString())
                }
            }
            JsonObject(map)
        }.filterNot { obj ->
            if (table != "app_settings" || includePin) return@filterNot false
            val key = (obj["key"] as? JsonPrimitive)?.content ?: return@filterNot false
            isPinKey(key)
        }
        return JsonArray(objects)
    }

    private fun isPinKey(key: String) = key == SettingsStore.PIN_HASH || key == SettingsStore.PIN_SALT

    companion object {
        const val FORMAT = "pocketengine-backup"
        const val VERSION = 4

        fun checksum(tables: JsonElement): String {
            val canonical = canonical(tables)
            val digest = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun canonical(element: JsonElement): String = when (element) {
            is JsonObject -> element.keys.sorted().joinToString(",", "{", "}") { key ->
                Json.encodeToString(JsonElement.serializer(), JsonPrimitive(key)) + ":" + canonical(element[key]!!)
            }
            is JsonArray -> element.joinToString(",", "[", "]") { canonical(it) }
            else -> Json.encodeToString(JsonElement.serializer(), element)
        }
    }
}
