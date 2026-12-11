package com.pocketengine.core.f10

import com.pocketengine.core.DomainException
import com.pocketengine.core.db.JvmSqliteDatabase
import com.pocketengine.core.db.SettingsStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class F10PinTest {

    private val db = JvmSqliteDatabase.seeded()
    private val settings = SettingsStore(db)
    private val pin = PinService(db, settings)
    private val now = "2026-03-01T10:00:00+07:00"

    @Test
    fun `TC-F10-01 set and verify pin`() {
        pin.setPin("123456", now)
        assertTrue(settings.get(SettingsStore.PIN_HASH) != null)
        assertTrue(settings.get(SettingsStore.PIN_SALT) != null)
        assertTrue(pin.verifyPin("123456", now))
    }

    @Test
    fun `TC-F10-02 invalid pin formats are rejected`() {
        listOf("abcdef", "12345", "1234567", "12 34").forEach { bad ->
            assertThrows(DomainException::class.java) { pin.setPin(bad, now) }
        }
        assertTrue(!pin.hasPin())
    }

    @Test
    fun `TC-F10-03 wrong pin increments counter`() {
        pin.setPin("123456", now)
        assertTrue(!pin.verifyPin("654321", now))
        assertEquals(1L, pin.failedCount())
    }

    @Test
    fun `TC-F10-04 five failures lock even the correct pin`() {
        pin.setPin("123456", now)
        repeat(5) { pin.verifyPin("000000", now) }
        assertTrue(pin.lockedSeconds(now) > 0)
        val error = assertThrows(DomainException::class.java) { pin.verifyPin("123456", now) }
        assertTrue(error.message!!.contains("khóa"))
    }

    @Test
    fun `TC-F10-05 lock survives a new service instance`() {
        pin.setPin("123456", now)
        repeat(5) { pin.verifyPin("000000", now) }
        val fresh = PinService(db, SettingsStore(db))
        assertThrows(DomainException::class.java) { fresh.verifyPin("123456", now) }
        assertTrue(fresh.lockedSeconds(now) > 0)
    }

    @Test
    fun `TC-F10-06 disabling pin removes protection`() {
        pin.setPin("123456", now)
        pin.setBiometric(true)
        pin.disablePin()
        assertTrue(!pin.hasPin())
        assertTrue(pin.verifyPin("000000", now))
        assertTrue(!pin.isBiometricEnabled())
    }

    @Test
    fun `TC-F10-07 changing pin creates a new salt`() {
        pin.setPin("123456", now)
        val oldSalt = settings.get(SettingsStore.PIN_SALT)
        pin.setPin("111111", now)
        val newSalt = settings.get(SettingsStore.PIN_SALT)
        assertNotEquals(oldSalt, newSalt)
        assertTrue(pin.verifyPin("111111", now))
        assertTrue(!pin.verifyPin("123456", now))
    }

    @Test
    fun `lock length grows with each stage`() {
        pin.setPin("123456", now)
        repeat(5) { pin.verifyPin("000000", now) }
        assertEquals(1L, settings.getLong(SettingsStore.PIN_LOCK_STAGE))
        assertEquals(30L, pin.lockedSeconds(now))
    }

    @Test
    fun `auto lock waits for the configured time`() {
        pin.setPin("123456", now)
        val autoLock = AutoLock(settings)
        autoLock.recordBackground(now)
        assertTrue(!autoLock.shouldLock("2026-03-01T10:01:00+07:00"))
        assertTrue(autoLock.shouldLock("2026-03-01T10:10:00+07:00"))

        settings.set(SettingsStore.AUTO_LOCK_MS, "0")
        assertTrue(!autoLock.shouldLock("2026-03-01T11:00:00+07:00"))
    }

    @Test
    fun `no pin means no auto lock`() {
        val autoLock = AutoLock(settings)
        autoLock.recordBackground("2026-01-01T00:00:00+07:00")
        assertTrue(!autoLock.shouldLock("2026-03-01T00:00:00+07:00"))
    }
}
