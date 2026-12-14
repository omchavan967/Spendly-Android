package com.spendly.core

import java.math.BigDecimal

enum class CsvColumnRole(val displayName: String) {
    IGNORE("Ignore"),
    DATE("Date"),
    DESCRIPTION("Description"),
    MERCHANT("Merchant"),
    DEBIT("Debit / Withdrawal"),
    CREDIT("Credit / Deposit"),
    AMOUNT("Amount (signed)"),
    DR_CR_INDICATOR("Dr/Cr Indicator"),
    REFERENCE("Reference"),
    BALANCE("Balance"),
    CATEGORY("Category")
}

data class CsvColumnMapping(val roles: List<CsvColumnRole>, val hasHeaderRow: Boolean) {
    fun indexOf(role: CsvColumnRole): Int? = roles.indexOf(role).takeIf { it >= 0 }

    /** Usable when we know the date, some amount column and a description or merchant. */
    val isComplete: Boolean
        get() = indexOf(CsvColumnRole.DATE) != null &&
            (indexOf(CsvColumnRole.AMOUNT) != null || indexOf(CsvColumnRole.DEBIT) != null || indexOf(CsvColumnRole.CREDIT) != null) &&
            (indexOf(CsvColumnRole.DESCRIPTION) != null || indexOf(CsvColumnRole.MERCHANT) != null)
}

class CsvImportException(message: String) : Exception(message)

class CsvImporter(private val parser: TransactionParser = TransactionParser()) {

    fun transactions(rows: List<List<String>>, mapping: CsvColumnMapping): List<ParsedTransaction> {
        if (rows.isEmpty()) throw CsvImportException("The file does not contain any rows.")
        if (!mapping.isComplete) throw CsvImportException("Map at least a Date, a Description and an Amount (or Debit/Credit) column.")
        val dataRows = if (mapping.hasHeaderRow) rows.drop(1) else rows
        val dates = DateExtractor(parser.configuration.referenceDate)
        val lenient = parser.withConfiguration(parser.configuration.copy(requireTransactionalLanguage = false))
        val amountIndex = mapping.indexOf(CsvColumnRole.AMOUNT)
        val signedHasNegatives = amountIndex != null && mapping.indexOf(CsvColumnRole.DR_CR_INDICATOR) == null &&
            dataRows.any { row -> row.getOrNull(amountIndex)?.let(::parseAmount)?.let { it.signum() < 0 } == true }

        return dataRows.mapNotNull { row ->
            fun value(role: CsvColumnRole): String? =
                mapping.indexOf(role)?.let { row.getOrNull(it) }?.trim()?.takeIf { it.isNotEmpty() }

            val date = value(CsvColumnRole.DATE)?.let { dates.extractDate(it) } ?: return@mapNotNull null
            val description = value(CsvColumnRole.DESCRIPTION) ?: value(CsvColumnRole.MERCHANT) ?: ""

            var amount: BigDecimal? = null
            var type = TransactionType.UNKNOWN
            val debit = value(CsvColumnRole.DEBIT)?.let(::parseAmount)
            val credit = value(CsvColumnRole.CREDIT)?.let(::parseAmount)
            val signed = value(CsvColumnRole.AMOUNT)?.let(::parseAmount)
            when {
                debit != null && debit.signum() != 0 -> { amount = debit.abs(); type = TransactionType.EXPENSE }
                credit != null && credit.signum() != 0 -> { amount = credit.abs(); type = TransactionType.INCOME }
                signed != null && signed.signum() != 0 -> {
                    amount = signed.abs()
                    val indicator = value(CsvColumnRole.DR_CR_INDICATOR)?.lowercase()
                    val raw = value(CsvColumnRole.AMOUNT)?.lowercase() ?: ""
                    type = when {
                        indicator != null -> if (indicator.startsWith("c")) TransactionType.INCOME else TransactionType.EXPENSE
                        raw.endsWith("cr") -> TransactionType.INCOME
                        signed.signum() < 0 -> TransactionType.EXPENSE
                        // If the file uses negatives for debits, positive values are credits.
                        signedHasNegatives || raw.startsWith("+") -> TransactionType.INCOME
                        else -> TransactionType.EXPENSE
                    }
                }
            }
            val finalAmount = amount?.takeIf { it.signum() > 0 }?.money() ?: return@mapNotNull null

            val hint = lenient.parse(description)
            val hinted = hint?.type ?: TransactionParser.typeHint(description, parser.configuration.ownAccountSuffixes)
            val refinedType = if (hinted in setOf(TransactionType.REFUND, TransactionType.TRANSFER, TransactionType.CASH_WITHDRAWAL, TransactionType.CREDIT_CARD_PAYMENT)) hinted else type

            val merchantSource = value(CsvColumnRole.MERCHANT) ?: hint?.merchant ?: merchantFromNarration(description)
            val merchantMatch = parser.resolveAlias(merchantSource?.let { parser.merchants.normalize(it) }, description)
            val (autoCategory, subcategory) = parser.categories.categorize(refinedType, merchantMatch, description, parser.configuration.userCategoryOverrides)
            val category = SpendingCategory.fromName(value(CsvColumnRole.CATEGORY)) ?: autoCategory

            ParsedTransaction(
                amount = finalAmount,
                type = refinedType,
                merchant = merchantMatch?.name,
                bankName = hint?.bankName,
                accountLastFour = hint?.accountLastFour,
                date = date,
                paymentMethod = hint?.paymentMethod ?: PaymentMethod.UNKNOWN,
                referenceNumber = value(CsvColumnRole.REFERENCE) ?: hint?.referenceNumber,
                category = category,
                subcategory = subcategory,
                availableBalance = value(CsvColumnRole.BALANCE)?.let(::parseAmount),
                confidence = when { merchantMatch == null -> 0.7; merchantMatch.isKnown -> 0.92; else -> 0.82 },
                rawText = row.joinToString(" | ")
            )
        }
    }

