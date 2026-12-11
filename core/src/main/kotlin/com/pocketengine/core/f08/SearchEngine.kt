package com.pocketengine.core.f08

import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.f03.Entry
import com.pocketengine.core.f03.ReportEngine
import com.pocketengine.core.f03.ReportTotals

data class SearchFilters(
    val query: String = "",
    val types: Set<String> = emptySet(),
    val fromDay: String,
    val toDay: String,
    val minAmount: Long? = null,
    val maxAmount: Long? = null,
    val exactAmount: Long? = null,
    val sourceIds: Set<String> = emptySet(),
    val fundIds: Set<String> = emptySet(),
    val tagIds: Set<String> = emptySet(),
    val counterpartyId: String? = null,
    val sessionId: String? = null,
    val hasPhoto: Boolean = false,
    val vehicleCost: Boolean = false,
    val inTrash: Boolean = false,
    val sort: String = "newest"
)

data class SearchHit(
    val recordType: String,
    val id: String,
    val businessDay: String,
    val amount: Long,
    val title: String,
    val subtitle: String = ""
) {
    val typeLabel: String
        get() = when (recordType) {
            "income" -> "Thu"
            "expense" -> "Chi"
            "transfer" -> "Chuyển khoản"
            "fund" -> "Giao dịch quỹ"
            "debt" -> "Nợ – Trả nợ"
            "session" -> "Kết toán phiên"
            "session_order" -> "Đơn trong phiên"
            "hub_payout" -> "Tiền ca Hub"
            "reconcile" -> "Đối soát"
            else -> recordType
        }
}

data class SearchResult(
    val hits: List<SearchHit>,
    val summary: ReportTotals,
    val entryMatches: List<Entry>
)

/**
 * One search across entries, funds, debts, sessions, orders and
 * reconciliations. Read only; totals come from the report engine.
 */
