package com.spendly.core

/**
 * A configurable description of a bank or payment app. New institutions are supported by adding a template —
 * the parser itself stays generic.
 */
data class InstitutionTemplate(
    val name: String,
    val kind: Kind,
    /** Lower-case phrases matched as whole words in the message body. */
    val aliases: List<String>,
    /** Upper-case DLT sender-ID fragments, e.g. "HDFCBK" in "VM-HDFCBK". */
    val senderIds: List<String> = emptyList(),
    /** Institution-specific merchant patterns tried before the generic ones. Group 1 must be the merchant. */
    val merchantPatterns: List<Regex> = emptyList()
) {
    enum class Kind { BANK, PAYMENT_APP }
}

class BankRegistry(templates: List<InstitutionTemplate> = DEFAULT_TEMPLATES) {
    private val templates = templates.toMutableList()

    fun register(template: InstitutionTemplate) {
        templates.removeAll { it.name == template.name }
        templates.add(0, template)
    }

    /** Detects the bank first; falls back to a payment app if no bank is mentioned. */
    fun detect(text: String, sender: String? = null): InstitutionTemplate? {
        if (sender != null) detectSender(sender)?.let { return it }
        val padded = TextNormalizer.wordPadded(text)
        val matches = templates.mapNotNull { template ->
            val first = template.aliases.mapNotNull { alias -> padded.indexOf(" $alias ").takeIf { it >= 0 } }.minOrNull()
            first?.let { template to it }
        }
        matches.filter { it.first.kind == InstitutionTemplate.Kind.BANK }.minByOrNull { it.second }?.let { return it.first }
        return matches.minByOrNull { it.second }?.first
    }

    fun detectSender(sender: String): InstitutionTemplate? {
        val upper = sender.uppercase()
        return templates.firstOrNull { template -> template.senderIds.any { upper.contains(it) } }
    }

    fun paymentApp(text: String): InstitutionTemplate? {
        val padded = TextNormalizer.wordPadded(text)
        return templates.firstOrNull { template ->
            template.kind == InstitutionTemplate.Kind.PAYMENT_APP && template.aliases.any { padded.contains(" $it ") }
        }
    }

    companion object {
        private val BANK = InstitutionTemplate.Kind.BANK
        private val APP = InstitutionTemplate.Kind.PAYMENT_APP

        val DEFAULT_TEMPLATES = listOf(
            InstitutionTemplate("HDFC Bank", BANK, listOf("hdfc bank", "hdfcbank", "hdfc"), listOf("HDFCBK", "HDFCBN")),
            InstitutionTemplate("ICICI Bank", BANK, listOf("icici bank", "icici"), listOf("ICICIB", "ICICIT")),
            InstitutionTemplate("SBI", BANK, listOf("state bank of india", "state bank", "sbi"), listOf("SBIINB", "SBIUPI", "SBMSMS", "ATMSBI", "CBSSBI", "SBICRD")),
            InstitutionTemplate("Axis Bank", BANK, listOf("axis bank", "axisbank", "axis"), listOf("AXISBK", "AXISMR")),
            InstitutionTemplate("Kotak Mahindra Bank", BANK, listOf("kotak mahindra bank", "kotak bank", "kotak"), listOf("KOTAKB", "KMBANK")),
            InstitutionTemplate("IndusInd Bank", BANK, listOf("indusind bank", "indusind"), listOf("INDUSB", "INDUSS")),
            InstitutionTemplate("Yes Bank", BANK, listOf("yes bank", "yesbank"), listOf("YESBNK", "YESBK")),
            InstitutionTemplate("IDFC FIRST Bank", BANK, listOf("idfc first bank", "idfc first", "idfc"), listOf("IDFCFB", "IDFCBK")),
            InstitutionTemplate("Bank of Baroda", BANK, listOf("bank of baroda", "bankofbaroda", "baroda"), listOf("BOBTXN", "BOBSMS", "BOBCRD")),
            InstitutionTemplate("Punjab National Bank", BANK, listOf("punjab national bank", "pnb"), listOf("PNBSMS", "PNBBNK")),
            InstitutionTemplate("Canara Bank", BANK, listOf("canara bank", "canara"), listOf("CANBNK", "CNRBNK")),
            InstitutionTemplate("Union Bank of India", BANK, listOf("union bank of india", "union bank"), listOf("UBOI", "UNIONB")),
            InstitutionTemplate("Federal Bank", BANK, listOf("federal bank", "fedbank"), listOf("FEDBNK", "FEDFIB")),
            InstitutionTemplate("RBL Bank", BANK, listOf("rbl bank", "rbl"), listOf("RBLBNK", "RBLCRD")),
            InstitutionTemplate("AU Small Finance Bank", BANK, listOf("au small finance bank", "au small finance", "au bank", "aubank"), listOf("AUBANK", "AUSFB")),
            InstitutionTemplate("Google Pay", APP, listOf("google pay", "gpay"), listOf("GPAY")),
            InstitutionTemplate("PhonePe", APP, listOf("phonepe", "phone pe"), listOf("PHONPE")),
            InstitutionTemplate("Paytm", APP, listOf("paytm", "paytm payments bank"), listOf("PAYTMB", "IPAYTM")),
            InstitutionTemplate("Amazon Pay", APP, listOf("amazon pay", "amazonpay"), listOf("AMAZON", "AMZPAY")),
            InstitutionTemplate("BHIM", APP, listOf("bhim", "bhim upi"), listOf("BHIMUP"))
        )
    }
}

