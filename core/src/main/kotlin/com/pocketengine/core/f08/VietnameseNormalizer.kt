package com.pocketengine.core.f08

import java.text.Normalizer

/** Lowercase, strip Vietnamese accents (NFD), đ→d, collapse spaces. */
object VietnameseNormalizer {

    fun normalize(input: String): String {
        if (input.isEmpty()) return ""
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        val noMarks = buildString(decomposed.length) {
            decomposed.forEach { char ->
                if (Character.getType(char) != Character.NON_SPACING_MARK.toInt()) append(char)
            }
        }
        val lower = noMarks.lowercase().replace('đ', 'd').replace('Đ', 'D')
        return lower.replace(Regex("\\s+"), " ").trim()
    }

    fun matches(haystack: String, needle: String): Boolean =
        needle.isBlank() || normalize(haystack).contains(normalize(needle))
}