class SearchEngine(
    private val db: SqlDatabase,
    private val reports: ReportEngine
) {

    fun search(filters: SearchFilters): SearchResult {
        val q = VietnameseNormalizer.normalize(filters.query)
        val entries = entryHits(filters, q)
        val hits = mutableListOf<SearchHit>()
        hits.addAll(entries.second)
        if (filters.types.isEmpty() || filters.types.contains("fund")) {
            hits.addAll(fundHits(filters, q))
        }
        if (filters.types.isEmpty() || filters.types.contains("debt")) {
            hits.addAll(debtHits(filters, q))
        }
        if (filters.types.isEmpty() || filters.types.contains("session")) {
            hits.addAll(sessionHits(filters, q))
            hits.addAll(orderHits(filters, q))
        }
        if (filters.types.isEmpty() || filters.types.contains("reconcile")) {
            hits.addAll(reconcileHits(filters, q))
        }
        val filtered = hits.filter { filters.types.isEmpty() || filters.types.contains(it.recordType) }
        return SearchResult(
            hits = sort(filtered, filters.sort),
            summary = reports.totalsForEntries(entries.first),
            entryMatches = entries.first
        )
    }

    private fun entryHits(filters: SearchFilters, q: String): Pair<List<Entry>, List<SearchHit>> {
        val trash = if (filters.inTrash) "e.deleted_at IS NOT NULL" else "e.deleted_at IS NULL"
        val rows = db.query(
            """
            SELECT e.*, t.name AS tag_name, s.name AS source_name, d.name AS dest_name
            FROM entries e
            LEFT JOIN tags t ON t.id = e.tag_id
            LEFT JOIN money_sources s ON s.id = e.source_id
            LEFT JOIN money_sources d ON d.id = e.destination_source_id
            WHERE e.business_day BETWEEN ? AND ? AND $trash
            ORDER BY e.business_day DESC, e.created_at DESC
            """.trimIndent(),
            listOf(filters.fromDay, filters.toDay)
        )
        val entries = mutableListOf<Entry>()
        val hits = mutableListOf<SearchHit>()
        rows.forEach { row ->
            val entry = Entry.from(row)
            if (filters.sourceIds.isNotEmpty() &&
                !filters.sourceIds.contains(entry.sourceId) &&
                !filters.sourceIds.contains(entry.destinationSourceId)
            ) return@forEach
            if (filters.tagIds.isNotEmpty() && !filters.tagIds.contains(entry.tagId)) return@forEach
            if (!amountOk(filters, entry.amount)) return@forEach
            if (filters.hasPhoto && entry.photoUri == null) return@forEach
            if (filters.vehicleCost && !entry.isVehicleCost) return@forEach
            if (filters.sessionId != null &&
                entry.sessionId != filters.sessionId && entry.duringSessionId != filters.sessionId
            ) return@forEach
            if (filters.counterpartyId != null && entry.debtMovementId == null) return@forEach
            val blob = listOf(
                entry.name,
                row.string("tag_name"),
                row.string("source_name"),
                row.string("dest_name")
            ).joinToString(" ")
            if (q.isNotEmpty() && !VietnameseNormalizer.normalize(blob).contains(q)) return@forEach
            entries.add(entry)
            hits.add(
                SearchHit(
                    recordType = when {
                        entry.kind == "income" && entry.incomeType == "hub_payout" -> "hub_payout"
                        entry.kind == "income" -> "income"
                        entry.kind == "expense" -> "expense"
                        else -> "transfer"
                    },
                    id = entry.id,
                    businessDay = entry.businessDay,
                    amount = entry.amount,
                    title = entry.name,
                    subtitle = row.string("source_name") + " · " + row.string("tag_name")
                )
            )
        }
        return entries to hits
    }

    private fun fundHits(filters: SearchFilters, q: String): List<SearchHit> {
        if (filters.exactAmount != null && filters.fundIds.isEmpty()) return emptyList()
        val rows = db.query(
            """
            SELECT fo.*, f.name AS fund_name, s.name AS source_name
            FROM fund_operations fo
            JOIN funds f ON f.id = fo.fund_id
            LEFT JOIN money_sources s ON s.id = fo.source_id
            WHERE fo.business_day BETWEEN ? AND ?
            """.trimIndent(),
            listOf(filters.fromDay, filters.toDay)
        )
        return rows.mapNotNull { row ->
            if (filters.fundIds.isNotEmpty() && !filters.fundIds.contains(row.string("fund_id"))) return@mapNotNull null
            if (filters.sourceIds.isNotEmpty() &&
                !filters.sourceIds.contains(row.stringOrNull("source_id")) &&
                !filters.sourceIds.contains(row.stringOrNull("destination_source_id"))
            ) return@mapNotNull null
            val amount = row.long("amount")
            if (filters.exactAmount != null && amount != filters.exactAmount) return@mapNotNull null
            if (filters.minAmount != null && amount < filters.minAmount) return@mapNotNull null
            if (filters.maxAmount != null && amount > filters.maxAmount) return@mapNotNull null
            val blob = listOf(row.string("fund_name"), row.stringOrNull("note") ?: "", row.string("source_name"))
                .joinToString(" ")
            if (q.isNotEmpty() && !VietnameseNormalizer.normalize(blob).contains(q)) return@mapNotNull null
            SearchHit(
                recordType = "fund",
                id = row.string("id"),
                businessDay = row.string("business_day"),
                amount = amount,
                title = "${row.string("fund_name")} · ${row.string("kind")}",
                subtitle = row.stringOrNull("note") ?: ""
            )
        }
    }

    private fun debtHits(filters: SearchFilters, q: String): List<SearchHit> {
        val rows = db.query(
            """
            SELECT dm.*, d.direction, c.name AS person
            FROM debt_movements dm
            JOIN debts d ON d.id = dm.debt_id
            JOIN counterparties c ON c.id = d.counterparty_id
            WHERE dm.business_day BETWEEN ? AND ?
            """.trimIndent(),
            listOf(filters.fromDay, filters.toDay)
        )
        return rows.mapNotNull { row ->
            val personId = row.string("debt_id")
            val cp = db.query(
                "SELECT counterparty_id FROM debts WHERE id = ?", listOf(personId)
            ).firstOrNull()?.stringOrNull("counterparty_id")
            if (filters.counterpartyId != null && filters.counterpartyId != cp) return@mapNotNull null
            if (filters.sourceIds.isNotEmpty() && !filters.sourceIds.contains(row.stringOrNull("source_id"))) return@mapNotNull null
            val amount = row.long("amount")
            if (!amountOk(filters, amount)) return@mapNotNull null
            val blob = "${row.string("person")} ${row.string("kind")}"
            if (q.isNotEmpty() && !VietnameseNormalizer.normalize(blob).contains(q)) return@mapNotNull null
            SearchHit(
                recordType = "debt",
                id = row.string("id"),
                businessDay = row.string("business_day"),
                amount = amount,
                title = "${row.string("person")} · ${row.string("kind")}",
                subtitle = if (row.string("direction") == "receivable") "Phải thu" else "Phải trả"
            )
        }
    }

    private fun sessionHits(filters: SearchFilters, q: String): List<SearchHit> {
        val rows = db.query(
            """
            SELECT ws.*, COALESCE(SUM(ss.delta), 0) AS total
            FROM work_sessions ws LEFT JOIN session_sources ss ON ss.session_id = ws.id
            WHERE substr(ws.started_at, 1, 10) BETWEEN ? AND ?
            GROUP BY ws.id
            """.trimIndent(),
            listOf(filters.fromDay, filters.toDay)
        )
        return rows.mapNotNull { row ->
            val id = row.string("id")
            if (filters.sessionId != null && filters.sessionId != id) return@mapNotNull null
            if (filters.sourceIds.isNotEmpty()) {
                val inSession = db.query(
                    "SELECT COUNT(*) AS c FROM session_sources WHERE session_id = ? AND source_id IN (" +
                        filters.sourceIds.joinToString(", ") { "?" } + ")",
                    listOf(id) + filters.sourceIds.toList()
                ).first().long("c")
                if (inSession == 0L) return@mapNotNull null
            }
            val amount = row.long("total")
            if (filters.exactAmount != null && amount != filters.exactAmount) return@mapNotNull null
            val blob = row.stringOrNull("note") ?: ""
            if (q.isNotEmpty() && !VietnameseNormalizer.normalize(blob).contains(q)) return@mapNotNull null
            SearchHit(
                recordType = "session",
                id = id,
                businessDay = row.string("started_at").take(10),
                amount = amount,
                title = "Phiên ${row.string("started_at").take(16)}",
                subtitle = row.string("status")
            )
        }
    }

    private fun orderHits(filters: SearchFilters, q: String): List<SearchHit> {
        if (filters.sessionId == null && q.isEmpty()) return emptyList()
        val rows = db.query(
            """
            SELECT so.* FROM session_orders so
            JOIN work_sessions ws ON ws.id = so.session_id
            WHERE so.deleted_at IS NULL AND substr(ws.started_at, 1, 10) BETWEEN ? AND ?
            """.trimIndent(),
            listOf(filters.fromDay, filters.toDay)
        )
        return rows.mapNotNull { row ->
            val sessionId = row.string("session_id")
            if (filters.sessionId != null && filters.sessionId != sessionId) return@mapNotNull null
            val blob = listOf(row.stringOrNull("order_ref") ?: "", row.stringOrNull("note") ?: "").joinToString(" ")
            if (q.isNotEmpty() && !VietnameseNormalizer.normalize(blob).contains(q)) return@mapNotNull null
            SearchHit(
                recordType = "session_order",
                id = row.string("id"),
                businessDay = row.string("created_at").take(10),
                amount = row.long("expected_fee"),
                title = row.stringOrNull("order_ref") ?: row.string("order_type"),
                subtitle = "${row.string("order_type")} · ${row.long("order_count")} đơn"
            )
        }
    }

    private fun reconcileHits(filters: SearchFilters, q: String): List<SearchHit> {
        val rows = db.query(
            """
            SELECT ba.*, s.name AS source_name FROM balance_adjustments ba
            JOIN money_sources s ON s.id = ba.source_id
            WHERE substr(ba.created_at, 1, 10) BETWEEN ? AND ?
            """.trimIndent(),
            listOf(filters.fromDay, filters.toDay)
        )
        return rows.mapNotNull { row ->
            if (filters.sourceIds.isNotEmpty() && !filters.sourceIds.contains(row.string("source_id"))) return@mapNotNull null
            val amount = row.long("actual_balance") - row.long("previous_balance")
            if (filters.exactAmount != null && amount != filters.exactAmount) return@mapNotNull null
            val blob = listOf(row.string("source_name"), row.stringOrNull("note") ?: "").joinToString(" ")
            if (q.isNotEmpty() && !VietnameseNormalizer.normalize(blob).contains(q)) return@mapNotNull null
            SearchHit(
                recordType = "reconcile",
                id = row.string("id"),
                businessDay = row.string("created_at").take(10),
                amount = amount,
                title = "Đối soát ${row.string("source_name")}",
                subtitle = row.stringOrNull("note") ?: ""
            )
        }
    }

    private fun amountOk(filters: SearchFilters, amount: Long): Boolean {
        if (filters.exactAmount != null) return amount == filters.exactAmount
        if (filters.minAmount != null && amount < filters.minAmount) return false
        if (filters.maxAmount != null && amount > filters.maxAmount) return false
        return true
    }

    private fun sort(hits: List<SearchHit>, sort: String): List<SearchHit> = when (sort) {
        "oldest" -> hits.sortedWith(compareBy({ it.businessDay }, { it.id }))
        "amount_desc" -> hits.sortedByDescending { it.amount }
        "amount_asc" -> hits.sortedBy { it.amount }
        else -> hits.sortedWith(compareByDescending<SearchHit> { it.businessDay }.thenByDescending { it.id })
    }
}
