package com.spendly.app.ui

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val indianLocale = Locale("en", "IN")

/** ₹1,23,456.00 (Indian digit grouping). */
fun formatMoney(amount: BigDecimal, showDecimals: Boolean = true): String {
    val format = NumberFormat.getCurrencyInstance(indianLocale)
    val hasPaise = amount.stripTrailingZeros().scale() > 0
    val digits = if (showDecimals && hasPaise) 2 else 0
    format.minimumFractionDigits = digits
    format.maximumFractionDigits = digits
    return format.format(amount).replace("Rs.", "₹").replace("INR", "₹")
}

/** ₹950 · ₹12.4K · ₹3.2L · ₹1.1Cr */
fun formatCompact(amount: BigDecimal): String {
    val value = amount.abs()
    val sign = if (amount.signum() < 0) "-" else ""
    fun scaled(divisor: Long, suffix: String) =
        sign + "₹" + value.divide(BigDecimal(divisor), 1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + suffix
    return when {
        value >= BigDecimal(10_000_000) -> scaled(10_000_000, "Cr")
        value >= BigDecimal(100_000) -> scaled(100_000, "L")
        value >= BigDecimal(10_000) -> scaled(1_000, "K")
        else -> sign + formatMoney(value, showDecimals = false)
    }
}

private val dayFormat = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
private val dayTimeFormat = DateTimeFormatter.ofPattern("d MMM yyyy, h:mm a", Locale.ENGLISH)
private val shortDayFormat = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val monthFormat = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val shortMonthFormat = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)

fun formatDate(date: LocalDateTime): String = date.format(dayFormat)
fun formatDateTime(date: LocalDateTime): String = date.format(dayTimeFormat)
fun formatShortDate(date: LocalDate): String = date.format(shortDayFormat)
fun formatMonth(month: YearMonth): String = month.format(monthFormat)
fun formatShortMonth(month: YearMonth): String = month.format(shortMonthFormat)

fun relativeDayLabel(date: LocalDate, today: LocalDate = LocalDate.now()): String = when (date) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> date.format(if (date.year == today.year) DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH) else dayFormat)
}

/** Parses user input like "1,299.50" into an amount. */
fun parseUserAmount(text: String): BigDecimal? =
    text.replace(",", "").replace("₹", "").trim().toBigDecimalOrNull()?.takeIf { it.signum() > 0 }?.setScale(2, RoundingMode.HALF_UP)
