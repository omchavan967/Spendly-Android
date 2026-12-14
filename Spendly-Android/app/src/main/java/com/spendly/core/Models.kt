package com.spendly.core

import java.math.BigDecimal
import java.time.LocalDateTime
import java.util.UUID

enum class TransactionType(val displayName: String) {
    EXPENSE("Expense"),
    INCOME("Income"),
    TRANSFER("Transfer"),
    REFUND("Refund"),
    CASH_WITHDRAWAL("Cash Withdrawal"),
    CREDIT_CARD_PAYMENT("Credit Card Payment"),
    UNKNOWN("Unknown");

    /** Money leaving the user's pocket that counts towards spending. */
    val isOutflowSpending: Boolean get() = this == EXPENSE || this == CASH_WITHDRAWAL
}

enum class PaymentMethod(val displayName: String) {
    UPI("UPI"),
    DEBIT_CARD("Debit Card"),
    CREDIT_CARD("Credit Card"),
    NET_BANKING("Net Banking"),
    ATM("ATM"),
    CASH("Cash"),
    BANK_TRANSFER("Bank Transfer"),
    UNKNOWN("Unknown")
}

enum class TransactionStatus(val displayName: String, val countsTowardsTotals: Boolean) {
    SUCCESSFUL("Successful", true),
    PENDING("Pending", false),
    FAILED("Failed", false),
    REVERSED("Reversed", false),
    REFUNDED("Refunded", true),
    UNKNOWN("Unknown", true)
}

enum class TransactionSource(val displayName: String) {
    SMS("Bank SMS"),
    PASTED_MESSAGE("Pasted Message"),
    CSV("CSV Import"),
    MANUAL("Manual Entry"),
    BACKUP("Restored Backup"),
    SAMPLE("Sample Data")
}

enum class SpendingCategory(val displayName: String, val emoji: String, val isIncomeCategory: Boolean = false) {
    FOOD_DINING("Food & Dining", "🍔"),
    SHOPPING("Shopping", "🛒"),
    TRAVEL("Travel", "🚕"),
    FUEL("Fuel", "⛽"),
    GROCERIES("Groceries", "🥦"),
    BILLS_UTILITIES("Bills & Utilities", "💡"),
    ENTERTAINMENT("Entertainment", "🎬"),
    SUBSCRIPTIONS("Subscriptions", "🔁"),
    HEALTHCARE("Healthcare", "💊"),
    EDUCATION("Education", "🎓"),
    RENT("Rent", "🏠"),
    EMI_LOANS("EMI & Loans", "🏦"),
    INSURANCE("Insurance", "🛡️"),
    INVESTMENTS("Investments", "📈"),
    TRANSFERS("Transfers", "🔄"),
    CASH_WITHDRAWAL("Cash Withdrawal", "💵"),
    PERSONAL("Personal", "🧴"),
    HOUSEHOLD("Household", "🧺"),
    SALARY("Salary", "💼", true),
    INTEREST("Interest", "🪙", true),
    REFUNDS("Refunds", "↩️", true),
    OTHER_INCOME("Other Income", "💰", true),
    OTHER("Other", "📦");

    companion object {
        val expenseCategories: List<SpendingCategory> get() = entries.filter { !it.isIncomeCategory }
        val incomeCategories: List<SpendingCategory> get() = entries.filter { it.isIncomeCategory }

        fun fromName(text: String?): SpendingCategory? {
            if (text == null) return null
            val lower = text.trim().lowercase()
            return entries.firstOrNull { it.name.lowercase() == lower || it.displayName.lowercase() == lower }
        }
    }
}

/** The structured result of parsing a message, CSV row or pasted text. */
data class ParsedTransaction(
    val id: String = UUID.randomUUID().toString(),
    val amount: BigDecimal,
    val currency: String = "INR",
    val type: TransactionType,
    val status: TransactionStatus = TransactionStatus.SUCCESSFUL,
    val merchant: String? = null,
    val bankName: String? = null,
    val accountLastFour: String? = null,
    val counterpartyAccountLastFour: String? = null,
    val date: LocalDateTime? = null,
    val paymentMethod: PaymentMethod = PaymentMethod.UNKNOWN,
    val referenceNumber: String? = null,
    val category: SpendingCategory = SpendingCategory.OTHER,
    val subcategory: String? = null,
    val availableBalance: BigDecimal? = null,
    val confidence: Double = 0.5,
    val rawText: String = ""
) {
    val needsReview: Boolean get() = confidence < REVIEW_THRESHOLD

    companion object {
        /** Parser results below this confidence go to the review queue. */
        const val REVIEW_THRESHOLD = 0.8
    }
}

/** Amounts are always kept with two decimals so equality checks are reliable. */
fun BigDecimal.money(): BigDecimal = setScale(2, java.math.RoundingMode.HALF_UP)
