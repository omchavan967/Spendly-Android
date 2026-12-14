package com.spendly.app.data

import com.spendly.core.DuplicateDetector
import com.spendly.core.TransactionSource
import com.spendly.core.TransactionType
import java.time.Duration
import java.time.LocalTime

/**
 * One set of duplicate rules, used both when something new is saved (SMS, CSV, pasted, manual, restored backup)
 * and when the whole ledger is cleaned up.
 *
 * A pair is a **confirmed** duplicate only with strong evidence — never on amount alone:
 *  1. the same bank reference / UTR number, or
 *  2. the exact same message text, or
 *  3. the exact same amount and direction, within [TIME_TOLERANCE] (same day for date-only CSV rows),
 *     with matching or unknown merchant, and no conflicting account or reference.
 *     Exception: two *different* SMS from the same bank account are never merged on timing alone,
 *     because a bank sends one debit message per payment — two messages there are two payments.
 *
 * Weaker matches (same amount, close in time, similar merchant) are only **flagged** for review.
 */
object Duplicates {
    val TIME_TOLERANCE: Duration = Duration.ofMinutes(5)
    private val REFERENCE_WINDOW: Duration = Duration.ofDays(7)
    private val detector = DuplicateDetector()

    sealed class Match {
        data object Unique : Match()
        data class Confirmed(val keeperId: String) : Match()
        data class Possible(val otherId: String) : Match()
    }

    data class CleanupResult(
        val data: AppData,
        /** Copies that were removed (each one merged into the transaction that was kept). */
        val removed: List<TransactionRecord>,
        /** How many distinct transactions had at least one copy. */
        val groups: Int,
        /** Transactions newly marked "possible duplicate" for the user to decide. */
        val flagged: Int
    ) {
        val changed: Boolean get() = removed.isNotEmpty() || flagged > 0
    }

    /** Compares [candidate] with the ledger and returns the strongest match. */
    fun classify(candidate: TransactionRecord, existing: List<TransactionRecord>): Match {
        var possible: String? = null
        for (other in existing) {
            if (other.id == candidate.id) continue
            when (compare(candidate, other)) {
                Strength.CONFIRMED -> return Match.Confirmed(other.id)
                Strength.POSSIBLE -> if (possible == null) possible = other.id
                Strength.NONE -> Unit
            }
        }
        return possible?.let { Match.Possible(it) } ?: Match.Unique
    }

    /**
     * Scans every transaction. In each group of confirmed duplicates the earliest-saved one is kept and the others
     * are merged into it (missing details are filled in, links re-pointed) and removed. Uncertain pairs are flagged.
     */
    fun cleanup(data: AppData): CleanupResult {
        val ordered = data.transactions.sortedWith(compareBy<TransactionRecord> { it.createdAt }.thenBy { it.date })
        val kept = LinkedHashMap<String, TransactionRecord>()
        val removed = mutableListOf<TransactionRecord>()
        val redirect = mutableMapOf<String, String>()
        val groups = mutableSetOf<String>()
        val flaggedIds = mutableSetOf<String>()

        for (record in ordered) {
            val nearby = kept.values.filter { Duration.between(it.date, record.date).abs() <= REFERENCE_WINDOW }
            when (val match = classify(record, nearby)) {
                is Match.Confirmed -> {
                    val keeper = kept.getValue(match.keeperId)
                    kept[keeper.id] = merge(keeper, record)
                    removed += record
                    redirect[record.id] = keeper.id
                    groups += keeper.id
                }
                is Match.Possible -> {
                    val other = kept.getValue(match.otherId)
                    if (!record.keptAsUnique && !other.keptAsUnique) {
                        if (!record.isPossibleDuplicate) flaggedIds += record.id
                        kept[record.id] = record.copy(isPossibleDuplicate = true, isReviewed = false)
                    } else kept[record.id] = record
                }
                Match.Unique -> kept[record.id] = record
            }
        }
        if (removed.isEmpty() && flaggedIds.isEmpty()) return CleanupResult(data, emptyList(), 0, 0)

        // Keep the user's original order and re-point links that referred to a removed copy.
        val keptIds = kept.keys
        val transactions = data.transactions.filter { it.id in keptIds }.map { original ->
            val record = kept.getValue(original.id)
            val link = record.linkedTransactionId?.let { redirect[it] ?: it }
            if (link == record.id) record.copy(linkedTransactionId = null) else record.copy(linkedTransactionId = link)
        }
        return CleanupResult(data.copy(transactions = transactions), removed, groups.size, flaggedIds.size)
    }

