package com.spendly.app.data

import com.spendly.core.CategoryClassifier
import com.spendly.core.DuplicateDetector
import com.spendly.core.DuplicateVerdict
import com.spendly.core.FinancialMessageKind
import com.spendly.core.MerchantExtractor
import com.spendly.core.MerchantNormalizer
import com.spendly.core.ParseOutcome
import com.spendly.core.ParsedTransaction
import com.spendly.core.PaymentMethod
import com.spendly.core.RecurringDetector
import com.spendly.core.RecurringInput
import com.spendly.core.RecurringPattern
import com.spendly.core.SpendingCategory
import com.spendly.core.TransactionParser
import com.spendly.core.TransactionSource
import com.spendly.core.TransactionStatus
import com.spendly.core.TransactionType
import com.spendly.core.TextNormalizer
import com.spendly.core.TransferMatcher
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

sealed class SaveOutcome {
    data class Inserted(val record: TransactionRecord) : SaveOutcome()
    data class UpdatedExisting(val record: TransactionRecord) : SaveOutcome()
    data class SkippedDuplicate(val existingId: String) : SaveOutcome()
    data class Ignored(val kind: FinancialMessageKind) : SaveOutcome()
}

data class LedgerResult(val data: AppData, val outcome: SaveOutcome)

/**
 * Pure bookkeeping rules: duplicate handling, refund linking, reversals, account discovery,
 * transfer matching and remembered categories. Has no Android dependencies so it is unit-tested on the JVM.
 */
object Ledger {
    private val duplicateDetector = DuplicateDetector()

    fun makeParser(data: AppData, strict: Boolean = true, now: LocalDateTime = LocalDateTime.now()) = TransactionParser(
        TransactionParser.Configuration(
            ownAccountSuffixes = data.ownAccountSuffixes,
            userCategoryOverrides = data.merchantCategories,
            merchantAliases = data.merchantAliases,
            requireTransactionalLanguage = strict,
            referenceDate = now
        )
    )

    fun duplicateVerdict(data: AppData, parsed: ParsedTransaction, now: LocalDateTime = LocalDateTime.now()): DuplicateVerdict {
        val date = parsed.date ?: now
        val nearby = data.transactions.filter { it.date.isAfter(date.minusDays(4)) && it.date.isBefore(date.plusDays(4)) }
        val fingerprint = com.spendly.core.TransactionFingerprint(
            parsed.id, parsed.amount, date, parsed.merchant, parsed.type, parsed.accountLastFour, parsed.referenceNumber
        )
        return duplicateDetector.verdict(fingerprint, nearby.map { it.fingerprint })
    }

    /** Parses raw text (SMS / pasted) and saves it when it is a usable transaction. */
    fun ingest(
        data: AppData,
        text: String,
        sender: String?,
        source: TransactionSource,
        strict: Boolean = true,
        messageTime: LocalDateTime? = null,
        now: LocalDateTime = LocalDateTime.now()
    ): LedgerResult = when (val outcome = makeParser(data, strict, messageTime ?: now).analyze(text, sender)) {
        is ParseOutcome.Ignored -> LedgerResult(data, SaveOutcome.Ignored(outcome.kind))
        is ParseOutcome.Transaction -> {
            var parsed = outcome.parsed
            // The SMS timestamp is more precise than a date-only mention in the body.
            if (messageTime != null && (parsed.date == null || parsed.date!!.toLocalDate() == messageTime.toLocalDate())) {
                parsed = parsed.copy(date = messageTime)
            }
            save(data, parsed, source, reviewed = false, now = now)
        }
    }

