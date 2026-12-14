package com.spendly.core

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.time.Duration
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** The minimum needed to compare transactions coming from different sources. */
data class TransactionFingerprint(
    val id: String,
    val amount: BigDecimal,
    val date: LocalDateTime,
    val merchant: String?,
    val type: TransactionType,
    val accountLastFour: String? = null,
    val referenceNumber: String? = null
)

sealed class DuplicateVerdict {
    data object Unique : DuplicateVerdict()
    data class PossibleDuplicate(val of: String, val score: Double) : DuplicateVerdict()
    data class Duplicate(val of: String, val score: Double) : DuplicateVerdict()
}

/** Fuzzy duplicate detection: the same payment can arrive by SMS and CSV with slightly different details. */
class DuplicateDetector(private val duplicateThreshold: Double = 0.85, private val possibleThreshold: Double = 0.6) {

    fun score(a: TransactionFingerprint, b: TransactionFingerprint): Double {
        val refA = normalizedReference(a.referenceNumber)
        val refB = normalizedReference(b.referenceNumber)
        if (refA != null && refA == refB) return 1.0
        if ((a.amount - b.amount).abs() >= BigDecimal("0.01")) return 0.0

        val days = abs(ChronoUnit.DAYS.between(a.date.toLocalDate(), b.date.toLocalDate()))
        var score = when (days) {
            0L -> 0.4
            1L -> 0.25
            2L, 3L -> 0.1
            else -> return 0.0
        }
        score += 0.3 * merchantSimilarity(a.merchant, b.merchant)
        score += when {
            a.type == b.type -> 0.15
            compatibleTypes(a.type, b.type) -> 0.05
            else -> -0.3
        }
        score += if (a.accountLastFour != null && b.accountLastFour != null) {
            if (a.accountLastFour == b.accountLastFour) 0.15 else -0.4
        } else 0.05
        if (refA != null && refB != null && refA != refB) score -= 0.5
        return score.coerceIn(0.0, 1.0)
    }

    fun verdict(candidate: TransactionFingerprint, existing: List<TransactionFingerprint>): DuplicateVerdict {
        var bestId: String? = null
        var best = 0.0
        for (item in existing) {
            if (item.id == candidate.id) continue
            val value = score(candidate, item)
            if (value > best) { best = value; bestId = item.id }
        }
        val id = bestId ?: return DuplicateVerdict.Unique
        return when {
            best >= duplicateThreshold -> DuplicateVerdict.Duplicate(id, best)
            best >= possibleThreshold -> DuplicateVerdict.PossibleDuplicate(id, best)
            else -> DuplicateVerdict.Unique
        }
    }

    fun merchantSimilarity(a: String?, b: String?): Double {
        if (a == null || b == null) return 0.5
        val keyA = MerchantNormalizer.key(a)
        val keyB = MerchantNormalizer.key(b)
        if (keyA.isEmpty() || keyB.isEmpty()) return 0.5
        if (keyA == keyB) return 1.0
        if (keyA.contains(keyB) || keyB.contains(keyA)) return 0.85
        val length = maxOf(keyA.length, keyB.length)
        return maxOf(0.0, 1.0 - levenshtein(keyA, keyB).toDouble() / length)
    }

    private fun compatibleTypes(a: TransactionType, b: TransactionType): Boolean {
        val types = setOf(a, b)
        return TransactionType.UNKNOWN in types ||
            types == setOf(TransactionType.EXPENSE, TransactionType.CASH_WITHDRAWAL) ||
            types == setOf(TransactionType.EXPENSE, TransactionType.CREDIT_CARD_PAYMENT)
    }

    private fun normalizedReference(reference: String?): String? {
        val cleaned = reference?.uppercase()?.filter { it.isLetterOrDigit() } ?: return null
        return if (cleaned.length >= 6) cleaned else null
    }

    companion object {
        fun levenshtein(a: String, b: String): Int {
            if (a.isEmpty()) return b.length
            if (b.isEmpty()) return a.length
            var previous = IntArray(b.length + 1) { it }
            var current = IntArray(b.length + 1)
            for (i in 1..a.length) {
                current[0] = i
                for (j in 1..b.length) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    current[j] = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
                }
                val swap = previous; previous = current; current = swap
            }
            return previous[b.length]
        }
    }
}

enum class RecurrenceFrequency(val displayName: String, private val minDays: Double, private val maxDays: Double, val monthlyFactor: BigDecimal) {
    WEEKLY("Every week", 5.0, 9.0, BigDecimal(52).divide(BigDecimal(12), MathContext.DECIMAL64)),
    MONTHLY("Every month", 25.0, 35.0, BigDecimal.ONE),
    QUARTERLY("Every quarter", 84.0, 98.0, BigDecimal.ONE.divide(BigDecimal(3), MathContext.DECIMAL64)),
    YEARLY("Every year", 350.0, 380.0, BigDecimal.ONE.divide(BigDecimal(12), MathContext.DECIMAL64));