enum class FinancialMessageKind { TRANSACTION, OTP, PROMOTIONAL, BALANCE_NOTIFICATION, REMINDER, COLLECT_REQUEST, NOT_FINANCIAL }

/** Decides what kind of message a text is before any extraction happens. */
object FinancialMessageClassifier {
    private val transactionVerbs = listOf(
        "debited", "credited", "spent", "paid", "sent", "received", "withdrawn", "withdrawal", "wdl",
        "deducted", "charged", "purchase", "purchased", "transferred", "refunded", "refund", "reversed",
        "deposited", "txn", "transaction", "payment", "dr", "cr", "failed", "declined"
    )
    private val otpMarkers = listOf(
        "otp", "one time password", "one-time password", "verification code", "security code",
        "do not share", "never share", "dont share", "don't share"
    )
    private val promoMarkers = listOf(
        "offer", "apply now", "pre approved", "pre-approved", "preapproved", "eligible", "get up to",
        "upto", "up to", "click", "hurry", "limited period", "exclusive", "congratulations", "t&c", "tnc",
        "win", "avail", "voucher", "coupon", "instant loan", "loan approved", "personal loan of", "download the app"
    )
    private val reminderMarkers = listOf(
        "is due", "due on", "due by", "due date", "will be debited", "will be auto debited", "is scheduled",
        "reminder", "statement is generated", "statement generated", "total amt due", "total amount due",
        "min amt due", "minimum amount due", "amount due", "pay by", "please pay", "kindly pay", "pay now", "pay before",
        "bill is generated", "bill generated", "overdue", "last date", "set up autopay", "never miss", "ignore if already paid",
        "will be auto-debited", "to be debited", "upcoming payment", "late fee"
    )

    /**
     * Phrases that mention money moving without it having happened ("ignore if already paid",
     * "will be debited"). They are removed before looking for transaction verbs, so a reminder that says
     * "paid" or "debited" in a conditional way isn't mistaken for a real payment.
     */
    private val conditionalPhrases = listOf(
        Regex("""(?:please\s+)?ignore\s+(?:this\s+(?:message|sms|reminder)\s+)?if\s+(?:you\s+have\s+)?(?:already\s+)?(?:paid|done|made|cleared)[^.]*"""),
        Regex("""if\s+(?:you\s+have\s+)?(?:already\s+)?(?:paid|made\s+the\s+payment|cleared)[^.]*"""),
        Regex("""(?:will|shall|to)\s+be\s+(?:auto[\s-]?)?(?:debited|deducted|charged|paid|presented)"""),
        Regex("""(?:avoid|to\s+avoid)\s+[^.]*(?:charges|fee|penalty)""")
    )

    private fun withoutConditionals(lower: String): String = conditionalPhrases.fold(lower) { text, regex -> regex.replace(text, " ") }
    private val collectMarkers = listOf(
        "collect request", "requested money", "has requested", "requesting payment", "payment request", "approve the request"
    )
    private val balanceMarkers = listOf(
        "available balance", "avl bal", "avbl bal", "account balance", "balance in your", "balance is", "bal as on", "closing balance"
    )
    /** Verbs that show money already moved; they outrank reminder wording. */
    private val completedVerbs = listOf("debited", "credited", "spent", "withdrawn", "paid", "deducted", "charged", "received")

