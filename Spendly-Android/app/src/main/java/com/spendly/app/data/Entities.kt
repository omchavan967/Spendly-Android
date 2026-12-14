package com.spendly.app.data

import com.spendly.core.ParsedTransaction
import com.spendly.core.PaymentMethod
import com.spendly.core.SpendingCategory
import com.spendly.core.TransactionFingerprint
import com.spendly.core.TransactionSource
import com.spendly.core.TransactionStatus
import com.spendly.core.TransactionType
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.YearMonth
import java.util.UUID

data class TransactionRecord(
    val id: String = UUID.randomUUID().toString(),
    val amount: BigDecimal,
    val type: TransactionType,
    val status: TransactionStatus = TransactionStatus.SUCCESSFUL,
    val merchant: String? = null,
    val bankName: String? = null,
    val accountLastFour: String? = null,
    val counterpartyAccountLastFour: String? = null,
    val date: LocalDateTime,
    val paymentMethod: PaymentMethod = PaymentMethod.UNKNOWN,
    val referenceNumber: String? = null,
    val category: SpendingCategory = SpendingCategory.OTHER,
    val subcategory: String? = null,
    val availableBalance: BigDecimal? = null,
    val confidence: Double = 1.0,
    val rawText: String = "",
    val source: TransactionSource = TransactionSource.MANUAL,
    val notes: String? = null,
    val isReviewed: Boolean = true,
    val isPossibleDuplicate: Boolean = false,
    /** Set when the user reviewed a possible duplicate and kept it: it is never flagged or removed again. */
    val keptAsUnique: Boolean = false,
    val linkedTransactionId: String? = null,
    val isRecurring: Boolean = false,
    val createdAt: Long = System.currentTimeMillis()
) {
    val displayName: String
        get() = merchant ?: when (type) {
            TransactionType.INCOME -> category.displayName
            TransactionType.CASH_WITHDRAWAL -> "ATM Withdrawal"
            TransactionType.TRANSFER -> "Transfer"
            TransactionType.CREDIT_CARD_PAYMENT -> "Card Bill Payment"
            else -> bankName ?: "Transaction"
        }

    /** Positive for money spent, negative for refunds; zero for everything that is not spending. */
    val spendingContribution: BigDecimal
        get() = when {
            !status.countsTowardsTotals -> BigDecimal.ZERO
            type.isOutflowSpending -> amount
            type == TransactionType.REFUND -> amount.negate()
            else -> BigDecimal.ZERO
        }

    val incomeContribution: BigDecimal
        get() = if (status.countsTowardsTotals && type == TransactionType.INCOME) amount else BigDecimal.ZERO

    val isInflow: Boolean get() = type == TransactionType.INCOME || type == TransactionType.REFUND

    val needsReview: Boolean get() = !isReviewed

    val month: YearMonth get() = YearMonth.from(date)

    val fingerprint: TransactionFingerprint
        get() = TransactionFingerprint(id, amount, date, merchant, type, accountLastFour, referenceNumber)

    companion object {
        fun from(parsed: ParsedTransaction, source: TransactionSource, fallbackDate: LocalDateTime, reviewed: Boolean) = TransactionRecord(
            id = parsed.id,
            amount = parsed.amount,
            type = parsed.type,
            status = parsed.status,
            merchant = parsed.merchant,
            bankName = parsed.bankName,
            accountLastFour = parsed.accountLastFour,
            counterpartyAccountLastFour = parsed.counterpartyAccountLastFour,
            date = parsed.date ?: fallbackDate,
            paymentMethod = parsed.paymentMethod,
            referenceNumber = parsed.referenceNumber,
            category = parsed.category,
            subcategory = parsed.subcategory,
            availableBalance = parsed.availableBalance,
            confidence = parsed.confidence,
            rawText = parsed.rawText,
            source = source,
            isReviewed = reviewed
        )
    }
}

enum class AccountKind(val displayName: String) { BANK_ACCOUNT("Bank Account"), CREDIT_CARD("Credit Card"), WALLET("Wallet") }

data class Account(
    val id: String = UUID.randomUUID().toString(),
    val bankName: String,
    val lastFour: String,
    val kind: AccountKind = AccountKind.BANK_ACCOUNT,
    val nickname: String? = null,
    /** Own accounts are used to recognise transfers between them. */
    val isOwnAccount: Boolean = true
) {
    val title: String get() = nickname ?: "$bankName ••$lastFour"
}

data class Budget(
    val id: String = UUID.randomUUID().toString(),
    /** null means the overall monthly budget. */
    val category: SpendingCategory? = null,
    val limit: BigDecimal,
    val alertThresholds: List<Int> = listOf(80, 90, 100),
    val lastAlertedThreshold: Int = 0,
    val lastAlertPeriod: String? = null
) {
    val title: String get() = category?.displayName ?: "Overall"
}

enum class ThemeMode(val displayName: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }

data class AppSettings(
    val onboardingComplete: Boolean = false,
    val appLockEnabled: Boolean = false,
    val blockScreenshots: Boolean = true,
    /** Real-time SMS sync: log bank SMS as they arrive and catch up on anything missed. On by default. */
    val smsSync: Boolean = true,
    val notifyOnAutoLog: Boolean = true,
    val budgetAlerts: Boolean = true,
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val lastSmsScanMillis: Long = 0,
    /** When the encrypted backup taken before the last duplicate cleanup was saved (0 = none). */
    val cleanupSnapshotAt: Long = 0,
    /** Parser version that saved SMS were last checked with (see Ledger.reprocess). */
    val parserVersion: Int = Ledger.PARSER_VERSION
)

data class AppData(
    val transactions: List<TransactionRecord> = emptyList(),
    val accounts: List<Account> = emptyList(),
    val budgets: List<Budget> = emptyList(),
    /** Remembered categories keyed by MerchantNormalizer.key(merchant). */
    val merchantCategories: Map<String, SpendingCategory> = emptyMap(),
    /** Merchant renames keyed by MerchantNormalizer.key(original name or keyword) → the user's chosen name. */
    val merchantAliases: Map<String, String> = emptyMap(),
    val settings: AppSettings = AppSettings()
) {
    fun transaction(id: String): TransactionRecord? = transactions.firstOrNull { it.id == id }
    val ownAccountSuffixes: Set<String> get() = accounts.filter { it.isOwnAccount }.map { it.lastFour }.toSet()
    val reviewQueue: List<TransactionRecord> get() = transactions.filter { it.needsReview }.sortedByDescending { it.date }
}
