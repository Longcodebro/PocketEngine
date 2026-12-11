package com.pocketengine.core.f09

import com.pocketengine.core.DomainException
import com.pocketengine.core.db.SchemaV1
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.util.Ids
import com.pocketengine.core.util.Time
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.roundToLong

/**
 * Read-only import of the old `dongtien-lite-backup` v2 file (SPEC F09).
 * Old balances become one opening posting per source, and every old entry
 * gets a matching posting, so money stays reproducible.
 */
class LegacyV2Importer(private val db: SqlDatabase) {

    fun isLegacy(json: String): Boolean = runCatching {
        val doc = Json.parseToJsonElement(json) as JsonObject
        (doc["format"] as? JsonPrimitive)?.content == FORMAT
    }.getOrDefault(false)

    fun import(json: String, now: String = Time.nowIso()): RestoreResult {
        val document = try {
            Json.parseToJsonElement(json) as JsonObject
        } catch (e: Exception) {
            throw DomainException("File sao lưu không hợp lệ.")
        }
        if ((document["format"] as? JsonPrimitive)?.content != FORMAT) {
            throw DomainException("Định dạng sao lưu không được hỗ trợ.")
        }
        val version = (document["version"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
        if (version < 2) throw DomainException("Không hỗ trợ file sao lưu v1.3.1.")

        val tables = document["tables"] as? JsonObject
            ?: throw DomainException("File sao lưu không hợp lệ.")
        val sources = tables["money_sources"] as? JsonArray
            ?: throw DomainException("File sao lưu thiếu bảng money_sources.")

        // Old balances already include every old entry, so the opening posting
        // must be (old balance - entry effect) to keep the final total exact.
        val entryEffects = mutableMapOf<String, Long>()
        (tables["entries"] as? JsonArray)?.forEach { element ->
            val row = element as JsonObject
            val kind = row.string("kind") ?: "expense"
            val amount = row.string("amount")?.toDoubleOrNull()?.roundToLong() ?: 0L
            if (amount <= 0) return@forEach
            val source = row.string("source_id") ?: return@forEach
            val delta = if (kind == "expense") -amount else if (kind == "income") amount else 0L
            entryEffects[source] = (entryEffects[source] ?: 0L) + delta
            if (kind == "transfer") {
                val dest = row.string("destination_source_id") ?: return@forEach
                entryEffects[dest] = (entryEffects[dest] ?: 0L) + amount
            }
        }

        var rows = 0
        db.transaction {
            listOf(
                "audit_events", "app_settings", "balance_adjustments", "ledger_postings", "entries",
                "debt_movements", "debts", "counterparties", "session_sources", "session_orders",
                "work_sessions", "fund_operations", "funds", "tags", "money_sources"
            ).forEach { db.execute("DELETE FROM $it") }

            val sourceIds = mutableMapOf<String, String>()
            sources.forEach { element ->
                val row = element as JsonObject
                val oldId = row.string("id") ?: Ids.next("src")
                val id = if (row.string("is_system") == "1") com.pocketengine.core.db.Seed.SPF_ID else Ids.next("src")
                sourceIds[oldId] = id
                db.execute(
                    "INSERT INTO money_sources (id, name, type, allow_negative, is_system, is_archived, archived_at, sort_order, created_at) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    listOf(
                        id,
                        row.string("name") ?: "Nguồn",
                        row.string("type") ?: "cash",
                        row.string("allow_negative")?.toLongOrNull() ?: 0L,
                        row.string("is_system")?.toLongOrNull() ?: 0L,
                        row.string("is_deleted")?.toLongOrNull() ?: 0L,
                        null,
                        rows.toLong(),
                        row.string("created_at") ?: now
                    )
                )
                rows++

                val oldBalance = row.string("balance")?.toDoubleOrNull()?.roundToLong() ?: 0L
                val balance = oldBalance - (entryEffects[oldId] ?: 0L)
                if (balance != 0L) {
                    db.execute(
                        "INSERT INTO ledger_postings (id, source_id, delta, reason, entry_id, ref_type, ref_id, " +
                            "reverses_posting_id, business_day, created_at) VALUES (?,?,?,?,?,?,?,?,?,?)",
                        listOf(
                            Ids.next("pst"), id, balance, "opening", null, "money_source", id, null,
                            Time.today(), now
                        )
                    )
                    rows++
                }
            }

            (tables["tags"] as? JsonArray)?.forEach { element ->
                val row = element as JsonObject
                db.execute(
                    "INSERT INTO tags (id, name, flow, color, is_default, is_archived, created_at) VALUES (?,?,?,?,?,?,?)",
                    listOf(
                        row.string("id") ?: Ids.next("tag"),
                        row.string("name") ?: "Khác",
                        row.string("flow") ?: "expense",
                        row.string("color") ?: "#94A3B8",
                        row.string("is_default")?.toLongOrNull() ?: 0L,
                        0L,
                        row.string("created_at") ?: now
                    )
                )
                rows++
            }

            val tagIds = db.query("SELECT id FROM tags").map { it.string("id") }.toSet()
            val fallbackExpense = com.pocketengine.core.db.Seed.TAG_EXP_OTHER
            val fallbackIncome = com.pocketengine.core.db.Seed.TAG_INC_OTHER
            if (!tagIds.contains(fallbackExpense)) {
                db.execute(
                    "INSERT INTO tags (id, name, flow, color, is_default, is_archived, created_at) VALUES (?,?,?,?,?,?,?)",
                    listOf(fallbackExpense, "Khác", "expense", "#94A3B8", 1L, 0L, now)
                )
            }
            if (!tagIds.contains(fallbackIncome)) {
                db.execute(
                    "INSERT INTO tags (id, name, flow, color, is_default, is_archived, created_at) VALUES (?,?,?,?,?,?,?)",
                    listOf(fallbackIncome, "Khác", "income", "#94A3B8", 1L, 0L, now)
                )
            }

            (tables["entries"] as? JsonArray)?.forEach { element ->
                val row = element as JsonObject
                val oldSource = row.string("source_id")
                val sourceId = oldSource?.let { sourceIds[it] }
                val oldDest = row.string("destination_source_id")
                val destId = oldDest?.let { sourceIds[it] }
                val kind = row.string("kind") ?: "expense"
                val amount = row.string("amount")?.toDoubleOrNull()?.roundToLong() ?: 0L
                if (amount <= 0 || (kind != "transfer" && sourceId == null)) return@forEach
                val entryId = Ids.next("ent")
                var tagId = row.string("tag_id")
                if (tagId != null && !db.query("SELECT id FROM tags WHERE id = ?", listOf(tagId)).any()) {
                    tagId = null
                }
                db.execute(
                    "INSERT INTO entries (id, kind, name, amount, source_id, destination_source_id, tag_id, photo_uri, " +
                        "is_non_cash, is_vehicle_cost, session_id, during_session_id, income_type, debt_movement_id, " +
                        "is_debt_principal, business_day, created_at, deleted_at) " +
                        "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
                    listOf(
                        entryId, kind, row.string("name") ?: "Giao dịch cũ", amount, sourceId, destId, tagId,
                        row.string("photo_path"),
                        0L, 0L, null, null,
                        if (kind == "income") "manual" else null,
                        null, 0L,
                        row.string("business_day") ?: Time.today(),
                        row.string("created_at") ?: now,
                        row.string("deleted_at")
                    )
                )
                rows++
                if (sourceId != null) {
                    val delta = if (kind == "expense") -amount else amount
                    db.execute(
                        "INSERT INTO ledger_postings (id, source_id, delta, reason, entry_id, ref_type, ref_id, " +
                            "reverses_posting_id, business_day, created_at) VALUES (?,?,?,?,?,?,?,?,?,?)",
                        listOf(
                            Ids.next("pst"), sourceId, delta, "entry", entryId, "entry", entryId, null,
                            row.string("business_day") ?: Time.today(), now
                        )
                    )
                    rows++
                }
                if (destId != null && kind == "transfer") {
                    db.execute(
                        "INSERT INTO ledger_postings (id, source_id, delta, reason, entry_id, ref_type, ref_id, " +
                            "reverses_posting_id, business_day, created_at) VALUES (?,?,?,?,?,?,?,?,?,?)",
                        listOf(
                            Ids.next("pst"), destId, amount, "entry", entryId, "entry", entryId, null,
                            row.string("business_day") ?: Time.today(), now
                        )
                    )
                    rows++
                }
            }
        }
        return RestoreResult(restoredTables = SchemaV1.tableNames.size, rowCount = rows)
    }

    private fun JsonObject.string(key: String): String? {
        val value = this[key] ?: return null
        if (value is JsonNull) return null
        return (value as JsonPrimitive).content
    }

    companion object {
        const val FORMAT = "dongtien-lite-backup"
    }
}
