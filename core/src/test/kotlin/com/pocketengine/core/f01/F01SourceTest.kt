package com.pocketengine.core.f01

import com.pocketengine.core.DomainException
import com.pocketengine.core.db.JvmSqliteDatabase
import com.pocketengine.core.db.Seed
import com.pocketengine.core.db.AuditLog
import com.pocketengine.core.db.insert
import com.pocketengine.core.f02.FundRepository
import com.pocketengine.core.util.Time
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class F01SourceTest {

    private val db = JvmSqliteDatabase.seeded()
    private val funds = FundRepository(db)
    private val balance = BalanceQuery(db, funds)
    private val audit = AuditLog(db)
    private val service = SourceService(db, balance, funds, audit)

    @Test
    fun `TC-F01-01 seed gives SPF and cash`() {
        val sources = service.list()
        assertEquals(2, sources.size)
        val spf = sources.first { it.isSystem }
        val cash = sources.first { !it.isSystem }
        assertEquals("SPF", spf.name)
        assertTrue(spf.allowNegative)
        assertEquals("Tiền mặt", cash.name)
        assertEquals(0L, balance.physical(cash.id))
    }

    @Test
    fun `TC-F01-02 create source with opening balance`() {
        val source = service.createSource("Ví Momo", "ewallet", 500_000L, false)
        assertEquals(500_000L, balance.physical(source.id))
        assertEquals(500_000L, balance.personalSpendable(source.id))
        val postings = db.query(
            "SELECT * FROM ledger_postings WHERE source_id = ? AND reason = 'opening'",
            listOf(source.id)
        )
        assertEquals(1, postings.size)
        assertEquals(500_000L, postings.first().long("delta"))
    }

    @Test
    fun `TC-F01-03 duplicate name is rejected case-insensitively`() {
        val before = service.list().size
        assertThrows(DomainException::class.java) {
            service.createSource("TIỀN MẶT", "cash", 0L, false)
        }
        assertEquals(before, service.list().size)
    }

    @Test
    fun `TC-F01-04 SPF name is reserved`() {
        assertThrows(DomainException::class.java) {
            service.createSource("spf", "cash", 0L, false)
        }
        assertEquals(2, service.list().size)
    }

    @Test
    fun `TC-F01-05 negative opening balance is rejected`() {
        assertThrows(DomainException::class.java) {
            service.createSource("Âm", "cash", -1L, false)
        }
        assertEquals(2, service.list().size)
    }

    @Test
    fun `TC-F01-06 archive needs zero balance`() {
        val source = service.createSource("Ví phụ", "ewallet", 10_000L, false)
        assertThrows(DomainException::class.java) { service.archiveSource(source.id) }

        db.transaction {
            db.insert(
                "ledger_postings",
                linkedMapOf(
                    "id" to "pst_spend",
                    "source_id" to source.id,
                    "delta" to -10_000L,
                    "reason" to "entry",
                    "business_day" to Time.today(),
                    "created_at" to Time.nowIso()
                )
            )
        }
        val totalBefore = balance.totalPersonalCash()
        service.archiveSource(source.id)
        assertTrue(service.get(source.id).isArchived)
        assertFalse(service.list().any { it.id == source.id })
        assertEquals(totalBefore, balance.totalPersonalCash())
    }

    @Test
    fun `TC-F01-07 system source cannot be renamed or archived`() {
        val spf = service.systemSource()
        assertThrows(DomainException::class.java) {
            service.updateSource(spf.id, "Ví mới", true)
        }
        assertThrows(DomainException::class.java) { service.archiveSource(spf.id) }
        assertEquals("SPF", service.get(spf.id).name)
        assertFalse(service.get(spf.id).isArchived)
    }

    @Test
    fun `TC-F01-08 cannot disable negative when balance is negative`() {
        val source = service.createSource("Cho âm", "bank", -5_000L, true)
        assertEquals(-5_000L, balance.physical(source.id))
        assertThrows(DomainException::class.java) {
            service.updateSource(source.id, "Cho âm", false)
        }
        assertTrue(service.get(source.id).allowNegative)
    }

    @Test
    fun `restore source returns it to active list`() {
        val source = service.createSource("Tạm", "cash", 0L, false)
        service.archiveSource(source.id)
        service.restoreSource(source.id)
        assertTrue(service.list().any { it.id == source.id })
    }

    @Test
    fun `balance query matches sum of postings`() {
        val source = service.createSource("Test", "cash", 100_000L, false)
        repeat(100) { index ->
            db.transaction {
                db.insert(
                    "ledger_postings",
                    linkedMapOf(
                        "id" to "pst_$index",
                        "source_id" to source.id,
                        "delta" to if (index % 2 == 0) 50L else -30L,
                        "reason" to "entry",
                        "business_day" to Time.today(),
                        "created_at" to Time.nowIso()
                    )
                )
            }
        }
        val expected = 100_000L + (50 until 100 step 2).count() * 0L +
            (0 until 100).sumOf { if (it % 2 == 0) 50L else -30L }
        assertEquals(expected, balance.physical(source.id))
    }

    @Test
    fun `seed ids are stable`() {
        assertEquals(Seed.SPF_ID, service.systemSource().id)
    }
}