    fun classify(text: String): FinancialMessageKind {
        val lower = text.lowercase()
        val padded = TextNormalizer.wordPadded(text)
        val transactionAmount = AmountExtractor.transactionAmount(text)
        val hasAmount = transactionAmount != null || AmountExtractor.balanceAmount(text) != null

        if (containsAny(lower, padded, otpMarkers) && (padded.contains(" otp ") || lower.contains("code") || lower.contains("password"))) {
            return FinancialMessageKind.OTP
        }
        if (containsAny(lower, padded, collectMarkers)) return FinancialMessageKind.COLLECT_REQUEST
        if (!hasAmount) return FinancialMessageKind.NOT_FINANCIAL

        // Verbs are only counted outside conditional phrases ("ignore if already paid", "will be debited").
        val factual = TextNormalizer.wordPadded(withoutConditionals(lower))
        val hasVerb = transactionVerbs.any { factual.contains(" $it ") }
        val hasAccountReference = AccountExtractor.accountSuffix(text) != null
        val hasPromo = containsAny(lower, padded, promoMarkers)
        val hasCompletedVerb = completedVerbs.any { factual.contains(" $it ") }

        if (hasPromo && !hasAccountReference && !hasCompletedVerb) return FinancialMessageKind.PROMOTIONAL
        if (containsAny(lower, padded, reminderMarkers) && !hasCompletedVerb) return FinancialMessageKind.REMINDER
        if (hasVerb && transactionAmount != null) return FinancialMessageKind.TRANSACTION
        if (containsAny(lower, padded, balanceMarkers)) return FinancialMessageKind.BALANCE_NOTIFICATION
        return if (hasPromo) FinancialMessageKind.PROMOTIONAL else FinancialMessageKind.NOT_FINANCIAL
    }

    private fun containsAny(lower: String, padded: String, markers: List<String>): Boolean = markers.any { marker ->
        if (marker.any { !it.isLetterOrDigit() && it != ' ' }) lower.contains(marker) else padded.contains(" $marker ")
    }
}

object AccountExtractor {
    private val labeled = pattern(
        """\b(?:a/c|a/c\.|acct|account|ac|card|credit card|debit card|cc)\s*(?:no\.?|number)?\s*(?:ending\s*(?:with|in)?\s*)?[:\-]?\s*[x*.]*\s*(\d{3,6})\b"""
    )
    private val masked = pattern("""(?<![a-z0-9])[x*]{2,}\s*-?(\d{3,6})\b""")

    /** All account suffixes mentioned, in order of appearance (last four digits each). */
    fun allSuffixes(text: String): List<String> {
        val found = mutableListOf<Pair<Int, String>>()
        for (regex in listOf(labeled, masked)) {
            for (match in regex.findAll(text)) {
                val digits = match.groups[1]?.value ?: continue
                val suffix = digits.takeLast(4)
                if (found.none { it.second == suffix }) found += match.range.first to suffix
            }
        }
        return found.sortedBy { it.first }.map { it.second }
    }

    fun accountSuffix(text: String): String? = allSuffixes(text).firstOrNull()
}

object ReferenceExtractor {
    private val regex = pattern(
        """\b(?:upi\s*ref(?:erence)?(?:\s*no)?|ref(?:erence)?(?:\s*(?:no|number|id))?|utr(?:\s*no)?|rrn|txn\s*(?:id|no)|transaction\s*(?:id|no))\.?\s*[:#\-]?\s*([A-Za-z0-9]*\d[A-Za-z0-9]{4,})"""
    )

    /** ICICI writes "UPI:631807217191" without the word "ref". */
    private val upiColon = pattern("""\bupi\s*[:#]\s*(\d{9,})""")

    fun reference(text: String): String? = (regex.find(text) ?: upiColon.find(text))?.groups?.get(1)?.value
}

/**
 * Prepares a message for merchant extraction. Banks append dispute numbers, helplines, links and balance lines
 * whose words ("to", "call", "by") look like payee phrases, so those parts are removed first.
 * Amounts and dates are still read from the original text.
 */
object MessageCleaner {
    /** "CL.Avl" → "CL. Avl", "26;SHAIKH" → "26; SHAIKH" so sentence ends are recognisable. */
    private val missingSpace = Regex("""([.;])(?=[A-Z][a-z]|[A-Z]{2})|;(?=\S)""")
    private val links = pattern("""https?://\S+|www\.\S+|\b[a-z0-9-]+(?:\.[a-z0-9-]+)*\.(?:in|com|co|me|ly)/\S*""")
    private val boilerplate = pattern(
        """\b(?:to\s+dispute|for\s+dispute|raise\s+a\s+dispute|call\s+(?:us\s+)?(?:on\s+|at\s+)?\+?\d|sms\s+block|to\s+block|""" +
            """if\s+not\s+(?:done\s+)?(?:by\s+)?(?:you|u)\b|not\s+(?:you|u)\s*\??|if\s+not\s+u\b|report\s+(?:fraud|it|to)|helpline|customer\s+care|""" +
            """toll[\s-]?free|never\s+share|do\s+not\s+share|click\b|download\b|t&c|avl\.?\s*bal|avbl\.?\s*bal|available\s+bal(?:ance)?|bal(?:ance)?\s*:)""" +
            """[^.;]*[.;]?"""
    )

    fun forMerchant(text: String): String {
        var cleaned = text.replace(missingSpace) { it.value + " " }
        cleaned = links.replace(cleaned, " ")
        cleaned = boilerplate.replace(cleaned, " ")
        return TextNormalizer.collapseWhitespace(cleaned)
    }
}