    // region rules

    private enum class Strength { NONE, POSSIBLE, CONFIRMED }

    private fun compare(a: TransactionRecord, b: TransactionRecord): Strength {
        // Two halves of a transfer, or a purchase and its refund, are related — not duplicates.
        if (a.linkedTransactionId == b.id || b.linkedTransactionId == a.id) return Strength.NONE
        if (a.amount.compareTo(b.amount) != 0 || !compatible(a.type, b.type)) return Strength.NONE

        val refA = reference(a.referenceNumber)
        val refB = reference(b.referenceNumber)
        val gap = Duration.between(a.date, b.date).abs()
        if (refA != null && refA == refB && gap <= REFERENCE_WINDOW) return Strength.CONFIRMED
        if (a.rawText.isNotBlank() && a.rawText.trim() == b.rawText.trim() && gap <= REFERENCE_WINDOW) return Strength.CONFIRMED

        val accountConflict = a.accountLastFour != null && b.accountLastFour != null && a.accountLastFour != b.accountLastFour
        val referenceConflict = refA != null && refB != null && refA != refB
        if (accountConflict || referenceConflict) return Strength.NONE

        val similarity = detector.merchantSimilarity(a.merchant, b.merchant)
        val merchantsAgree = a.merchant == null || b.merchant == null || similarity >= 0.85
        val dateOnly = !hasTime(a) || !hasTime(b)
        val closeInTime = if (dateOnly) a.date.toLocalDate() == b.date.toLocalDate() else gap <= TIME_TOLERANCE
        val sameAccountSeparateSms = a.source == TransactionSource.SMS && b.source == TransactionSource.SMS &&
            a.accountLastFour != null && a.accountLastFour == b.accountLastFour && a.rawText.trim() != b.rawText.trim()

        if (closeInTime && merchantsAgree && !sameAccountSeparateSms) return Strength.CONFIRMED
        if (gap <= Duration.ofDays(1) && (a.merchant == null || b.merchant == null || similarity >= 0.6)) return Strength.POSSIBLE
        return Strength.NONE
    }

    private fun compatible(a: TransactionType, b: TransactionType): Boolean {
        if (a == b) return true
        val pair = setOf(a, b)
        return pair == setOf(TransactionType.EXPENSE, TransactionType.UNKNOWN) ||
            pair == setOf(TransactionType.EXPENSE, TransactionType.CASH_WITHDRAWAL) ||
            pair == setOf(TransactionType.EXPENSE, TransactionType.CREDIT_CARD_PAYMENT) ||
            pair == setOf(TransactionType.INCOME, TransactionType.UNKNOWN)
    }

    /** CSV statements usually carry only a date; those rows are stored at 12:00 (or midnight). */
    private fun hasTime(record: TransactionRecord): Boolean =
        !(record.source == TransactionSource.CSV && record.date.toLocalTime().let { it == LocalTime.NOON || it == LocalTime.MIDNIGHT })

    private fun reference(value: String?): String? =
        value?.uppercase()?.filter { it.isLetterOrDigit() }?.takeIf { it.length >= 6 }

    /** Keeps the original's choices (category, name, notes…) and only fills in what it was missing. */
    private fun merge(keeper: TransactionRecord, copy: TransactionRecord): TransactionRecord = keeper.copy(
        merchant = keeper.merchant ?: copy.merchant,
        bankName = keeper.bankName ?: copy.bankName,
        accountLastFour = keeper.accountLastFour ?: copy.accountLastFour,
        counterpartyAccountLastFour = keeper.counterpartyAccountLastFour ?: copy.counterpartyAccountLastFour,
        referenceNumber = keeper.referenceNumber ?: copy.referenceNumber,
        availableBalance = keeper.availableBalance ?: copy.availableBalance,
        subcategory = keeper.subcategory ?: copy.subcategory,
        paymentMethod = if (keeper.paymentMethod == com.spendly.core.PaymentMethod.UNKNOWN) copy.paymentMethod else keeper.paymentMethod,
        category = if (keeper.category == com.spendly.core.SpendingCategory.OTHER) copy.category else keeper.category,
        notes = listOfNotNull(keeper.notes, copy.notes).distinct().joinToString("\n").ifBlank { null },
        rawText = keeper.rawText.ifBlank { copy.rawText },
        linkedTransactionId = keeper.linkedTransactionId ?: copy.linkedTransactionId,
        isPossibleDuplicate = false
    )

    // endregion
}
