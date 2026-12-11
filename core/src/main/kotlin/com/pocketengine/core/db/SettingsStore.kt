package com.pocketengine.core.db

/** `app_settings` key/value store with the defaults from SPEC 2.15. */
class SettingsStore(private val db: SqlDatabase) {

    fun get(key: String): String? =
        db.queryOne("SELECT value FROM app_settings WHERE key = ?", listOf(key))?.stringOrNull("value")

    fun set(key: String, value: String?) {
        db.execute(
            "INSERT INTO app_settings(key, value) VALUES(?, ?) " +
                "ON CONFLICT(key) DO UPDATE SET value = excluded.value",
            listOf(key, value)
        )
    }

    fun getLong(key: String, fallback: Long = 0L): Long = get(key)?.toLongOrNull() ?: fallback

    fun getBool(key: String, fallback: Boolean = false): Boolean =
        if (get(key) == null) fallback else get(key) == "1"

    fun setBool(key: String, value: Boolean) = set(key, if (value) "1" else "0")

    fun ensureDefaults() {
        db.transaction {
            defaults.forEach { (key, value) ->
                if (get(key) == null) set(key, value)
            }
        }
    }

    companion object {
        const val PIN_HASH = "pin_hash"
        const val PIN_SALT = "pin_salt"
        const val PIN_FAILED_COUNT = "pin_failed_count"
        const val PIN_LOCKED_UNTIL = "pin_locked_until"
        const val PIN_LOCK_STAGE = "pin_lock_stage"
        const val BIOMETRIC_ENABLED = "biometric_enabled"
        const val AUTO_LOCK_MS = "auto_lock_ms"
        const val LAST_BACKGROUND_AT = "last_background_at"
        const val ALLOW_SPEND_LOCKED_FUNDS = "allow_spend_locked_funds"
        const val BACKUP_INCLUDE_PIN = "backup_include_pin"

        /** key -> default value as stored text. */
        val defaults: Map<String, String?> = linkedMapOf(
            PIN_HASH to null,
            PIN_SALT to null,
            PIN_FAILED_COUNT to "0",
            PIN_LOCKED_UNTIL to null,
            PIN_LOCK_STAGE to "0",
            BIOMETRIC_ENABLED to "0",
            AUTO_LOCK_MS to "300000",
            LAST_BACKGROUND_AT to null,
            ALLOW_SPEND_LOCKED_FUNDS to "0",
            BACKUP_INCLUDE_PIN to "0"
        )
    }
}
