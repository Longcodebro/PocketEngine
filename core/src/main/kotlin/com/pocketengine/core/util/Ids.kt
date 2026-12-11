package com.pocketengine.core.util

import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import java.util.UUID

object Ids {
    fun next(prefix: String): String =
        prefix + "_" + UUID.randomUUID().toString().replace("-", "").take(12)
}

object Time {
    fun nowIso(): String = OffsetDateTime.now().withNano(0).toString()

    fun today(): String = LocalDate.now().toString()

    fun todayDate(): LocalDate = LocalDate.now()

    fun daysAgo(days: Long): String = LocalDate.now().minusDays(days).toString()

    fun isValidDay(day: String): Boolean = try {
        LocalDate.parse(day)
        true
    } catch (e: DateTimeParseException) {
        false
    }

    fun isFuture(day: String): Boolean = try {
        LocalDate.parse(day).isAfter(LocalDate.now())
    } catch (e: DateTimeParseException) {
        true
    }

    fun dayOf(iso: String): String = try {
        OffsetDateTime.parse(iso).toLocalDate().toString()
    } catch (e: DateTimeParseException) {
        iso.take(10)
    }

    fun plusMillisIso(millis: Long): String =
        OffsetDateTime.now().plusNanos(millis * 1_000_000).withNano(0).toString()
}

/** Money is always a Long number of dong (SPEC G01). */
object Money {
    fun format(amount: Long): String {
        val negative = amount < 0
        val digits = Math.abs(amount).toString()
        val grouped = StringBuilder()
        var count = 0
        for (i in digits.length - 1 downTo 0) {
            grouped.append(digits[i])
            count++
            if (count % 3 == 0 && i > 0) grouped.append('.')
        }
        val text = grouped.reverse().toString()
        return if (negative) "-$text đ" else "$text đ"
    }
}
