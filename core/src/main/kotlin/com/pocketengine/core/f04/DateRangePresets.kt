package com.pocketengine.core.f04

import com.pocketengine.core.DomainException
import java.time.LocalDate
import java.time.YearMonth

data class DateRange(val fromDay: String, val toDay: String) {
    fun contains(day: String): Boolean = day >= fromDay && day <= toDay
}

/** One shared time-filter implementation for every module (SPEC F04). */
object DateRangePresets {

    const val TODAY = "today"
    const val LAST_7D = "7d"
    const val LAST_14D = "14d"
    const val MONTH = "month"
    const val LAST_MONTH = "lastMonth"
    const val CUSTOM = "custom"

    val all = listOf(TODAY, LAST_7D, LAST_14D, MONTH, LAST_MONTH, CUSTOM)

    fun today(today: LocalDate = LocalDate.now()): DateRange =
        DateRange(today.toString(), today.toString())

    fun last7d(today: LocalDate = LocalDate.now()): DateRange =
        DateRange(today.minusDays(6).toString(), today.toString())

    fun last14d(today: LocalDate = LocalDate.now()): DateRange =
        DateRange(today.minusDays(13).toString(), today.toString())

    /** From the 1st of the current month up to today (not the end of month). */
    fun month(today: LocalDate = LocalDate.now()): DateRange =
        DateRange(today.withDayOfMonth(1).toString(), today.toString())

    fun lastMonth(today: LocalDate = LocalDate.now()): DateRange {
        val month = YearMonth.from(today).minusMonths(1)
        return DateRange(month.atDay(1).toString(), month.atEndOfMonth().toString())
    }

    fun custom(fromDay: String, toDay: String): DateRange {
        if (fromDay > toDay) throw DomainException("Ngày bắt đầu phải trước ngày kết thúc.")
        return DateRange(fromDay, toDay)
    }

    fun preset(name: String, today: LocalDate = LocalDate.now()): DateRange = when (name) {
        TODAY -> today(today)
        LAST_7D -> last7d(today)
        LAST_14D -> last14d(today)
        MONTH -> month(today)
        LAST_MONTH -> lastMonth(today)
        else -> throw DomainException("Bộ lọc thời gian không hợp lệ.")
    }

    fun label(name: String): String = when (name) {
        TODAY -> "Hôm nay"
        LAST_7D -> "7 ngày"
        LAST_14D -> "14 ngày"
        MONTH -> "Tháng này"
        LAST_MONTH -> "Tháng trước"
        else -> "Tùy chọn"
    }
}