    fun save(
        data: AppData,
        parsed: ParsedTransaction,
        source: TransactionSource,
        reviewed: Boolean,
        allowDuplicate: Boolean = false,
        now: LocalDateTime = LocalDateTime.now()
    ): LedgerResult {
        if (parsed.status == TransactionStatus.REVERSED) {
            val original = findOriginal(data, parsed, setOf(TransactionType.EXPENSE, TransactionType.CASH_WITHDRAWAL), 10, now)
            if (original != null) {
                val note = "Reversed on ${now.format(DateTimeFormatter.ofPattern("d MMM yyyy"))}"
                val updated = original.copy(status = TransactionStatus.REVERSED, notes = listOfNotNull(original.notes, note).joinToString("\n"))
                return LedgerResult(replace(data, updated), SaveOutcome.UpdatedExisting(updated))
            }
        }

        var record = TransactionRecord.from(parsed, source, now, reviewed || !parsed.needsReview)
        if (!allowDuplicate) {
            // Same rules as the full-ledger cleanup: confirmed copies are not saved, uncertain ones are flagged.
            val date = record.date
            val nearby = data.transactions.filter { java.time.Duration.between(it.date, date).abs() <= java.time.Duration.ofDays(7) }
            when (val match = Duplicates.classify(record, nearby)) {
                is Duplicates.Match.Confirmed -> {
                    fillMissingDetails(data, match.keeperId, record)?.let { return LedgerResult(it, SaveOutcome.SkippedDuplicate(match.keeperId)) }
                    return LedgerResult(data, SaveOutcome.SkippedDuplicate(match.keeperId))
                }
                is Duplicates.Match.Possible -> record = record.copy(isPossibleDuplicate = true, isReviewed = false)
                Duplicates.Match.Unique -> Unit
            }
        }

        var result = data.copy(accounts = ensureAccount(data.accounts, parsed.bankName, parsed.accountLastFour, parsed.paymentMethod))

        if (parsed.type == TransactionType.REFUND) {
            val original = findOriginal(result, parsed, setOf(TransactionType.EXPENSE), 90, now)
            if (original != null) {
                result = replace(result, original.copy(status = TransactionStatus.REFUNDED, linkedTransactionId = record.id))
                record = record.copy(linkedTransactionId = original.id, category = original.category, merchant = record.merchant ?: original.merchant)
            }
        }

        result = result.copy(transactions = result.transactions + record)
        result = matchTransfers(result, record.date)
        return LedgerResult(result, SaveOutcome.Inserted(result.transaction(record.id) ?: record))
    }

    fun update(data: AppData, record: TransactionRecord): AppData = replace(data, record)

    /**
     * When a confirmed copy arrives (e.g. the UPI app's SMS after the bank's), adds details the original lacked —
     * reference, account, balance — without changing anything the original already has.
     */
    private fun fillMissingDetails(data: AppData, keeperId: String, copy: TransactionRecord): AppData? {
        val keeper = data.transaction(keeperId) ?: return null
        val filled = keeper.copy(
            referenceNumber = keeper.referenceNumber ?: copy.referenceNumber,
            accountLastFour = keeper.accountLastFour ?: copy.accountLastFour,
            availableBalance = keeper.availableBalance ?: copy.availableBalance,
            bankName = keeper.bankName ?: copy.bankName,
            merchant = keeper.merchant ?: copy.merchant
        )
        return if (filled == keeper) null else replace(data, filled)
    }

    /**
     * Saves an edited transaction in one step. [renameFrom] (the old merchant name or keyword) renames every past and
     * future transaction from that merchant; [ruleKeyword] makes the chosen category a rule for that keyword.
     */
    fun applyEdit(data: AppData, record: TransactionRecord, renameFrom: String?, ruleKeyword: String?): AppData {
        var result = replace(data, record)
        val newName = record.merchant
        if (renameFrom != null && newName != null) result = renameMerchant(result, renameFrom, newName)
        if (ruleKeyword != null) result = addRule(result, ruleKeyword, record.category, applyToExisting = true)
        return result
    }

    /**
     * Renames a merchant everywhere: past transactions now, and future ones through an alias the parser applies.
     * Earlier renames are followed, so renaming A→B and then B→C sends A straight to C.
     */
    fun renameMerchant(data: AppData, oldName: String, newName: String): AppData {
        val oldKey = MerchantNormalizer.key(oldName)
        val target = newName.trim()
        if (oldKey.isEmpty() || target.isEmpty() || oldName.trim() == target) return data
        val aliases = data.merchantAliases
            .mapValues { (_, value) -> if (MerchantNormalizer.key(value) == oldKey) target else value }
            .plus(oldKey to target)
        val useText = oldKey.length >= CategoryClassifier.MIN_KEYWORD_LENGTH
        val transactions = data.transactions.map { record ->
            val merchant = record.merchant
            val matches = if (merchant != null) MerchantNormalizer.key(merchant) == oldKey
            else useText && TextNormalizer.wordPadded(record.rawText).contains(" $oldKey ")
            if (matches) record.copy(merchant = target) else record
        }
        return data.copy(merchantAliases = aliases, transactions = transactions)
    }

