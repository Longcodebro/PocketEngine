package com.pocketengine.core.f08

import com.pocketengine.core.Engine
import com.pocketengine.core.db.JvmSqliteDatabase
import com.pocketengine.core.db.Seed
import com.pocketengine.core.util.Time
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate

class F08SearchTest {

    private val db = JvmSqliteDatabase.seeded()
    private val engine = Engine(db)
    private val search = engine.search
    private val today = Time.today()

    private fun source(name: String, amount: Long): String =
        engine.sources.createSource(name, "cash", amount, false).id

    private fun searchAll(query: String = "", block: (SearchFilters) -> SearchFilters = { it }) =
        search.search(block(SearchFilters(query = query, fromDay = "2000-01-01", toDay = "2100-01-01")))

    @Test
    fun `TC-F08-01 accent-free search finds Vietnamese names`() {
        val source = source("Ví tìm", 1_000_000L)
        engine.entries.addEntry("expense", "Đổ xăng", 50_000L, source, businessDay = today)
        engine.entries.addEntry("expense", "Ăn trưa", 40_000L, source, businessDay = today)
        val xang = searchAll("do xang")
        assertEquals(1, xang.hits.size)
        assertEquals("Đổ xăng", xang.hits.first().title)
        val trua = searchAll("an trua")
        assertEquals(1, trua.hits.size)
        assertEquals("Ăn trưa", trua.hits.first().title)
    }

    @Test
    fun `TC-F08-02 search finds tags sources funds and counterparties`() {
        val source = source("Ngân hàng A", 1_000_000L)
        val tag = engine.tagService.createTag("Cà phê", "expense", "#123456")
        engine.entries.addEntry("expense", "Ly sữa", 30_000L, source, tagId = tag.id, businessDay = today)
        val fund = engine.funds.createFund("Quỹ lớp", source)
        engine.funds.fundIn(fund.id, 100_000L, today)
        val an = engine.debts.createCounterparty("Nguyễn Văn A")
        engine.debts.createDebt("receivable", an.id, 200_000L, today)

        assertTrue(searchAll("ca phe").hits.isNotEmpty())
        assertTrue(searchAll("ngan hang a").hits.isNotEmpty())
        assertTrue(searchAll("quy lop").hits.isNotEmpty())
        assertTrue(searchAll("nguyen van a").hits.isNotEmpty())
    }

    @Test
    fun `TC-F08-03 type filter keeps only selected kinds`() {
        val source = source("Ví lọc", 2_000_000L)
        val fund = engine.funds.createFund("Quỹ lọc", source)
        engine.entries.addEntry("expense", "Chi lọc", 50_000L, source, businessDay = today)
        engine.entries.addEntry("income", "Thu lọc", 100_000L, source, businessDay = today)
        engine.entries.addEntry("transfer", "Chuyển lọc", 10_000L, source, destinationSourceId = Seed.SPF_ID, businessDay = today)
        engine.funds.fundIn(fund.id, 30_000L, today)

        val result = searchAll("loc") { it.copy(types = setOf("expense", "fund")) }
        assertTrue(result.hits.all { it.recordType == "expense" || it.recordType == "fund" })
        assertTrue(result.hits.none { it.recordType == "transfer" })
        assertTrue(result.hits.any { it.recordType == "fund" })
    }

    @Test
    fun `TC-F08-04 exact amount filter`() {
        val source = source("Ví số", 1_000_000L)
        engine.entries.addEntry("expense", "Lệch", 37_000L, source, businessDay = today)
        engine.entries.addEntry("expense", "Khác", 50_000L, source, businessDay = today)
        val result = searchAll { it.copy(exactAmount = 37_000L) }
        assertEquals(1, result.hits.size)
        assertEquals(37_000L, result.hits.first().amount)
    }

    @Test
    fun `TC-F08-05 time presets filter days`() {
        val source = source("Ví ngày", 1_000_000L)
        engine.entries.addEntry("expense", "Hôm nay", 10_000L, source, businessDay = today)
        engine.entries.addEntry("expense", "Mười ngày", 20_000L, source, businessDay = Time.daysAgo(10))
        val oldDay = LocalDate.now().minusMonths(1).withDayOfMonth(5).toString()
        engine.entries.addEntry("expense", "Cũ", 30_000L, source, businessDay = oldDay)

        fun titles(from: String, to: String) = search
            .search(SearchFilters(fromDay = from, toDay = to))
            .hits.map { it.title }

        val seven = com.pocketengine.core.f04.DateRangePresets.last7d()
        assertEquals(listOf("Hôm nay"), titles(seven.fromDay, seven.toDay))

        val month = com.pocketengine.core.f04.DateRangePresets.month()
        val monthTitles = titles(month.fromDay, month.toDay)
        assertTrue(monthTitles.contains("Hôm nay"))
        assertTrue(!monthTitles.contains("Cũ"))

        val previous = com.pocketengine.core.f04.DateRangePresets.lastMonth()
        val lastTitles = titles(previous.fromDay, previous.toDay)
        assertTrue(lastTitles.contains("Cũ"))
        assertTrue(!lastTitles.contains("Hôm nay"))
    }

