package com.spendly.app.data

/** Plain-text exports the user explicitly asks for. Exported files are NOT encrypted — the UI says so. */
object Exporter {
    private val header = listOf(
        "Date", "Type", "Amount", "Merchant", "Category", "Subcategory", "Payment Method", "Status",
        "Bank", "Account", "Reference", "Notes", "Source"
    )

    fun csv(transactions: List<TransactionRecord>): String = buildString {
        appendLine(header.joinToString(","))
        transactions.sortedBy { it.date }.forEach { t ->
            val fields = listOf(
                t.date.toString(), t.type.displayName, t.amount.toPlainString(), t.merchant.orEmpty(), t.category.displayName,
                t.subcategory.orEmpty(), t.paymentMethod.displayName, t.status.displayName, t.bankName.orEmpty(),
                t.accountLastFour?.let { "XX$it" }.orEmpty(), t.referenceNumber.orEmpty(), t.notes.orEmpty(), t.source.displayName
            )
            appendLine(fields.joinToString(",") { escape(it) })
        }
    }

    private fun escape(value: String): String {
        // Neutralise spreadsheet formulas and quote fields containing separators.
        val safe = if (value.isNotEmpty() && value[0] in "=+-@" && value.toBigDecimalOrNull() == null) "'$value" else value
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }
}
