package com.spendly.core

import java.time.LocalDateTime

sealed class ParseOutcome {
    data class Transaction(val parsed: ParsedTransaction) : ParseOutcome()
    data class Ignored(val kind: FinancialMessageKind) : ParseOutcome()

    val transaction: ParsedTransaction? get() = (this as? Transaction)?.parsed
}

/**
 * Converts free text (bank SMS, pasted text, statement narrations) into a [ParsedTransaction].
 * Each field is extracted by an independent rule set; institution-specific behaviour lives in [BankRegistry].
 */
class TransactionParser(
    val configuration: Configuration = Configuration(),
    val banks: BankRegistry = BankRegistry(),
    val merchants: MerchantNormalizer = MerchantNormalizer(),
    val categories: CategoryClassifier = CategoryClassifier()
) {
    data class Configuration(
        /** Account suffixes the user owns; used to recognise self-transfers. */
        val ownAccountSuffixes: Set<String> = emptySet(),
        /** Remembered category corrections keyed by [MerchantNormalizer.key]. */
        val userCategoryOverrides: Map<String, SpendingCategory> = emptyMap(),
        /** When false (pasted text), a message only needs an amount to be parsed. */
        val requireTransactionalLanguage: Boolean = true,
        val referenceDate: LocalDateTime = LocalDateTime.now(),
        /** User renames: MerchantNormalizer.key(detected name or keyword) → name the user chose. */
        val merchantAliases: Map<String, String> = emptyMap()
    )

    fun withConfiguration(configuration: Configuration) = TransactionParser(configuration, banks, merchants, categories)

    fun parse(text: String, sender: String? = null): ParsedTransaction? = analyze(text, sender).transaction

    fun analyze(rawText: String, sender: String? = null): ParseOutcome {
        val text = TextNormalizer.collapseWhitespace(rawText)
        val kind = FinancialMessageClassifier.classify(text)
        when (kind) {
            FinancialMessageKind.TRANSACTION -> Unit
            FinancialMessageKind.NOT_FINANCIAL ->
                if (configuration.requireTransactionalLanguage || AmountExtractor.transactionAmount(text) == null) return ParseOutcome.Ignored(kind)
            else -> return ParseOutcome.Ignored(kind)
        }
        val amount = AmountExtractor.transactionAmount(text) ?: return ParseOutcome.Ignored(FinancialMessageKind.NOT_FINANCIAL)

        val lower = text.lowercase()
        val padded = TextNormalizer.wordPadded(text)
        val accounts = AccountExtractor.allSuffixes(text)
        val institution = banks.detect(text, sender)

        var type = detectType(lower, padded, accounts, configuration.ownAccountSuffixes)
        val status = detectStatus(lower, padded)
        val payment = detectPaymentMethod(lower, padded, type, banks.paymentApp(text))

        // Payee search runs on a copy without dispute/helpline/balance/link text.
        val merchantText = MessageCleaner.forMerchant(text)
        var merchantMatch: MerchantMatch? = null
        MerchantExtractor.merchant(merchantText, type, institution?.merchantPatterns ?: emptyList())?.let { raw ->
            val normalized = merchants.normalize(raw)
            val isInstitutionName = institution != null && MerchantNormalizer.key(institution.name) == MerchantNormalizer.key(normalized.name)
            if (!isInstitutionName) merchantMatch = normalized
        }
        if (merchantMatch == null && (type == TransactionType.EXPENSE || type == TransactionType.REFUND || type == TransactionType.UNKNOWN)) {
            merchantMatch = merchants.knownMerchant(merchantText)
        }
        if (type == TransactionType.UNKNOWN && !configuration.requireTransactionalLanguage) {
            // Lenient mode: an amount next to a merchant is almost always a payment.
            type = TransactionType.EXPENSE
        }

        merchantMatch = resolveAlias(merchantMatch, text)
        val (category, subcategory) = categories.categorize(type, merchantMatch, text, configuration.userCategoryOverrides)
        val ownAccount = accounts.firstOrNull()
        val counterparty = accounts.getOrNull(1)
        val date = DateExtractor(configuration.referenceDate).extractDate(text)
        val reference = ReferenceExtractor.reference(text)

        var confidence = 0.4
        if (type != TransactionType.UNKNOWN) confidence += 0.2
        if (merchantMatch != null || type in setOf(TransactionType.INCOME, TransactionType.CASH_WITHDRAWAL, TransactionType.TRANSFER, TransactionType.CREDIT_CARD_PAYMENT)) confidence += 0.15
        if (merchantMatch?.isKnown == true) confidence += 0.05
        if (institution != null) confidence += 0.08
        if (ownAccount != null) confidence += 0.07
        if (date != null) confidence += 0.04
        if (reference != null) confidence += 0.03
        if (kind == FinancialMessageKind.NOT_FINANCIAL) confidence -= 0.15
        if (AmountExtractor.extractAll(text).count { it.role == ExtractedAmount.Role.TRANSACTION } > 2) confidence -= 0.1
        confidence = confidence.coerceIn(0.05, 0.99)

        return ParseOutcome.Transaction(
            ParsedTransaction(
                amount = amount,
                type = type,
                status = status,
                merchant = merchantMatch?.name,
                bankName = institution?.name,
                accountLastFour = ownAccount,
                counterpartyAccountLastFour = counterparty,
                date = date,
                paymentMethod = payment,
                referenceNumber = reference,
                category = category,
                subcategory = subcategory,
                availableBalance = AmountExtractor.balanceAmount(text),
                confidence = confidence,
                rawText = rawText
            )
        )
    }

    /**
     * Applies the user's merchant renames. A detected merchant is renamed when its key matches exactly; when no
     * merchant was detected, a rename whose keyword appears in the message (e.g. a UPI ID) is used instead.
     */
    fun resolveAlias(match: MerchantMatch?, text: String): MerchantMatch? {
        val aliases = configuration.merchantAliases
        if (aliases.isEmpty()) return match
        if (match != null) {
            val renamed = aliases[MerchantNormalizer.key(match.name)] ?: return match
            return match.copy(name = renamed)
        }
        val padded = TextNormalizer.wordPadded(text)
        val hit = aliases.entries
            .filter { it.key.length >= CategoryClassifier.MIN_KEYWORD_LENGTH && padded.contains(" ${it.key} ") }
            .maxByOrNull { it.key.length } ?: return null
        return MerchantMatch(hit.value, null, null, false)
    }

    companion object {
        private val debitWords = listOf(
            "debited", "spent", "paid", "sent", "withdrawn", "deducted", "charged", "purchase", "purchased",
            "txn of", "transaction of", "payment of", "dr", "debit of", "used for", "transferred"
        )
        private val creditWords = listOf("credited", "received", "deposited", "added to", "cr", "credit of")
        private val vpaLike = Regex("""[a-z0-9._\-]+@[a-z]{3,}""")

        /** Type inference for text that may have no amount (CSV narrations). */
        fun typeHint(text: String, ownAccounts: Set<String> = emptySet()): TransactionType {
            val normalized = TextNormalizer.collapseWhitespace(text)
            return detectType(normalized.lowercase(), TextNormalizer.wordPadded(normalized), AccountExtractor.allSuffixes(normalized), ownAccounts)
        }

        fun detectType(lower: String, padded: String, accounts: List<String>, ownAccounts: Set<String>): TransactionType {
            fun has(word: String) = padded.contains(" $word ")
            fun hasAny(words: List<String>) = words.any(::has)

            if (hasAny(listOf("refund", "refunded", "refund of"))) return TransactionType.REFUND

            val mentionsCard = lower.contains("credit card") || has("cc")
            if ((mentionsCard && has("payment") && hasAny(listOf("received", "credited", "towards", "thank you"))) ||
                lower.contains("credit card bill") || lower.contains("card bill payment")
            ) return TransactionType.CREDIT_CARD_PAYMENT

            if ((has("atm") && hasAny(listOf("withdrawn", "withdrawal", "wdl", "cash", "withdraw"))) || lower.contains("cash withdrawal")) {
                return TransactionType.CASH_WITHDRAWAL
            }

            val selfTransfer = hasAny(listOf("self transfer", "own account", "to self", "transferred to your", "between your accounts"))
            val twoOwn = accounts.size >= 2 && accounts.take(2).all { it in ownAccounts }
            if (selfTransfer || twoOwn) return TransactionType.TRANSFER

            val debit = firstPosition(debitWords, padded)
            val credit = firstPosition(creditWords, padded)
            return when {
                debit != null && credit != null -> if (debit <= credit) TransactionType.EXPENSE else TransactionType.INCOME
                debit != null -> TransactionType.EXPENSE
                credit != null -> TransactionType.INCOME
                else -> TransactionType.UNKNOWN
            }
        }

        fun detectStatus(lower: String, padded: String): TransactionStatus {
            fun has(word: String) = padded.contains(" $word ")
            if (listOf("failed", "declined", "unsuccessful", "rejected", "cancelled", "canceled").any(::has) ||
                lower.contains("could not be") || lower.contains("not successful")
            ) return TransactionStatus.FAILED
            if (listOf("reversed", "reversal").any(::has)) return TransactionStatus.REVERSED
            if (listOf("pending", "initiated").any(::has) || lower.contains("under process") || lower.contains("being processed")) {
                return TransactionStatus.PENDING
            }
            return TransactionStatus.SUCCESSFUL
        }

        fun detectPaymentMethod(lower: String, padded: String, type: TransactionType, paymentApp: InstitutionTemplate?): PaymentMethod {
            fun has(word: String) = padded.contains(" $word ")
            return when {
                type == TransactionType.CASH_WITHDRAWAL || has("atm") -> PaymentMethod.ATM
                has("upi") || has("vpa") || paymentApp != null || vpaLike.containsMatchIn(lower) -> PaymentMethod.UPI
                lower.contains("credit card") || has("cc") || has("creditcard") -> PaymentMethod.CREDIT_CARD
                lower.contains("debit card") || has("card") || has("pos") -> PaymentMethod.DEBIT_CARD
                has("netbanking") || lower.contains("net banking") || lower.contains("internet banking") || has("ib") -> PaymentMethod.NET_BANKING
                has("neft") || has("imps") || has("rtgs") || has("transfer") || has("transferred") -> PaymentMethod.BANK_TRANSFER
                else -> PaymentMethod.UNKNOWN
            }
        }

        private fun firstPosition(words: List<String>, padded: String): Int? =
            words.mapNotNull { word -> padded.indexOf(" $word ").takeIf { it >= 0 } }.minOrNull()
    }
}
