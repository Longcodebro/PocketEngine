package com.pocketengine.core.f09

import com.pocketengine.core.DomainException
import com.pocketengine.core.db.SchemaV1
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.util.Time
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

data class RestoreResult(val restoredTables: Int, val rowCount: Int)

/**
 * Replaces all data in one transaction after full validation. Any error
 * leaves the current database untouched (SPEC F09, G14).
 */
class BackupRestorer(private val db: SqlDatabase) {

    private val deleteOrder = listOf(
        "audit_events", "app_settings", "balance_adjustments", "ledger_postings", "entries",
        "debt_movements", "debts", "counterparties", "session_sources", "session_orders",
        "work_sessions", "fund_operations", "funds", "tags", "money_sources"
    )

    private val insertOrder = listOf(
        "money_sources", "tags", "work_sessions", "counterparties", "funds", "debts",
        "debt_movements", "entries", "ledger_postings", "balance_adjustments",
        "session_sources", "session_orders", "fund_operations", "audit_events", "app_settings"
    )

    fun restore(json: String, confirmed: Boolean = true): RestoreResult {
        val document = parse(json)
        if (!confirmed) throw DomainException("Đã hủy khôi phục.")

        val tables = document["tables"] as? JsonObject
            ?: throw DomainException("File sao lưu không hợp lệ.")

        val missing = SchemaV1.tableNames.filter { tables[it] == null }
        if (missing.isNotEmpty()) {
            throw DomainException("File sao lưu thiếu bảng: ${missing.joinToString(", ")}")
        }

        val counts = document["counts"] as? JsonObject
            ?: throw DomainException("File sao lưu không hợp lệ.")
        SchemaV1.tableNames.forEach { name ->
            val array = tables[name] as? JsonArray ?: throw DomainException("Bảng $name không hợp lệ.")
            val declared = (counts[name] as? JsonPrimitive)?.longOrNull
                ?: throw DomainException("Thiếu số đếm bảng $name.")
            if (declared != array.size.toLong()) {
                throw DomainException("Số đếm bảng $name không khớp.")
            }
        }

        val expected = (document["checksum"] as? JsonPrimitive)?.content
            ?: throw DomainException("File sao lưu thiếu checksum.")
        if (expected != BackupExporter.checksum(tables)) {
            throw DomainException("Checksum không khớp. File có thể bị sửa.")
        }

        validateReferences(tables)
        validateMoney(tables)

        var rows = 0
        db.transaction {
            deleteOrder.forEach { table -> db.execute("DELETE FROM $table") }
            insertOrder.forEach { table ->
                val array = tables[table] as JsonArray
                array.forEach { element ->
                    val obj = element as JsonObject
                    insertRow(table, obj)
                    rows++
                }
            }
            verifyPostings(tables)
        }
        return RestoreResult(restoredTables = SchemaV1.tableNames.size, rowCount = rows)
    }

    private fun parse(json: String): JsonObject {
        val element = try {
            Json.parseToJsonElement(json)
        } catch (e: Exception) {
            throw DomainException("File sao lưu không hợp lệ.")
        }
        val document = element as? JsonObject ?: throw DomainException("File sao lưu không hợp lệ.")
        val format = (document["format"] as? JsonPrimitive)?.content
        val version = (document["version"] as? JsonPrimitive)?.content
        if (format != BackupExporter.FORMAT || version != BackupExporter.VERSION.toString()) {
            throw DomainException("Định dạng sao lưu không được hỗ trợ.")
        }
        return document
    }

    private fun insertRow(table: String, obj: JsonObject) {
        val columns = obj.keys.toList()
        val sql = "INSERT INTO $table (${columns.joinToString(", ")}) VALUES (${columns.joinToString(", ") { "?" }})"
        val values = columns.map { column -> valueOf(obj[column]!!) }
        db.execute(sql, values)
    }

    private fun valueOf(element: JsonElement): Any? = when (element) {
        is JsonNull -> null
        is JsonPrimitive -> if (element.isString) element.content else element.content.toLongOrNull() ?: element.content
        else -> element.toString()
    }

    private fun idsOf(tables: JsonObject, table: String): Set<String> =
        (tables[table] as JsonArray).mapNotNull { (it as JsonObject)["id"]?.let { id -> (id as JsonPrimitive).content } }.toSet()

