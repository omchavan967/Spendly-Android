package com.spendly.core

import java.math.BigDecimal

internal fun pattern(source: String): Regex = Regex(source, RegexOption.IGNORE_CASE)

object TextNormalizer {
    /** Lower-cases and replaces punctuation with spaces, padded so whole-word checks can use contains(" word "). */
    fun wordPadded(text: String): String {
        val builder = StringBuilder(text.length)
        for (char in text.lowercase()) builder.append(if (char.isLetterOrDigit()) char else ' ')
        val collapsed = builder.split(' ').filter { it.isNotEmpty() }.joinToString(" ")
        return " $collapsed "
    }

    fun tokens(text: String): List<String> = wordPadded(text).split(' ').filter { it.isNotEmpty() }

    fun collapseWhitespace(text: String): String = text.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
}

data class ExtractedAmount(val value: BigDecimal, val role: Role, val position: Int) {
    enum class Role { TRANSACTION, BALANCE, LIMIT }
}

/**
 * Finds amounts written as ₹1,299 · Rs 1,299 · Rs.1,299 · INR 1299 · 1,299.00 INR · Indian Rupees 1,00,000 · 1.299,00
 * and labels each one as a transaction, balance or limit amount.
 */
object AmountExtractor {
    private const val NUMBER = """([0-9](?:[0-9.,]*[0-9])?)"""

    private val prefixed = pattern("""(?:₹|\brs\.?|\binr\b\.?|\binr(?=[0-9])|\bindian\s+rupees?|\brupees?)\s*""" + NUMBER)
    private val suffixed = pattern(NUMBER + """\s*(?:inr\b|rupees?\b|/-|₹)""")
    /** SBI UPI style with no currency: "debited by 250.0", "credited with 1,000.00". Needs decimals to avoid dates. */
    private val afterVerb = pattern("""\b(?:debited|credited|deducted)\s+(?:by|with|for)\s+([0-9][0-9,]*\.[0-9]{1,2})\b""")

    private val balanceHints = listOf("bal", "balance", "avl", "avbl", "available")
    private val limitHints = listOf("limit", "lmt")

    fun extractAll(text: String): List<ExtractedAmount> {
        val results = mutableListOf<ExtractedAmount>()
        val seen = mutableListOf<IntRange>()
        for (regex in listOf(prefixed, suffixed, afterVerb)) {
            for (match in regex.findAll(text)) {
                val group = match.groups[1] ?: continue
                val value = normalizeNumber(group.value) ?: continue
                if (seen.any { it.first <= group.range.last && group.range.first <= it.last }) continue
                seen += group.range
                results += ExtractedAmount(value, role(match.range.first, text), match.range.first)
            }
        }
        return results.sortedBy { it.position }
    }

    /** The most likely transaction amount: the first amount that is not a balance or limit. */
    fun transactionAmount(text: String): BigDecimal? =
        extractAll(text).firstOrNull { it.role == ExtractedAmount.Role.TRANSACTION }?.value

    fun balanceAmount(text: String): BigDecimal? =
        extractAll(text).firstOrNull { it.role == ExtractedAmount.Role.BALANCE }?.value

    private fun role(start: Int, text: String): ExtractedAmount.Role {
        val from = maxOf(0, start - 22)
        val trailing = TextNormalizer.tokens(text.substring(from, start)).takeLast(3)
        if (trailing.any { word -> balanceHints.any { word.startsWith(it) } }) return ExtractedAmount.Role.BALANCE
        if (trailing.any { word -> limitHints.any { word.startsWith(it) } }) return ExtractedAmount.Role.LIMIT
        return ExtractedAmount.Role.TRANSACTION
    }

    /** Converts "1,299.00", "1,00,000", "1.299,00", "12.50", "1299" into a positive amount. */
    fun normalizeNumber(raw: String): BigDecimal? {
        var text = raw.trim('.', ',')
        if (text.isEmpty()) return null
        val lastComma = text.lastIndexOf(',')
        val lastDot = text.lastIndexOf('.')
        when {
            lastComma >= 0 && lastDot >= 0 -> {
                text = if (lastComma > lastDot) text.replace(".", "").replace(",", ".") else text.replace(",", "")
            }
            lastComma >= 0 -> {
                val decimals = text.length - lastComma - 1
                val commaCount = text.count { it == ',' }
                text = if (commaCount == 1 && (decimals == 1 || decimals == 2)) text.replace(",", ".") else text.replace(",", "")
            }
            lastDot >= 0 -> {
                if (text.count { it == '.' } > 1) text = text.replace(".", "")
            }
        }
        if (text.isEmpty() || !text.all { it.isDigit() || it == '.' }) return null
        val value = text.toBigDecimalOrNull() ?: return null
        return if (value.signum() > 0) value.money() else null
    }
}