    companion object {
        private val BYTE_ORDER_MARK = 0xFEFF.toChar().toString()

        /** RFC 4180-style parsing with quoted fields, escaped quotes, CRLF and ; / tab / | delimiters. */
        fun parseRows(content: String): List<List<String>> {
            val text = content.removePrefix(BYTE_ORDER_MARK)
            val delimiter = detectDelimiter(text)
            val rows = mutableListOf<List<String>>()
            var row = mutableListOf<String>()
            val field = StringBuilder()
            var inQuotes = false

            fun endField() { row.add(field.toString().trim()); field.setLength(0) }
            fun endRow() {
                endField()
                if (row.any { it.isNotEmpty() }) rows.add(row)
                row = mutableListOf()
            }

            var i = 0
            while (i < text.length) {
                val char = text[i]
                if (inQuotes) {
                    if (char == '"') {
                        if (i + 1 < text.length && text[i + 1] == '"') { field.append('"'); i++ } else inQuotes = false
                    } else field.append(char)
                } else when (char) {
                    '"' -> inQuotes = true
                    delimiter -> endField()
                    '\n', '\r' -> endRow()
                    else -> field.append(char)
                }
                i++
            }
            if (field.isNotEmpty() || row.isNotEmpty()) endRow()
            return rows
        }

        private fun detectDelimiter(text: String): Char {
            val firstLine = text.lineSequence().firstOrNull() ?: text
            return listOf(',', ';', '\t', '|').maxByOrNull { d -> firstLine.count { it == d } } ?: ','
        }

        private val headerSynonyms: List<Pair<CsvColumnRole, List<String>>> = listOf(
            CsvColumnRole.DATE to listOf("date", "txn date", "transaction date", "value date", "posting date", "tran date"),
            CsvColumnRole.DEBIT to listOf("debit", "withdrawal", "withdrawal amt", "withdrawals", "debit amount", "dr", "money out", "paid out"),
            CsvColumnRole.CREDIT to listOf("credit", "deposit", "deposit amt", "deposits", "credit amount", "cr", "money in", "paid in"),
            CsvColumnRole.DR_CR_INDICATOR to listOf("dr/cr", "cr/dr", "type", "txn type", "debit/credit"),
            CsvColumnRole.AMOUNT to listOf("amount", "amt", "transaction amount", "inr", "amount (inr)", "value"),
            CsvColumnRole.REFERENCE to listOf("reference", "ref", "ref no", "chq/ref no", "cheque no", "utr", "reference number", "chq ref number"),
            CsvColumnRole.BALANCE to listOf("balance", "closing balance", "running balance", "available balance"),
            CsvColumnRole.MERCHANT to listOf("merchant", "payee", "beneficiary", "paid to", "name"),
            CsvColumnRole.CATEGORY to listOf("category"),
            CsvColumnRole.DESCRIPTION to listOf("description", "narration", "particulars", "details", "remarks", "transaction details", "transaction remarks")
        )

        fun detectMapping(rows: List<List<String>>): CsvColumnMapping {
            val header = rows.firstOrNull() ?: return CsvColumnMapping(emptyList(), false)
            val roles = MutableList(header.size) { CsvColumnRole.IGNORE }
            var matchedAny = false
            header.forEachIndexed { index, title ->
                val normalized = title.lowercase().replace(".", "").trim()
                val role = headerSynonyms.firstOrNull { normalized in it.second }?.first
                    ?: headerSynonyms.firstOrNull { entry -> entry.second.any { it.length > 2 && normalized.contains(it) } }?.first
                if (role != null && role !in roles) { roles[index] = role; matchedAny = true }
            }
            return if (matchedAny) CsvColumnMapping(roles, true) else inferMapping(rows)
        }

        /** Header-less files: infer roles from the first rows' content. */
        private fun inferMapping(rows: List<List<String>>): CsvColumnMapping {
            val sample = rows.take(10)
            val columnCount = sample.maxOfOrNull { it.size } ?: 0
            val roles = MutableList(columnCount) { CsvColumnRole.IGNORE }
            val dates = DateExtractor()
            fun fraction(column: Int, predicate: (String) -> Boolean): Double {
                val values = sample.mapNotNull { it.getOrNull(column) }.filter { it.isNotEmpty() }
                return if (values.isEmpty()) 0.0 else values.count(predicate).toDouble() / values.size
            }
            val numeric = mutableListOf<Int>()
            val textColumns = mutableListOf<Pair<Int, Double>>()
            for (column in 0 until columnCount) {
                when {
                    CsvColumnRole.DATE !in roles && fraction(column) { dates.extractDate(it) != null } > 0.7 -> roles[column] = CsvColumnRole.DATE
                    fraction(column) { parseAmount(it) != null } > 0.7 -> numeric += column
                    else -> textColumns += column to sample.map { (it.getOrNull(column) ?: "").length }.average()
                }
            }
            textColumns.maxByOrNull { it.second }?.let { roles[it.first] = CsvColumnRole.DESCRIPTION }
            numeric.firstOrNull()?.let { roles[it] = CsvColumnRole.AMOUNT }
            if (numeric.size >= 2) roles[numeric.last()] = CsvColumnRole.BALANCE
            return CsvColumnMapping(roles, false)
        }

        /** Parses "1,299.00", "-450", "₹ 2,000 Dr", "(500.00)". */
        fun parseAmount(raw: String): BigDecimal? {
            val text = raw.trim()
            var negative = text.startsWith("-") || (text.startsWith("(") && text.endsWith(")"))
            if (text.lowercase().endsWith("dr")) negative = true
            val digits = text.filter { it.isDigit() || it == '.' || it == ',' }
            if (digits.isEmpty()) return null
            val value = AmountExtractor.normalizeNumber(digits) ?: return null
            return if (negative) value.negate() else value
        }

        private val narrationNoise = setOf("upi", "pos", "neft", "imps", "rtgs", "ecom", "ach", "nach", "p2m", "p2a", "dr", "cr", "payment", "ib", "mb")

        /** Narrations look like "UPI/123456789/SWIGGY/swiggy@icici" or "POS 4321XXXX AMAZON IN". */
        fun merchantFromNarration(narration: String): String? =
            narration.split('/', '-', '|')
                .map { it.trim() }
                .firstOrNull { part ->
                    part.length >= 3 && part.any { it.isLetter() } &&
                        part.lowercase() !in narrationNoise && !part.contains('@') &&
                        part.count { it.isDigit() } < part.length / 2
                }
    }
}
