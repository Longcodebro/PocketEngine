package com.pocketengine.core.f10

import com.pocketengine.core.DomainException
import com.pocketengine.core.db.SettingsStore
import com.pocketengine.core.db.SqlDatabase
import com.pocketengine.core.util.Time
import java.security.SecureRandom
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * PIN storage and lockout. PBKDF2-HMAC-SHA256 with a random salt.
 * The failed counter and lock time live in the database (SPEC F10).
 */
class PinService(
    private val db: SqlDatabase,
    private val settings: SettingsStore = SettingsStore(db)
) {

    fun hasPin(): Boolean = settings.get(SettingsStore.PIN_HASH) != null

    fun setPin(pin: String, now: String = Time.nowIso()) {
        if (pin.length != 6 || !pin.all { it in '0'..'9' }) {
            throw DomainException("PIN phải gồm 6 chữ số.")
        }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = hash(pin, salt)
        db.transaction {
            settings.set(SettingsStore.PIN_SALT, salt.toHex())
            settings.set(SettingsStore.PIN_HASH, hash.toHex())
            settings.set(SettingsStore.PIN_FAILED_COUNT, "0")
            settings.set(SettingsStore.PIN_LOCKED_UNTIL, null)
            settings.set(SettingsStore.PIN_LOCK_STAGE, "0")
        }
    }

    fun verifyPin(pin: String, now: String = Time.nowIso()): Boolean {
        val storedHash = settings.get(SettingsStore.PIN_HASH) ?: return true
        val storedSalt = settings.get(SettingsStore.PIN_SALT) ?: return true

        val lockedUntil = settings.get(SettingsStore.PIN_LOCKED_UNTIL)
        if (lockedUntil != null) {
            val seconds = secondsUntil(lockedUntil, now)
            if (seconds > 0) throw DomainException("PIN đang bị khóa, thử lại sau $seconds giây.")
        }

        val candidate = hash(pin, storedSalt.fromHex())
        if (candidate.toHex() == storedHash) {
            db.transaction {
                settings.set(SettingsStore.PIN_FAILED_COUNT, "0")
                settings.set(SettingsStore.PIN_LOCK_STAGE, "0")
                settings.set(SettingsStore.PIN_LOCKED_UNTIL, null)
            }
            return true
        }

        db.transaction {
            val failed = settings.getLong(SettingsStore.PIN_FAILED_COUNT, 0L) + 1
            settings.set(SettingsStore.PIN_FAILED_COUNT, failed.toString())
            if (failed >= 5) {
                val stage = settings.getLong(SettingsStore.PIN_LOCK_STAGE, 0L).toInt().coerceAtMost(2)
                val seconds = LOCK_STAGES[stage]
                settings.set(
                    SettingsStore.PIN_LOCKED_UNTIL,
                    OffsetDateTime.parse(now).plusSeconds(seconds).toString()
                )
                settings.set(SettingsStore.PIN_LOCK_STAGE, (stage + 1).toString())
            }
        }
        return false
    }

    fun disablePin() {
        db.transaction {
            settings.set(SettingsStore.PIN_HASH, null)
            settings.set(SettingsStore.PIN_SALT, null)
            settings.set(SettingsStore.BIOMETRIC_ENABLED, "0")
            settings.set(SettingsStore.PIN_FAILED_COUNT, "0")
            settings.set(SettingsStore.PIN_LOCKED_UNTIL, null)
            settings.set(SettingsStore.PIN_LOCK_STAGE, "0")
        }
    }

    fun failedCount(): Long = settings.getLong(SettingsStore.PIN_FAILED_COUNT, 0L)

    fun lockedSeconds(now: String = Time.nowIso()): Long {
        val lockedUntil = settings.get(SettingsStore.PIN_LOCKED_UNTIL) ?: return 0L
        return secondsUntil(lockedUntil, now)
    }

    fun setBiometric(enabled: Boolean) {
        if (enabled && !hasPin()) throw DomainException("Hãy đặt PIN trước khi bật sinh trắc học.")
        settings.setBool(SettingsStore.BIOMETRIC_ENABLED, enabled)
    }

    fun isBiometricEnabled(): Boolean = settings.getBool(SettingsStore.BIOMETRIC_ENABLED, false)

    private fun secondsUntil(until: String, now: String): Long {
        val untilTime = try {
            OffsetDateTime.parse(until)
        } catch (e: DateTimeParseException) {
            return 0L
        }
        val nowTime = try {
            OffsetDateTime.parse(now)
        } catch (e: DateTimeParseException) {
            OffsetDateTime.now()
        }
        val diff = untilTime.toEpochSecond() - nowTime.toEpochSecond()
        return if (diff > 0) diff else 0L
    }

    private fun hash(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun String.fromHex(): ByteArray =
        chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    companion object {
        const val ITERATIONS = 120_000
        val LOCK_STAGES = listOf(30L, 60L, 120L)
    }
}

/** Auto lock after the app stays in the background (SPEC F10). */
class AutoLock(private val settings: SettingsStore) {

    fun recordBackground(now: String = Time.nowIso()) {
        settings.set(SettingsStore.LAST_BACKGROUND_AT, now)
    }

    fun shouldLock(now: String = Time.nowIso()): Boolean {
        if (settings.get(SettingsStore.PIN_HASH) == null) return false
        val autoLockMs = settings.getLong(SettingsStore.AUTO_LOCK_MS, 300_000L)
        if (autoLockMs <= 0L) return false
        val last = settings.get(SettingsStore.LAST_BACKGROUND_AT) ?: return false
        val lastTime = try {
            OffsetDateTime.parse(last)
        } catch (e: DateTimeParseException) {
            return false
        }
        val nowTime = try {
            OffsetDateTime.parse(now)
        } catch (e: DateTimeParseException) {
            OffsetDateTime.now()
        }
        val elapsed = nowTime.toInstant().toEpochMilli() - lastTime.toInstant().toEpochMilli()
        return elapsed >= autoLockMs
    }

    fun clearBackground() {
        settings.set(SettingsStore.LAST_BACKGROUND_AT, null)
    }
}