    @Test
    fun `TC-F08-06 tag filter is OR`() {
        val source = source("Ví tag lọc", 1_000_000L)
        val x = engine.tagService.createTag("Tag X", "expense", "#111111")
        val y = engine.tagService.createTag("Tag Y", "expense", "#222222")
        engine.entries.addEntry("expense", "Mua X", 10_000L, source, tagId = x.id, businessDay = today)
        engine.entries.addEntry("expense", "Mua Y", 20_000L, source, tagId = y.id, businessDay = today)
        engine.entries.addEntry("expense", "Không tag", 30_000L, source, businessDay = today)

        val both = searchAll { it.copy(tagIds = setOf(x.id, y.id)) }
        assertEquals(2, both.hits.size)
        val onlyX = searchAll { it.copy(tagIds = setOf(x.id)) }
        assertEquals(1, onlyX.hits.size)
        assertEquals("Mua X", onlyX.hits.first().title)
    }

    @Test
    fun `TC-F08-07 sorting by amount desc`() {
        val source = source("Ví sắp xếp", 2_000_000L)
        engine.entries.addEntry("expense", "A", 10_000L, source, businessDay = today)
        engine.entries.addEntry("expense", "B", 500_000L, source, businessDay = today)
        engine.entries.addEntry("expense", "C", 50_000L, source, businessDay = today)
        val result = searchAll("") { it.copy(types = setOf("expense"), sort = "amount_desc") }
        assertEquals(listOf(500_000L, 50_000L, 10_000L), result.hits.map { it.amount })
    }

    @Test
    fun `TC-F08-08 summary excludes transfers funds and loan principal`() {
        val source = source("Ví tổng hợp", 2_000_000L)
        engine.entries.addEntry("income", "Thu", 300_000L, source, businessDay = today)
        engine.entries.addEntry("expense", "Chi", 200_000L, source, businessDay = today)
        engine.entries.addEntry("transfer", "Chuyển", 1_000_000L, source, destinationSourceId = Seed.SPF_ID, businessDay = today)
        val fund = engine.funds.createFund("Quỹ tổng hợp", source)
        engine.funds.fundIn(fund.id, 500_000L, today)
        val an = engine.debts.createCounterparty("An")
        engine.debts.createDebt("receivable", an.id, 400_000L, today, sourceId = source)

        val result = search.search(
            SearchFilters(fromDay = today, toDay = today)
        )
        assertEquals(300_000L, result.summary.totalIncome)
        assertEquals(200_000L, result.summary.totalExpense)
        assertEquals(100_000L, result.summary.net)
        assertTrue(result.hits.any { it.recordType == "fund" })
        assertTrue(result.hits.any { it.recordType == "debt" })
        assertTrue(result.hits.any { it.recordType == "transfer" })
    }

    @Test
    fun `TC-F08-09 trash entries are hidden and never counted`() {
        val source = source("Ví rác", 1_000_000L)
        val entry = engine.entries.addEntry("expense", "Bỏ đi", 70_000L, source, businessDay = today)
        engine.entries.moveEntryToTrash(entry.id)

        val normal = search.search(SearchFilters(fromDay = today, toDay = today))
        assertEquals(0, normal.hits.size)
        assertEquals(0L, normal.summary.totalExpense)

        val trash = search.search(SearchFilters(fromDay = today, toDay = today, inTrash = true))
        assertEquals(1, trash.hits.size)
        assertEquals(0L, trash.summary.totalExpense)
    }

    @Test
    fun `TC-F08-10 spf report does not subtract vehicle cost twice`() {
        val cash = source("Ví SPF", 500_000L)
        val session = engine.sessions.startSession(listOf(cash))
        engine.sessionOrders.addDuringSessionEntry(
            session.id, "expense", "Xăng", 50_000L, cash, businessDay = today, isVehicleCost = true
        )
        engine.sessionClose.closeSession(session.id, mapOf(cash to 550_000L))
        val report = engine.sessionReport.report(today, today)
        assertEquals(100_000L, report.netIncome)
        assertEquals(50_000L, report.vehicleCost)
        assertEquals(150_000L, report.grossIncome)
    }

    @Test
    fun `normalizer strips accents and đ`() {
        assertEquals("do xang", VietnameseNormalizer.normalize("Đổ  Xăng"))
        assertEquals("an trua", VietnameseNormalizer.normalize("Ăn trưa"))
        assertEquals("", VietnameseNormalizer.normalize("   "))
    }
}