    fun contains(days: Double) = days in minDays..maxDays

    fun next(date: LocalDateTime): LocalDateTime = when (this) {
        WEEKLY -> date.plusWeeks(1)
        MONTHLY -> date.plusMonths(1)
        QUARTERLY -> date.plusMonths(3)
        YEARLY -> date.plusYears(1)
    }
}

data class RecurringInput(val id: String, val merchant: String, val amount: BigDecimal, val date: LocalDateTime, val category: SpendingCategory)

data class RecurringPattern(
    val merchantKey: String,
    val merchant: String,
    val averageAmount: BigDecimal,
    val frequency: RecurrenceFrequency,
    val occurrences: Int,
    val lastDate: LocalDateTime,
    val nextExpectedDate: LocalDateTime,
    val category: SpendingCategory,
    val transactionIds: List<String>
) {
    val monthlyEquivalent: BigDecimal get() = (averageAmount * frequency.monthlyFactor).money()
}

class RecurringDetector(private val amountTolerance: Double = 0.15) {

    fun detect(items: List<RecurringInput>): List<RecurringPattern> =
        items.groupBy { MerchantNormalizer.key(it.merchant) }
            .mapNotNull { (key, group) -> pattern(key, group) }
            .sortedByDescending { it.monthlyEquivalent }

    private fun pattern(key: String, group: List<RecurringInput>): RecurringPattern? {
        if (key.isEmpty() || group.size < 2) return null
        val sorted = group.sortedBy { it.date }
        val amounts = sorted.map { it.amount.toDouble() }.sorted()
        val median = amounts[amounts.size / 2]
        if (median <= 0) return null
        // Keep charges near the typical amount (ignore a one-off big order).
        val consistent = sorted.filter { abs(it.amount.toDouble() - median) / median <= amountTolerance }
        if (consistent.size < 2) return null

        val intervals = consistent.zipWithNext { a, b -> Duration.between(a.date, b.date).toMinutes() / 1440.0 }.filter { it >= 1 }
        if (intervals.isEmpty()) return null
        val medianInterval = intervals.sorted()[intervals.size / 2]
        val frequency = RecurrenceFrequency.entries.firstOrNull { it.contains(medianInterval) } ?: return null
        if (intervals.count { frequency.contains(it) }.toDouble() / intervals.size < 0.6) return null
        // Weekly patterns need more evidence so frequent food orders are not flagged.
        if (frequency == RecurrenceFrequency.WEEKLY && consistent.size < 4) return null

        val last = consistent.last()
        val total = consistent.fold(BigDecimal.ZERO) { sum, item -> sum + item.amount }
        val average = total.divide(BigDecimal(consistent.size), 2, RoundingMode.HALF_UP)
        return RecurringPattern(
            merchantKey = key,
            merchant = last.merchant,
            averageAmount = average,
            frequency = frequency,
            occurrences = consistent.size,
            lastDate = last.date,
            nextExpectedDate = frequency.next(last.date),
            category = last.category,
            transactionIds = consistent.map { it.id }
        )
    }

    companion object {
        fun monthlyTotal(patterns: List<RecurringPattern>): BigDecimal =
            patterns.fold(BigDecimal.ZERO) { sum, pattern -> sum + pattern.monthlyEquivalent }
    }
}

/** Finds money that left one of the user's accounts and arrived in another, so neither side counts as spending or income. */
class TransferMatcher(private val window: Duration = Duration.ofDays(2)) {
    data class Leg(val id: String, val amount: BigDecimal, val date: LocalDateTime, val type: TransactionType, val accountLastFour: String?)
    data class Pair(val outgoing: String, val incoming: String)

    fun findPairs(legs: List<Leg>, ownAccounts: Set<String>): List<Pair> {
        val outgoing = legs.filter { it.type == TransactionType.EXPENSE || it.type == TransactionType.TRANSFER }
        val incoming = legs.filter { it.type == TransactionType.INCOME || it.type == TransactionType.TRANSFER }.toMutableList()
        val pairs = mutableListOf<Pair>()
        for (out in outgoing.sortedBy { it.date }) {
            val outAccount = out.accountLastFour ?: continue
            if (outAccount !in ownAccounts) continue
            val match = incoming
                .filter { candidate ->
                    candidate.id != out.id &&
                        candidate.amount.compareTo(out.amount) == 0 &&
                        Duration.between(out.date, candidate.date).abs() <= window &&
                        candidate.accountLastFour != null && candidate.accountLastFour != outAccount && candidate.accountLastFour in ownAccounts
                }
                .minByOrNull { Duration.between(out.date, it.date).abs() }
            if (match != null) {
                pairs += Pair(out.id, match.id)
                incoming.remove(match)
            }
        }
        return pairs
    }
}
