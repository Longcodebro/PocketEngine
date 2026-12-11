package com.pocketengine.core.f08

/** Live summary bar shown above search results (SPEC F08, G20). */
data class SearchSummaryView(
    val entryCount: Long,
    val hitCount: Int,
    val income: Long,
    val expense: Long
) {
    val net: Long get() = income - expense
}

object SearchSummary {

    fun of(result: SearchResult): SearchSummaryView = SearchSummaryView(
        entryCount = result.summary.count,
        hitCount = result.hits.size,
        income = result.summary.totalIncome,
        expense = result.summary.totalExpense
    )

    fun chips(filters: SearchFilters): List<String> {
        val chips = mutableListOf<String>()
        filters.types.forEach { chips.add(labelOf(it)) }
        if (filters.tagIds.isNotEmpty()) chips.add("${filters.tagIds.size} tag")
        if (filters.sourceIds.isNotEmpty()) chips.add("${filters.sourceIds.size} nguồn")
        if (filters.fundIds.isNotEmpty()) chips.add("${filters.fundIds.size} quỹ")
        filters.exactAmount?.let { chips.add("Đúng $it đ") }
        if (filters.minAmount != null || filters.maxAmount != null) {
            chips.add("${filters.minAmount ?: 0} … ${filters.maxAmount ?: "∞"} đ")
        }
        if (filters.hasPhoto) chips.add("Có ảnh")
        if (filters.vehicleCost) chips.add("Chi phí chạy xe")
        if (filters.inTrash) chips.add("Thùng rác")
        if (filters.counterpartyId != null) chips.add("Đối tượng nợ")
        if (filters.sessionId != null) chips.add("Phiên")
        return chips
    }

    fun labelOf(type: String): String = when (type) {
        "income" -> "Thu"
        "expense" -> "Chi"
        "transfer" -> "Chuyển khoản"
        "fund" -> "Giao dịch quỹ"
        "debt" -> "Nợ – Trả nợ"
        "session" -> "Kết toán phiên"
        "hub_payout" -> "Tiền ca Hub"
        "reconcile" -> "Đối soát"
        else -> type
    }
}
