package com.pocketengine.core.db

import com.pocketengine.core.util.Time

/**
 * First-run seed (SPEC 2.1, 2.7, 2.15): system source SPF, default cash
 * source, 8 tags, and default app settings. Runs once.
 */
object Seed {

    const val SPF_ID = "src_spf_system"
    const val CASH_ID = "src_cash_default"

    const val TAG_EXP_FOOD = "tag_exp_food"
    const val TAG_EXP_FUEL = "tag_exp_fuel"
    const val TAG_EXP_VEHICLE = "tag_exp_vehicle"
    const val TAG_EXP_OTHER = "tag_exp_other"
    const val TAG_EXP_DEBT = "tag_exp_debt"
    const val TAG_INC_SALARY = "tag_inc_salary"
    const val TAG_INC_OTHER = "tag_inc_other"
    const val TAG_INC_DEBT = "tag_inc_debt"

    fun isSeeded(db: SqlDatabase): Boolean =
        db.queryLong("SELECT COUNT(*) AS c FROM money_sources") > 0

    fun run(db: SqlDatabase, now: String = Time.nowIso()) {
        db.transaction {
            SettingsStore(db).ensureDefaults()
            if (isSeeded(db)) return@transaction

            db.insert(
                "money_sources",
                linkedMapOf(
                    "id" to SPF_ID,
                    "name" to "SPF",
                    "type" to "system_spf",
                    "allow_negative" to 1,
                    "is_system" to 1,
                    "is_archived" to 0,
                    "archived_at" to null,
                    "sort_order" to 0,
                    "created_at" to now
                )
            )
            db.insert(
                "money_sources",
                linkedMapOf(
                    "id" to CASH_ID,
                    "name" to "Tiền mặt",
                    "type" to "cash",
                    "allow_negative" to 0,
                    "is_system" to 0,
                    "is_archived" to 0,
                    "archived_at" to null,
                    "sort_order" to 1,
                    "created_at" to now
                )
            )

            tags.forEach { tag -> insertTag(db, tag, now) }
        }
    }

    data class SeedTag(val id: String, val name: String, val flow: String, val color: String, val isDefault: Boolean)

    val tags: List<SeedTag> = listOf(
        SeedTag(TAG_EXP_FOOD, "Ăn uống", "expense", "#F97316", false),
        SeedTag(TAG_EXP_FUEL, "Xăng xe", "expense", "#EAB308", false),
        SeedTag(TAG_EXP_VEHICLE, "Chi phí chạy xe", "expense", "#0EA5E9", false),
        SeedTag(TAG_EXP_OTHER, "Khác", "expense", "#94A3B8", true),
        SeedTag(TAG_EXP_DEBT, "Trả nợ", "expense", "#EF4444", false),
        SeedTag(TAG_INC_SALARY, "Lương / Thưởng", "income", "#22C55E", false),
        SeedTag(TAG_INC_OTHER, "Khác", "income", "#94A3B8", true),
        SeedTag(TAG_INC_DEBT, "Nhận trả nợ", "income", "#3B82F6", false)
    )

    /** Tags that must never be archived. */
    val systemTags: Set<String> = setOf(TAG_EXP_OTHER, TAG_INC_OTHER, TAG_EXP_DEBT, TAG_INC_DEBT)

    private fun insertTag(db: SqlDatabase, tag: SeedTag, now: String) {
        db.insert(
            "tags",
            linkedMapOf(
                "id" to tag.id,
                "name" to tag.name,
                "flow" to tag.flow,
                "color" to tag.color,
                "is_default" to if (tag.isDefault) 1 else 0,
                "is_archived" to 0,
                "created_at" to now
            )
        )
    }
}
