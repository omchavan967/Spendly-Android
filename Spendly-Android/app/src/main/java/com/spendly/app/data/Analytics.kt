package com.spendly.app.data

import com.spendly.core.SpendingCategory
import com.spendly.core.money
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

data class CategoryTotal(val category: SpendingCategory, val amount: BigDecimal, val share: Double)
data class MerchantTotal(val merchant: String, val amount: BigDecimal, val count: Int)
data class BudgetStatus(val budget: Budget, val spent: BigDecimal) {
    val progress: Double get() = if (budget.limit.signum() <= 0) 0.0 else spent.toDouble() / budget.limit.toDouble()
    val remaining: BigDecimal get() = (budget.limit - spent).max(BigDecimal.ZERO)
}

/** Pure spending calculations used by the dashboard, analytics and budget alerts. */
/** Money available across the user's own accounts, from the "Avl Bal" in their latest bank messages. */
data class BalanceSummary(val total: BigDecimal, val accounts: Int, val asOf: java.time.LocalDateTime)

class SpendingAnalytics(private val transactions: List<TransactionRecord>) {

    fun inMonth(month: YearMonth) = transactions.filter { YearMonth.from(it.date) == month }

    /**
     * Sums the most recent reported balance of each account. Credit cards are skipped (their "available" figure is
     * a credit limit, not money). Returns null when no message has carried a balance yet.
     */
    fun availableBalance(accounts: List<Account>): BalanceSummary? {
        val cards = accounts.filter { it.kind == AccountKind.CREDIT_CARD }.map { it.lastFour }.toSet()
        val latest = transactions
            .filter { it.availableBalance != null && it.accountLastFour != null && it.accountLastFour !in cards }
            .groupBy { it.accountLastFour!! }
            .mapNotNull { (_, items) -> items.maxByOrNull { it.date } }
        if (latest.isEmpty()) return null
        return BalanceSummary(latest.sumOf { it.availableBalance!! }.money(), latest.size, latest.maxOf { it.date })
    }

    fun spent(month: YearMonth, category: SpendingCategory? = null): BigDecimal =
        inMonth(month).filter { category == null || it.category == category }.sumOf { it.spendingContribution }.max(BigDecimal.ZERO).money()

    fun income(month: YearMonth): BigDecimal = inMonth(month).sumOf { it.incomeContribution }.money()

    fun spentBetween(start: LocalDate, endInclusive: LocalDate): BigDecimal = transactions
        .filter { !it.date.toLocalDate().isBefore(start) && !it.date.toLocalDate().isAfter(endInclusive) }
        .sumOf { it.spendingContribution }.max(BigDecimal.ZERO).money()

    fun categoryTotals(month: YearMonth): List<CategoryTotal> {
        val byCategory = inMonth(month).groupBy { it.category }
            .mapValues { (_, items) -> items.sumOf { it.spendingContribution } }
            .filterValues { it.signum() > 0 }
        val total = byCategory.values.fold(BigDecimal.ZERO, BigDecimal::add)
        return byCategory.map { (category, amount) ->
            CategoryTotal(category, amount.money(), if (total.signum() > 0) amount.toDouble() / total.toDouble() else 0.0)
        }.sortedByDescending { it.amount }
    }

    fun topMerchants(month: YearMonth, limit: Int = 5): List<MerchantTotal> = inMonth(month)
        .filter { it.merchant != null && it.spendingContribution.signum() > 0 }
        .groupBy { it.merchant!! }
        .map { (merchant, items) -> MerchantTotal(merchant, items.sumOf { it.spendingContribution }.money(), items.size) }
        .sortedByDescending { it.amount }
        .take(limit)

    /** Spending per day of the month (index 0 = day 1). */
    fun dailySeries(month: YearMonth): List<BigDecimal> {
        val totals = Array(month.lengthOfMonth()) { BigDecimal.ZERO }
        inMonth(month).forEach { totals[it.date.dayOfMonth - 1] = totals[it.date.dayOfMonth - 1] + it.spendingContribution }
        return totals.map { it.max(BigDecimal.ZERO) }
    }

    /** Spending for the last [count] months, oldest first. */
    fun monthlySeries(endMonth: YearMonth, count: Int = 6): List<Pair<YearMonth, BigDecimal>> =
        (count - 1 downTo 0).map { endMonth.minusMonths(it.toLong()) }.map { it to spent(it) }

    fun weeklySeries(today: LocalDate, weeks: Int = 8): List<Pair<LocalDate, BigDecimal>> {
        val thisWeek = today.with(DayOfWeek.MONDAY)
        return (weeks - 1 downTo 0).map { thisWeek.minusWeeks(it.toLong()) }.map { start -> start to spentBetween(start, start.plusDays(6)) }
    }

    fun budgetStatuses(budgets: List<Budget>, month: YearMonth): List<BudgetStatus> =
        budgets.map { BudgetStatus(it, spent(month, it.category)) }

    /** Short plain-language observations for the dashboard. */
    fun insights(month: YearMonth, today: LocalDate): List<String> {
        val result = mutableListOf<String>()
        val current = spent(month)
        val previous = spent(month.minusMonths(1))
        if (previous.signum() > 0 && current.signum() > 0) {
            // Compare against the same number of days last month for a fair comparison.
            val day = if (YearMonth.from(today) == month) today.dayOfMonth else month.lengthOfMonth()
            val prevMonth = month.minusMonths(1)
            val prevSoFar = spentBetween(prevMonth.atDay(1), prevMonth.atDay(minOf(day, prevMonth.lengthOfMonth())))
            if (prevSoFar.signum() > 0) {
                val change = (current - prevSoFar).divide(prevSoFar, 4, RoundingMode.HALF_UP).toDouble() * 100
                if (change >= 10) result += "You've spent ${change.toInt()}% more than at this point last month."
                else if (change <= -10) result += "You've spent ${(-change).toInt()}% less than at this point last month."
            }
        }
        categoryTotals(month).firstOrNull()?.let {
            result += "${it.category.displayName} is your biggest category this month (${(it.share * 100).toInt()}%)."
        }
        topMerchants(month, 1).firstOrNull()?.takeIf { it.count >= 3 }?.let {
            result += "You paid ${it.merchant} ${it.count} times this month."
        }
        val weekendSpend = inMonth(month).filter { it.date.dayOfWeek == DayOfWeek.SATURDAY || it.date.dayOfWeek == DayOfWeek.SUNDAY }
            .sumOf { it.spendingContribution }
        if (current.signum() > 0 && weekendSpend.toDouble() / current.toDouble() > 0.4) {
            result += "Over 40% of this month's spending happened on weekends."
        }
        return result
    }
}
