package com.pocketengine.core.util

import com.pocketengine.core.DomainException

/**
 * Parses user input into integer dong. Dots are thousand separators;
 * fractional input is rejected (SPEC G01).
 */
object Amounts {

    fun parse(input: String): Long {
        val cleaned = input.trim().replace(".", "").replace(" ", "").replace("\u00A0", "")
        if (cleaned.isEmpty()) throw DomainException("Hãy nhập số tiền.")
        if (!cleaned.all { it.isDigit() }) throw DomainException("Số tiền phải là số nguyên đồng.")
        val value = cleaned.toLongOrNull() ?: throw DomainException("Số tiền quá lớn.")
        if (value <= 0) throw DomainException("Số tiền phải lớn hơn 0.")
        return value
    }

    fun parseSigned(input: String): Long {
        val trimmed = input.trim().replace(".", "").replace(" ", "").replace("\u00A0", "")
        if (trimmed.isEmpty()) throw DomainException("Hãy nhập số tiền.")
        val negative = trimmed.startsWith("-")
        val digits = if (negative) trimmed.substring(1) else trimmed
        if (digits.isEmpty() || !digits.all { it.isDigit() }) {
            throw DomainException("Số tiền phải là số nguyên đồng.")
        }
        val value = digits.toLongOrNull() ?: throw DomainException("Số tiền quá lớn.")
        return if (negative) -value else value
    }

    fun parseOrNull(input: String): Long? = try {
        parse(input)
    } catch (e: DomainException) {
        null
    }
}
