package com.pocketengine.core.f09

import com.pocketengine.core.DomainException
import com.pocketengine.core.Engine
import com.pocketengine.core.db.JvmSqliteDatabase
import com.pocketengine.core.db.queryLong
import com.pocketengine.core.util.Time
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class F09BackupTest {

    private val today = Time.today()

    private fun richEngine(): Engine {
        val db = JvmSqliteDatabase.seeded()
        val engine = Engine(db)
        val cash = engine.sources.createSource("Ví A", "cash", 2_000_000L, false).id
        val bank = engine.sources.createSource("Ngân hàng B", "bank", 1_000_000L, false).id

        val fund1 = engine.funds.createFund("Quỹ lớp", cash)
        engine.funds.earmark(fund1.id, 300_000L, today)
        val fund2 = engine.funds.createFund("Quỹ giữ hộ", bank)
        engine.funds.fundIn(fund2.id, 200_000L, today)

        repeat(50) { index ->
            engine.entries.addEntry(
                kind = if (index % 3 == 0) "income" else "expense",
                name = "Giao dịch $index",
                amount = 10_000L + index,
                sourceId = if (index % 2 == 0) cash else bank,
                businessDay = today
            )
        }

        val an = engine.debts.createCounterparty("An")
        val binh = engine.debts.createCounterparty("Bình")
        engine.debts.createDebt("receivable", an.id, 200_000L, today)
        engine.debts.createDebt("receivable", binh.id, 100_000L, today, sourceId = cash)
        engine.debts.createDebt("payable", an.id, 50_000L, today)
        engine.debts.createDebt("payable", binh.id, 70_000L, today)

        val sessionCash = engine.sources.createSource("Ví ca", "cash", 500_000L, false).id
        val s1 = engine.sessions.startSession(listOf(sessionCash))
        engine.sessionOrders.addSessionOrder(s1.id, "parttime", 40_000L, "Đơn 1")
        engine.sessionClose.closeSession(s1.id, mapOf(sessionCash to 560_000L))

        val s2 = engine.sessions.startSession(listOf(sessionCash))
        engine.sessionOrders.addSessionOrder(s2.id, "hub", 60_000L, "Hub 1")
        engine.sessionClose.closeSession(s2.id, mapOf(sessionCash to 620_000L))
        return engine
    }

    private fun verify(db: JvmSqliteDatabase): Pair<Long, Long> {
        val physical = db.query("SELECT id FROM money_sources WHERE is_archived = 0")
            .sumOf { engine( db).balance.physical(it.string("id")) }
        return physical to 0L
    }

    private fun engine(db: JvmSqliteDatabase) = Engine(db)

    @Test
    fun `TC-F09-01 round trip restores everything`() {
        val source = richEngine()
        val json = source.backupExporter.export()

        val target = JvmSqliteDatabase.seeded()
        val targetEngine = Engine(target)
        val result = targetEngine.backupRestorer.restore(json)
        assertTrue(result.restoredTables == 15)

        assertEquals(
            source.balance.totalPersonalCash(),
            targetEngine.balance.totalPersonalCash()
        )
        assertEquals(
            source.funds.listAll().map { it.balance }.sorted(),
            targetEngine.funds.listAll().map { it.balance }.sorted()
        )
        val sourceDebts = source.debtQuery.totals()
        val targetDebts = targetEngine.debtQuery.totals()
        assertEquals(sourceDebts.receivable, targetDebts.receivable)
        assertEquals(sourceDebts.payable, targetDebts.payable)
        assertEquals(
            source.db.queryLong("SELECT COUNT(*) AS c FROM work_sessions"),
            target.queryLong("SELECT COUNT(*) AS c FROM work_sessions")
        )
        assertEquals(
            source.db.queryLong("SELECT COUNT(*) AS c FROM entries"),
            target.queryLong("SELECT COUNT(*) AS c FROM entries")
        )
    }

    @Test
    fun `TC-F09-02 truncated file is rejected and data stays`() {
        val engine = richEngine()
        val json = engine.backupExporter.export()
        val truncated = json.substring(0, json.length / 2)
        val before = engine.db.queryLong("SELECT COUNT(*) AS c FROM entries")
        assertThrows(DomainException::class.java) { engine.backupRestorer.restore(truncated) }
        assertEquals(before, engine.db.queryLong("SELECT COUNT(*) AS c FROM entries"))
    }

    @Test
    fun `TC-F09-03 missing table is rejected before writing`() {
        val engine = richEngine()
        val json = engine.backupExporter.export()
        val tampered = mutate(json) { tables, _ ->
            tables.remove("ledger_postings")
        }
        val before = engine.db.queryLong("SELECT COUNT(*) AS c FROM entries")
        assertThrows(DomainException::class.java) { engine.backupRestorer.restore(tampered) }
        assertEquals(before, engine.db.queryLong("SELECT COUNT(*) AS c FROM entries"))
    }

    @Test
    fun `TC-F09-04 wrong checksum is rejected`() {
        val engine = richEngine()
        val json = engine.backupExporter.export()
        val tampered = json.replaceFirst("\"checksum\":\"", "\"checksum\":\"00")
        assertThrows(DomainException::class.java) { engine.backupRestorer.restore(tampered) }
    }

    @Test
    fun `TC-F09-05 entry pointing to a missing source is rejected`() {
        val engine = richEngine()
        val json = engine.backupExporter.export()
        val tampered = mutate(json) { tables, _ ->
            val entries = tables["entries"]!!.jsonArray.toMutableList()
            val first = entries.first().jsonObject.toMutableMap()
            first["source_id"] = JsonPrimitive("src_missing")
            entries[0] = JsonObject(first)
            tables["entries"] = JsonArray(entries)
        }
        val before = engine.db.queryLong("SELECT COUNT(*) AS c FROM entries")
        assertThrows(DomainException::class.java) { engine.backupRestorer.restore(tampered) }
        assertEquals(before, engine.db.queryLong("SELECT COUNT(*) AS c FROM entries"))
    }

    @Test
    fun `TC-F09-06 legacy v2 file is converted`() {
        val legacy = legacyJson()
        val db = JvmSqliteDatabase.seeded()
        val engine = Engine(db)
        assertTrue(engine.legacyImporter.isLegacy(legacy))
        val result = engine.legacyImporter.import(legacy)
        assertEquals(3L, db.queryLong("SELECT COUNT(*) AS c FROM money_sources"))
        assertEquals(40L, db.queryLong("SELECT COUNT(*) AS c FROM entries"))
        val total = db.query("SELECT id FROM money_sources")
            .sumOf { engine.balance.physical(it.string("id")) }
        // Old file has 1M + 2M + 3M; conversion must keep the total exact.
        assertEquals(6_000_000L, total)
        assertTrue(result.rowCount > 0)
    }

    @Test
    fun `TC-F09-07 cancel at confirmation changes nothing`() {
        val engine = richEngine()
        val json = engine.backupExporter.export()
        val before = engine.db.queryLong("SELECT COUNT(*) AS c FROM entries")
        assertThrows(DomainException::class.java) { engine.backupRestorer.restore(json, confirmed = false) }
        assertEquals(before, engine.db.queryLong("SELECT COUNT(*) AS c FROM entries"))
    }

    @Test
    fun `TC-F09-08 negative fund balance in file is rejected`() {
        val engine = richEngine()
        val json = engine.backupExporter.export()
        val tampered = mutate(json) { tables, _ ->
            val operations = tables["fund_operations"]!!.jsonArray.toMutableList()
            val first = operations.first().jsonObject.toMutableMap()
            first["fund_delta"] = JsonPrimitive(-999_999L)
            operations[0] = JsonObject(first)
            tables["fund_operations"] = JsonArray(operations)
        }
        val before = engine.db.queryLong("SELECT COUNT(*) AS c FROM fund_operations")
        assertThrows(DomainException::class.java) { engine.backupRestorer.restore(tampered) }
        assertEquals(before, engine.db.queryLong("SELECT COUNT(*) AS c FROM fund_operations"))
    }

    @Test
    fun `export is deterministic for the same data`() {
        val engine = richEngine()
        val first = engine.backupExporter.export(now = "2026-01-01T00:00:00+07:00")
        val second = engine.backupExporter.export(now = "2026-01-01T00:00:00+07:00")
        assertEquals(first, second)
    }

    @Test
    fun `pin is not exported by default`() {
        val engine = richEngine()
        engine.pin.setPin("123456")
        val json = engine.backupExporter.export()
        assertTrue(!json.contains("pin_hash"))
    }

    private fun mutate(json: String, block: (MutableMap<String, JsonElement>, JsonObject) -> Unit): String {
        val document = Json.parseToJsonElement(json).jsonObject
        val tables = document["tables"]!!.jsonObject.toMutableMap()
        block(tables, document)
        val tablesObject = JsonObject(tables)
        val counts = JsonObject(
            tables.mapValues { (_, value) -> JsonPrimitive((value as JsonArray).size) }
        )
        val rebuilt = JsonObject(
            linkedMapOf(
                "format" to JsonPrimitive(BackupExporter.FORMAT),
                "version" to JsonPrimitive(BackupExporter.VERSION),
                "exported_at" to JsonPrimitive("2026-01-01T00:00:00+07:00"),
                "counts" to counts,
                "checksum" to JsonPrimitive(BackupExporter.checksum(tablesObject)),
                "tables" to tablesObject
            )
        )
        return Json.encodeToString(JsonElement.serializer(), rebuilt)
    }

    private fun legacyJson(): String {
        val sources = (1..3).joinToString(",") { index ->
            """{"id":"src_$index","name":"Nguồn $index","type":"cash","balance":${index * 1_000_000},"allow_negative":0,"is_system":0,"is_deleted":0,"created_at":"2025-01-01T00:00:00"}"""
        }
        val entries = (1..40).joinToString(",") { index ->
            """{"id":"ent_$index","kind":"expense","name":"Cũ $index","amount":1000,"source_id":"src_1","destination_source_id":null,"tag_id":null,"photo_path":null,"session_id":null,"income_type":null,"debt_movement_id":null,"business_day":"2025-01-01","created_at":"2025-01-01T00:00:00","deleted_at":null}"""
        }
        val tags = """{"id":"tag_exp_other","name":"Khác","flow":"expense","color":"#94A3B8","is_default":1,"created_at":"2025-01-01T00:00:00"}"""
        return """
            {"format":"dongtien-lite-backup","version":2,"exported_at":"2025-01-01T00:00:00",
             "tables":{
               "money_sources":[$sources],
               "entries":[$entries],
               "tags":[$tags],
               "debts":[],"debt_movements":[],"work_sessions":[],"session_earnings":[],
               "audit_events":[],"balance_adjustments":[],"app_settings":[]
             }}
        """.trimIndent()
    }
}