    private fun validateReferences(tables: JsonObject) {
        val sources = idsOf(tables, "money_sources")
        val tags = idsOf(tables, "tags")
        val sessions = idsOf(tables, "work_sessions")
        val funds = idsOf(tables, "funds")
        val counterparties = idsOf(tables, "counterparties")
        val debts = idsOf(tables, "debts")
        val entries = idsOf(tables, "entries")
        val movements = idsOf(tables, "debt_movements")
        val postings = idsOf(tables, "ledger_postings")

        fun requireIn(value: String?, set: Set<String>, message: String) {
            if (value != null && !set.contains(value)) throw DomainException(message)
        }

        (tables["entries"] as JsonArray).forEach { element ->
            val row = element as JsonObject
            requireIn(row.string("source_id"), sources, "Giao dịch trỏ tới nguồn không tồn tại.")
            requireIn(row.string("destination_source_id"), sources, "Giao dịch trỏ tới nguồn không tồn tại.")
            requireIn(row.string("tag_id"), tags, "Giao dịch trỏ tới tag không tồn tại.")
            requireIn(row.string("session_id"), sessions, "Giao dịch trỏ tới phiên không tồn tại.")
            requireIn(row.string("during_session_id"), sessions, "Giao dịch trỏ tới phiên không tồn tại.")
            requireIn(row.string("debt_movement_id"), movements, "Giao dịch trỏ tới biến động nợ không tồn tại.")
        }
        (tables["ledger_postings"] as JsonArray).forEach { element ->
            val row = element as JsonObject
            requireIn(row.string("source_id"), sources, "Bút toán trỏ tới nguồn không tồn tại.")
            requireIn(row.string("entry_id"), entries, "Bút toán trỏ tới giao dịch không tồn tại.")
            requireIn(row.string("reverses_posting_id"), postings, "Bút toán đảo trỏ tới bút toán không tồn tại.")
        }
        (tables["funds"] as JsonArray).forEach { element ->
            requireIn((element as JsonObject).string("storage_source_id"), sources, "Quỹ trỏ tới nguồn không tồn tại.")
        }
        (tables["fund_operations"] as JsonArray).forEach { element ->
            requireIn((element as JsonObject).string("fund_id"), funds, "Thao tác quỹ trỏ tới quỹ không tồn tại.")
        }
        (tables["debts"] as JsonArray).forEach { element ->
            requireIn((element as JsonObject).string("counterparty_id"), counterparties, "Khoản nợ trỏ tới đối tượng không tồn tại.")
        }
        (tables["debt_movements"] as JsonArray).forEach { element ->
            requireIn((element as JsonObject).string("debt_id"), debts, "Biến động nợ trỏ tới khoản nợ không tồn tại.")
        }
        (tables["session_sources"] as JsonArray).forEach { element ->
            val row = element as JsonObject
            requireIn(row.string("session_id"), sessions, "Phiên nguồn không tồn tại.")
            requireIn(row.string("source_id"), sources, "Nguồn của phiên không tồn tại.")
        }
        (tables["session_orders"] as JsonArray).forEach { element ->
            requireIn((element as JsonObject).string("session_id"), sessions, "Đơn trỏ tới phiên không tồn tại.")
        }
    }

    private fun validateMoney(tables: JsonObject) {
        val fundBalances = mutableMapOf<String, Long>()
        (tables["fund_operations"] as JsonArray).forEach { element ->
            val row = element as JsonObject
            val fundId = row.string("fund_id") ?: return@forEach
            val delta = row.long("fund_delta") ?: 0L
            fundBalances[fundId] = (fundBalances[fundId] ?: 0L) + delta
        }
        fundBalances.forEach { (fundId, balance) ->
            if (balance < 0) throw DomainException("Quỹ $fundId có số dư âm trong file sao lưu.")
        }
        (tables["debts"] as JsonArray).forEach { element ->
            val row = element as JsonObject
            val original = row.long("original_amount") ?: 0L
            val remaining = row.long("remaining_amount") ?: 0L
            if (remaining < 0 || remaining > original) {
                throw DomainException("Số tiền còn nợ không hợp lệ trong file sao lưu.")
            }
        }
    }

    private fun verifyPostings(tables: JsonObject) {
        SchemaV1.tableNames.forEach { table ->
            val expected = (tables[table] as JsonArray).size.toLong()
            val actual = db.query("SELECT COUNT(*) AS c FROM $table").first().long("c")
            if (expected != actual) throw DomainException("Khôi phục bảng $table không đủ dữ liệu.")
        }
    }

    private fun JsonObject.string(key: String): String? {
        val value = this[key] ?: return null
        if (value is JsonNull) return null
        return (value as JsonPrimitive).content
    }

    private fun JsonObject.long(key: String): Long? {
        val value = this[key] ?: return null
        if (value is JsonNull) return null
        return (value as JsonPrimitive).content.toLongOrNull()
    }

    fun now(): String = Time.nowIso()
}