    fun removeAlias(data: AppData, key: String): AppData = data.copy(merchantAliases = data.merchantAliases - key)

    fun delete(data: AppData, id: String): AppData {
        val record = data.transaction(id) ?: return data
        var result = data
        record.linkedTransactionId?.let { linkedId ->
            result.transaction(linkedId)?.let { linked ->
                val restored = if (linked.status == TransactionStatus.REFUNDED) TransactionStatus.SUCCESSFUL else linked.status
                result = replace(result, linked.copy(linkedTransactionId = null, status = restored))
            }
        }
        return result.copy(transactions = result.transactions.filterNot { it.id == id })
    }

    /**
     * Changes one transaction's category. When [keyword] is given it becomes a rule: every future transaction whose
     * merchant or message contains that keyword gets this category, and with [applyToExisting] past ones are updated too.
     */
    fun changeCategory(data: AppData, id: String, category: SpendingCategory, keyword: String?, applyToExisting: Boolean): AppData {
        val record = data.transaction(id) ?: return data
        val result = replace(data, record.copy(category = category, isReviewed = true))
        return if (keyword != null) addRule(result, keyword, category, applyToExisting) else result
    }

    /** The keyword suggested for a rule: the merchant name, or failing that the payee in a UPI/VPA message. */
    fun suggestedKeyword(record: TransactionRecord): String {
        record.merchant?.let { return it }
        Regex("""([A-Za-z0-9._\-]+)@[A-Za-z]{2,}""").find(record.rawText)?.let { return it.groupValues[1] }
        return ""
    }

    /** Adds or replaces a keyword rule. Returns [data] unchanged if the keyword is too short to be safe. */
    fun addRule(data: AppData, keyword: String, category: SpendingCategory, applyToExisting: Boolean): AppData {
        val key = CategoryClassifier.normalizeKeyword(keyword)
        if (key.length < CategoryClassifier.MIN_KEYWORD_LENGTH) return data
        var result = data.copy(merchantCategories = data.merchantCategories + (key to category))
        if (applyToExisting) {
            val single = mapOf(key to category)
            result = result.copy(transactions = result.transactions.map {
                if (CategoryClassifier.matchRule(single, it.merchant, it.rawText, it.type) != null) it.copy(category = category) else it
            })
        }
        return result
    }

    fun removeRule(data: AppData, keyword: String): AppData = data.copy(merchantCategories = data.merchantCategories - keyword)

    /** How many existing transactions a keyword would match (shown before saving a rule). */
    fun countMatches(data: AppData, keyword: String, category: SpendingCategory): Int {
        val key = CategoryClassifier.normalizeKeyword(keyword)
        if (key.length < CategoryClassifier.MIN_KEYWORD_LENGTH) return 0
        val single = mapOf(key to category)
        return data.transactions.count { CategoryClassifier.matchRule(single, it.merchant, it.rawText, it.type) != null }
    }

    /** Bumped whenever the SMS parser improves in a way that should fix already-saved transactions. */
    const val PARSER_VERSION = 3

    data class ReprocessResult(val data: AppData, val removed: Int, val renamed: Int)

    /**
     * Re-reads saved SMS with the current parser:
     * - removes records whose message is not a real transaction (bill reminders, offers, OTPs, balance alerts),
     *   unless the user added notes or it is linked to another transaction;
     * - replaces payee names that are missing or are bank boilerplate ("To dispute call …") with the newly found one.
     * Transactions the user typed in or imported from CSV are never touched.
     */
    fun reprocess(data: AppData): ReprocessResult {
        val parser = makeParser(data)
        var removed = 0
        var renamed = 0
        val transactions = data.transactions.mapNotNull { record ->
            if ((record.source != TransactionSource.SMS && record.source != TransactionSource.SAMPLE) || record.rawText.isBlank()) {
                return@mapNotNull record
            }
            when (val outcome = parser.analyze(record.rawText)) {
                is ParseOutcome.Ignored ->
                    if (record.notes.isNullOrBlank() && record.linkedTransactionId == null) { removed++; null } else record
                is ParseOutcome.Transaction -> {
                    val newName = outcome.parsed.merchant
                    val oldName = record.merchant
                    val oldIsBad = oldName == null || !MerchantExtractor.looksLikeMerchant(oldName)
                    if (newName != null && newName != oldName && oldIsBad) {
                        renamed++
                        record.copy(
                            merchant = newName,
                            category = if (record.category == SpendingCategory.OTHER) outcome.parsed.category else record.category,
                            referenceNumber = record.referenceNumber ?: outcome.parsed.referenceNumber
                        )
                    } else record
                }
            }
        }
        return ReprocessResult(data.copy(transactions = transactions), removed, renamed)
    }

