package com.spendly.core

import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Extracts dates in the formats Indian banks use: 21-11-2026 · 21/11/26 · 21.11.2026 · 21-Nov-26 · 21 Nov 2026 ·
 * 21Nov26 · 2026-11-21 · Nov 21, 2026. Numeric dates are read day-first.
 */
class DateExtractor(private val referenceDate: LocalDateTime = LocalDateTime.now()) {

    fun extractDate(text: String): LocalDateTime? {
        val best = listOfNotNull(isoDate(text), numericDate(text), dayMonthNameDate(text), monthNameDayDate(text))
            .minByOrNull { it.first }?.second ?: return null
        return applyTime(text, best)
    }

    private fun isoDate(text: String): Pair<Int, LocalDateTime>? {
        for (match in ISO.findAll(text)) {
            val date = make(int(match, 1), int(match, 2), int(match, 3)) ?: continue
            return match.range.first to date
        }
        return null
    }

    private fun numericDate(text: String): Pair<Int, LocalDateTime>? {
        for (match in NUMERIC.findAll(text)) {
            var first = int(match, 1) ?: continue
            var second = int(match, 2) ?: continue
            val rawYear = int(match, 3) ?: continue
            if (second > 12 && first <= 12) { val swap = first; first = second; second = swap }
            val date = make(normalizeYear(rawYear), second, first) ?: continue
            return match.range.first to date
        }
        return null
    }

    private fun dayMonthNameDate(text: String): Pair<Int, LocalDateTime>? {
        for (match in DAY_MONTH_NAME.findAll(text)) {
            val day = int(match, 1) ?: continue
            val month = month(match.groups[2]?.value) ?: continue
            val year = int(match, 3)?.let(::normalizeYear) ?: inferredYear(month, day)
            val date = make(year, month, day) ?: continue
            return match.range.first to date
        }
        return null
    }

    private fun monthNameDayDate(text: String): Pair<Int, LocalDateTime>? {
        for (match in MONTH_NAME_DAY.findAll(text)) {
            val month = month(match.groups[1]?.value) ?: continue
            val day = int(match, 2) ?: continue
            val year = int(match, 3)?.let(::normalizeYear) ?: inferredYear(month, day)
            val date = make(year, month, day) ?: continue
            return match.range.first to date
        }
        return null
    }

    private fun applyTime(text: String, date: LocalDateTime): LocalDateTime {
        val match = TIME.find(text) ?: return date
        var hour = int(match, 1) ?: return date
        val minute = int(match, 2) ?: return date
        if (hour >= 24 || minute >= 60) return date
        val second = (int(match, 3) ?: 0).coerceIn(0, 59)
        when (match.groups[4]?.value?.lowercase()) {
            "pm" -> if (hour < 12) hour += 12
            "am" -> if (hour == 12) hour = 0
        }
        return date.withHour(hour).withMinute(minute).withSecond(second)
    }

    private fun int(match: MatchResult, group: Int): Int? = match.groups[group]?.value?.toIntOrNull()

    private fun normalizeYear(year: Int): Int = if (year < 100) 2000 + year else year

    private fun inferredYear(month: Int, day: Int): Int {
        val year = referenceDate.year
        val candidate = make(year, month, day)
        // A year-less date in the future most likely belongs to last year.
        return if (candidate != null && candidate.isAfter(referenceDate.plusDays(1))) year - 1 else year
    }

    private fun make(year: Int?, month: Int?, day: Int?): LocalDateTime? {
        if (year == null || month == null || day == null) return null
        if (month !in 1..12 || day !in 1..31 || year !in 1990..2100) return null
        return try {
            LocalDate.of(year, month, day).atTime(12, 0)
        } catch (_: DateTimeException) {
            null
        }
    }

    companion object {
        private val MONTHS = mapOf(
            "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6,
            "jul" to 7, "aug" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12
        )
        private const val MONTH_ALT =
            "jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?"

        private val ISO = pattern("""\b(\d{4})-(\d{1,2})-(\d{1,2})\b""")
        private val NUMERIC = pattern("""\b(\d{1,2})[\-/.](\d{1,2})[\-/.](\d{2,4})\b""")
        private val DAY_MONTH_NAME = pattern("""\b(\d{1,2})(?:st|nd|rd|th)?[\s\-/.]*(""" + MONTH_ALT + """)[\s\-/.,']*(\d{2,4})?(?![:\d])\b""")
        private val MONTH_NAME_DAY = pattern("""\b(""" + MONTH_ALT + """)[\s\-/.]*(\d{1,2})(?:st|nd|rd|th)?,?\s*(\d{4})?\b""")
        private val TIME = pattern("""\b(\d{1,2}):(\d{2})(?::(\d{2}))?\s*(am|pm)?\b""")

        private fun month(text: String?): Int? = text?.lowercase()?.take(3)?.let { MONTHS[it] }
    }
}