/** Generic merchant patterns that work across banks. Institution templates can add more. */
object MerchantExtractor {
    private const val TERMINATOR =
        """(?=\s+(?:on|ref|refno|txn|via|using|avl|avbl|bal|thru|through|for|dated|is|has|was|successful|successfully|from|to|towards|with|upi|info|not|if|card|a/c|acct)\b|\s*[.,;:(]\s|\s*[.,;]?\s*$|\s*\()"""
    private const val NAME = """([A-Za-z0-9][A-Za-z0-9&@'._*\- ]{0,40}?)"""
    // "UPI/P2A/431812345670/RAMESH KUMAR/..." — the payee runs until the next separator or sentence end.
    private const val UPI_NARRATION =
        """\bupi[/\-:](?:p2[apm]|dr|cr)?/?\d{6,}[/\-]([A-Za-z][A-Za-z0-9 &.]{1,30}?)(?=\s*[/\-]|\s+(?:on|ref|not|upi|avl|bal|via|if|info)\b|\s*[,;]|\.\s|\.?\s*$)"""

    private val debitPatterns = listOf(
        pattern(UPI_NARRATION),
        pattern("""\bvpa\s+([A-Za-z0-9._\-]+@[A-Za-z]+)"""),
        // ICICI style: "debited for Rs 92.00 on 14-Nov-26; SHAIKH FEROZ CH credited."
        pattern("""[;.]\s+([A-Za-z][A-Za-z0-9&'._\- ]{1,40}?)\s+(?:has\s+been\s+|is\s+)?credited\b"""),
        // NEFT/IMPS/cheque: "favouring SUNRISE TUTORS", "beneficiary: X", "trf to X"
        pattern("""\b(?:favou?ring|beneficiary(?:\s+name)?\s*:?|trf\s+to|transfer\s+to|paid\s+to|sent\s+to)\s+(?:vpa\s+)?""" + NAME + TERMINATOR),
        pattern("""\bat\s+""" + NAME + TERMINATOR),
        pattern("""\bto\s+(?:vpa\s+)?""" + NAME + TERMINATOR),
        pattern("""\btowards\s+""" + NAME + TERMINATOR),
        pattern("""\bby\s+""" + NAME + TERMINATOR),
        pattern("""\binfo:?\s*""" + NAME + TERMINATOR)
    )
    private val creditPatterns = listOf(
        pattern(UPI_NARRATION),
        pattern("""\bfrom\s+(?:vpa\s+)?""" + NAME + TERMINATOR),
        pattern("""\bby\s+""" + NAME + TERMINATOR),
        pattern("""\binfo:?\s*""" + NAME + TERMINATOR)
    )
    private val rejectedPrefixes = listOf(
        "a/c", "ac ", "acct", "account", "your", "you", "the ", "rs", "inr", "₹", "card", "xx", "**", "bank",
        "debit", "credit", "beneficiary", "self", "upi", "imps", "neft", "rtgs", "mobile", "net banking", "atm"
    )
    private val timeLike = Regex("""^\d{1,2}:\d{2}""")
    private val maskedLike = Regex("""^(x+|\*+)\d+""")
    private val longNumber = Regex("""\d{6,}""")
    /** Words that only appear in bank boilerplate, never in a real payee name. */
    private val boilerplateWords = setOf(
        "dispute", "call", "sms", "block", "blockupi", "helpline", "customer", "care", "balance", "bal", "avl", "avbl",
        "otp", "link", "report", "ignore", "autopay", "click", "your", "you", "refno", "ref", "txn", "dear"
    )

    fun merchant(text: String, type: TransactionType, extraPatterns: List<Regex> = emptyList()): String? {
        val patterns = extraPatterns + if (type == TransactionType.INCOME || type == TransactionType.REFUND) creditPatterns + debitPatterns else debitPatterns
        for (regex in patterns) {
            for (match in regex.findAll(text)) {
                val candidate = match.groups[1]?.value?.let(::clean) ?: continue
                if (isPlausible(candidate)) return candidate
            }
        }
        return null
    }

    private fun clean(raw: String): String = raw.trim { it.isWhitespace() || it in " .,-:*'" }

    /** Whether a captured string can be a payee name (also used to spot bad names saved by older versions). */
    fun looksLikeMerchant(candidate: String): Boolean {
        val lower = candidate.lowercase()
        if (candidate.length < 2 || candidate.none { it.isLetter() }) return false
        if (rejectedPrefixes.any { lower.startsWith(it) }) return false
        if (timeLike.containsMatchIn(lower) || maskedLike.containsMatchIn(lower)) return false
        if (longNumber.containsMatchIn(candidate.replace(" ", ""))) return false
        if (TextNormalizer.tokens(candidate).any { it in boilerplateWords }) return false
        return true
    }

    private fun isPlausible(candidate: String) = looksLikeMerchant(candidate)
}