    fun recurringPatterns(data: AppData): List<RecurringPattern> = RecurringDetector().detect(
        data.transactions
            .filter { it.type == TransactionType.EXPENSE && it.status.countsTowardsTotals && it.merchant != null }
            .map { RecurringInput(it.id, it.merchant!!, it.amount, it.date, it.category) }
    )

    fun refreshRecurringFlags(data: AppData): AppData {
        val ids = recurringPatterns(data).flatMap { it.transactionIds }.toSet()
        if (data.transactions.all { it.isRecurring == (it.id in ids) }) return data
        return data.copy(transactions = data.transactions.map { it.copy(isRecurring = it.id in ids) })
    }

    // region helpers

    private fun replace(data: AppData, record: TransactionRecord) =
        data.copy(transactions = data.transactions.map { if (it.id == record.id) record else it })

    private fun ensureAccount(accounts: List<Account>, bankName: String?, lastFour: String?, method: PaymentMethod): List<Account> {
        if (lastFour.isNullOrEmpty()) return accounts
        if (accounts.any { it.lastFour == lastFour && (bankName == null || it.bankName == bankName) }) return accounts
        val kind = if (method == PaymentMethod.CREDIT_CARD) AccountKind.CREDIT_CARD else AccountKind.BANK_ACCOUNT
        return accounts + Account(bankName = bankName ?: "Bank", lastFour = lastFour, kind = kind)
    }

    private fun findOriginal(data: AppData, parsed: ParsedTransaction, types: Set<TransactionType>, windowDays: Long, now: LocalDateTime): TransactionRecord? {
        val date = parsed.date ?: now
        val candidate = data.transactions
            .filter {
                it.type in types && it.amount.compareTo(parsed.amount) == 0 && it.status == TransactionStatus.SUCCESSFUL &&
                    it.linkedTransactionId == null && !it.date.isBefore(date.minusDays(windowDays)) && !it.date.isAfter(date.plusDays(1))
            }
            .sortedWith(compareByDescending<TransactionRecord> { duplicateDetector.merchantSimilarity(it.merchant, parsed.merchant) }.thenByDescending { it.date })
            .firstOrNull() ?: return null
        // Require some merchant agreement when both sides know the merchant.
        val a = parsed.merchant
        val b = candidate.merchant
        return if (a == null || b == null || duplicateDetector.merchantSimilarity(a, b) >= 0.6) candidate else null
    }

    private fun matchTransfers(data: AppData, around: LocalDateTime): AppData {
        val own = data.ownAccountSuffixes
        if (own.size < 2) return data
        val nearby = data.transactions.filter {
            it.linkedTransactionId == null && (it.type == TransactionType.EXPENSE || it.type == TransactionType.INCOME) &&
                !it.date.isBefore(around.minusDays(3)) && !it.date.isAfter(around.plusDays(3))
        }
        val pairs = TransferMatcher().findPairs(nearby.map { TransferMatcher.Leg(it.id, it.amount, it.date, it.type, it.accountLastFour) }, own)
        if (pairs.isEmpty()) return data
        val links = pairs.flatMap { listOf(it.outgoing to it.incoming, it.incoming to it.outgoing) }.toMap()
        return data.copy(transactions = data.transactions.map { record ->
            links[record.id]?.let { other ->
                record.copy(type = TransactionType.TRANSFER, category = SpendingCategory.TRANSFERS, linkedTransactionId = other)
            } ?: record
        })
    }
    // endregion
}
