package com.pocketengine.core.f04

import com.pocketengine.core.DomainException
import com.pocketengine.core.Engine
import com.pocketengine.core.db.JvmSqliteDatabase
import com.pocketengine.core.db.Seed
import com.pocketengine.core.db.queryLong
import com.pocketengine.core.util.Time
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate

class F04TagTest {

    private val db = JvmSqliteDatabase.seeded()
    private val engine = Engine(db)
    private val tags = TagService(db, engine.audit)
    private val stats = TagStats(db)
    private val today = Time.today()

    private fun source(amount: Long = 5_000_000L): String =
        engine.sources.createSource("Ví ${System.nanoTime()}", "cash", amount, false).id

    @Test
    fun `TC-F04-01 seed has eight tags and one default per flow`() {
        val all = tags.list()
        assertEquals(8, all.size)
        assertEquals(1, all.count { it.flow == "expense" && it.isDefault })
        assertEquals(1, all.count { it.flow == "income" && it.isDefault })
        assertEquals(Seed.TAG_EXP_OTHER, tags.list("expense").first { it.isDefault }.id)
    }

    @Test
    fun `TC-F04-02 duplicate name in same flow is rejected`() {
        assertThrows(DomainException::class.java) {
            tags.createTag("ăn uống", "expense", "#F97316")
        }
    }

    @Test
    fun `TC-F04-03 archiving a tag moves entries to default`() {
        val source = source()
        val tag = tags.createTag("Cà phê", "expense", "#123456")
        repeat(3) { index ->
            engine.entries.addEntry(
                "expense", "Cà phê $index", 20_000L, source,
                tagId = tag.id, businessDay = today
            )
        }
        tags.archiveTag(tag.id)
        val rows = db.query("SELECT tag_id FROM entries WHERE deleted_at IS NULL")
        assertEquals(3, rows.size)
        assertTrue(rows.all { it.string("tag_id") == Seed.TAG_EXP_OTHER })
        assertTrue(tags.find(tag.id)!!.isArchived)
        assertEquals(0L, db.queryLong("SELECT COUNT(*) AS c FROM entries WHERE tag_id = ?", listOf(tag.id)))
    }

    @Test
    fun `TC-F04-04 default tag cannot be archived`() {
        assertThrows(DomainException::class.java) { tags.archiveTag(Seed.TAG_EXP_OTHER) }
        assertThrows(DomainException::class.java) { tags.archiveTag(Seed.TAG_INC_OTHER) }
    }

    @Test
    fun `TC-F04-05 tag stats match report totals`() {
        val source = source()
        val coffee = tags.createTag("Cà phê", "expense", "#111111")
        repeat(7) { index ->
            engine.entries.addEntry(
                "expense", "Cà phê $index", 10_000L, source,
                tagId = coffee.id, businessDay = Time.daysAgo(index.toLong())
            )
        }
        repeat(3) { index ->
            engine.entries.addEntry(
                "expense", "Không tag $index", 5_000L, source,
                businessDay = Time.daysAgo(index.toLong())
            )
        }
        val range = DateRangePresets.last7d()
        val result = stats.tagStats("expense", range.fromDay, range.toDay)
        val totals = engine.reports.reportTotals(range.fromDay, range.toDay)
        assertEquals(totals.totalExpense, result.total)
        val other = result.stats.first { it.isOtherGroup }
        assertEquals(3L, other.count)
        assertEquals(15_000L, other.total)
        assertEquals(70_000L, result.stats.first { it.groupId == coffee.id }.total)
    }

    @Test
    fun `TC-F04-06 archived tag has no entries and no stats group`() {
        val source = source()
        val coffee = tags.createTag("Cà phê", "expense", "#111111")
        engine.entries.addEntry("expense", "Cà phê", 30_000L, source, tagId = coffee.id, businessDay = today)
        tags.archiveTag(coffee.id)
        val list = stats.listEntriesByTag("expense", coffee.id, today, today)
        assertTrue(list.isEmpty())
        val result = stats.tagStats("expense", today, today)
        assertTrue(result.stats.none { it.groupId == coffee.id })
        assertEquals(30_000L, result.total)
    }

    @Test
    fun `TC-F04-07 month preset runs from day one to today`() {
        val day = LocalDate.of(2026, 3, 10)
        val range = DateRangePresets.preset(DateRangePresets.MONTH, day)
        assertEquals("2026-03-01", range.fromDay)
        assertEquals("2026-03-10", range.toDay)
    }

    @Test
    fun `TC-F04-08 expense tag on income entry is rejected`() {
        val source = source()
        assertThrows(DomainException::class.java) {
            engine.entries.addEntry(
                "income", "Thu sai tag", 100_000L, source,
                tagId = Seed.TAG_EXP_FOOD, businessDay = today
            )
        }
    }

    @Test
    fun `other group merges untagged and archived tags`() {
        val source = source()
        val tag = tags.createTag("Tạm", "expense", "#222222")
        engine.entries.addEntry("expense", "A", 10_000L, source, tagId = tag.id, businessDay = today)
        engine.entries.addEntry("expense", "B", 10_000L, source, businessDay = today)
        tags.archiveTag(tag.id)
        val result = stats.tagStats("expense", today, today)
        val other = result.stats.first { it.isOtherGroup }
        assertEquals(2L, other.count)
        assertEquals(20_000L, other.total)
    }

    @Test
    fun `rename keeps uniqueness`() {
        val tag = tags.createTag("Trà sữa", "expense", "#333333")
        assertThrows(DomainException::class.java) {
            tags.updateTag(tag.id, "Ăn uống", "#444444")
        }
        val renamed = tags.updateTag(tag.id, "Trà sữa 2", "#444444")
        assertEquals("Trà sữa 2", renamed.name)
    }
}
