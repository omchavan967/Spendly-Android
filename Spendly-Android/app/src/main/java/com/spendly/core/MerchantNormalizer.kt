package com.spendly.core

import com.spendly.core.SpendingCategory.*

/**
 * A rule mapping raw merchant strings ("AMZN Mktp", "SWIGGY INSTAMART") to a canonical name and default category.
 * Single keywords of 4+ characters match as a word prefix ("amazon" matches "amazonin"); shorter keywords and
 * phrases must match whole words.
 */
data class MerchantRule(
    val canonicalName: String,
    val keywords: List<String>,
    val category: SpendingCategory,
    val subcategory: String? = null
) {
    fun matches(padded: String, tokens: List<String>): Boolean = keywords.any { keyword ->
        if (keyword.contains(' ') || keyword.length < 4) padded.contains(" $keyword ") else tokens.any { it.startsWith(keyword) }
    }
}

data class MerchantMatch(val name: String, val category: SpendingCategory?, val subcategory: String?, val isKnown: Boolean)

class MerchantNormalizer(rules: List<MerchantRule> = DEFAULT_RULES) {
    private val rules = rules.toMutableList()

    fun add(rule: MerchantRule) = rules.add(0, rule)

    fun normalize(raw: String): MerchantMatch {
        val cleaned = clean(raw)
        val padded = TextNormalizer.wordPadded(cleaned)
        val tokens = padded.split(' ').filter { it.isNotEmpty() }
        // Also try the version without spaces so "AMZNMKTP" / "big basket" variants match.
        val squashed = tokens.joinToString("")
        val rule = rules.firstOrNull { it.matches(padded, tokens + squashed) }
        return if (rule != null) MerchantMatch(rule.canonicalName, rule.category, rule.subcategory, true)
        else MerchantMatch(titleCase(cleaned), null, null, false)
    }

    /** Finds a known merchant mentioned anywhere in free text. */
    fun knownMerchant(text: String): MerchantMatch? {
        val padded = TextNormalizer.wordPadded(text)
        val tokens = padded.split(' ').filter { it.isNotEmpty() }
        val rule = rules.firstOrNull { it.matches(padded, tokens) } ?: return null
        return MerchantMatch(rule.canonicalName, rule.category, rule.subcategory, true)
    }

    companion object {
        /** A stable key used for remembered categories and grouping. */
        fun key(name: String): String = TextNormalizer.tokens(name).joinToString(" ")

        private val noiseWords = setOf(
            "pvt", "private", "ltd", "limited", "llp", "inc", "india", "in", "co", "com", "www",
            "upi", "pos", "ecom", "vpa", "txn", "payment", "payments", "the", "store", "online", "mktp", "marketplace",
            // Payment-channel prefixes in narrations like "ACH*INDIAN CL", "NEFT-ACME", "BIL/ONL/AIRTEL"
            "ach", "nach", "ecs", "neft", "imps", "rtgs", "mmt", "bil", "onl", "info"
        )

        fun clean(raw: String): String {
            var text = raw
            val at = text.indexOf('@')
            if (at >= 0) text = text.substring(0, at)
            val words = text.replace('_', ' ').replace('.', ' ').replace('*', ' ').replace('-', ' ').replace('/', ' ')
                .split(' ')
                .filter { it.isNotEmpty() }
                .filter { word -> word.lowercase() !in noiseWords && !(word.length >= 5 && word.all { it.isDigit() }) }
            val result = words.joinToString(" ").trim()
            return result.ifEmpty { raw.trim() }
        }

        fun titleCase(text: String): String = text.split(' ').filter { it.isNotEmpty() }.joinToString(" ") { word ->
            if (word.length <= 3 && word == word.uppercase() && word.any { it.isLetter() }) word
            else word.lowercase().replaceFirstChar { it.uppercase() }
        }

        // Order matters: more specific rules first.
        val DEFAULT_RULES = listOf(
            MerchantRule("JioMart", listOf("jiomart", "jio mart"), GROCERIES),
            MerchantRule("BigBasket", listOf("bigbasket", "big basket", "bbnow", "bb now"), GROCERIES),
            MerchantRule("Blinkit", listOf("blinkit", "grofers"), GROCERIES),
            MerchantRule("Zepto", listOf("zepto", "kiranakart"), GROCERIES),
            MerchantRule("DMart", listOf("dmart", "avenue supermarts"), GROCERIES),
            MerchantRule("Reliance Fresh", listOf("reliance fresh", "reliance smart"), GROCERIES),
            MerchantRule("More Supermarket", listOf("more supermarket", "more retail"), GROCERIES),

            MerchantRule("Swiggy", listOf("swiggy", "bundl technologies"), FOOD_DINING),
            MerchantRule("Zomato", listOf("zomato"), FOOD_DINING),
            MerchantRule("Domino's", listOf("dominos", "domino", "jubilant foodworks"), FOOD_DINING),
            MerchantRule("McDonald's", listOf("mcdonalds", "mcdonald", "hardcastle"), FOOD_DINING),
            MerchantRule("KFC", listOf("kfc"), FOOD_DINING),
            MerchantRule("Starbucks", listOf("starbucks", "tata starbucks"), FOOD_DINING),
            MerchantRule("Pizza Hut", listOf("pizza hut", "pizzahut"), FOOD_DINING),
            MerchantRule("Burger King", listOf("burger king", "burgerking"), FOOD_DINING),
            MerchantRule("Haldiram's", listOf("haldiram"), FOOD_DINING),
            MerchantRule("EatSure", listOf("eatsure"), FOOD_DINING),

            MerchantRule("Netflix", listOf("netflix"), ENTERTAINMENT, "Subscription"),
            MerchantRule("Spotify", listOf("spotify"), ENTERTAINMENT, "Subscription"),
            MerchantRule("Disney+ Hotstar", listOf("hotstar", "disney"), ENTERTAINMENT, "Subscription"),
            MerchantRule("YouTube Premium", listOf("youtube", "youtubepremium"), ENTERTAINMENT, "Subscription"),
            MerchantRule("Prime Video", listOf("prime video", "primevideo"), ENTERTAINMENT, "Subscription"),
            MerchantRule("SonyLIV", listOf("sonyliv", "sony liv"), ENTERTAINMENT, "Subscription"),
            MerchantRule("JioCinema", listOf("jiocinema", "jio cinema", "jiohotstar"), ENTERTAINMENT, "Subscription"),
            MerchantRule("BookMyShow", listOf("bookmyshow", "bigtree"), ENTERTAINMENT),
            MerchantRule("PVR INOX", listOf("pvr", "inox"), ENTERTAINMENT),
            MerchantRule("Apple", listOf("apple com bill", "apple services", "itunes", "apple"), SUBSCRIPTIONS),
            MerchantRule("Google Play", listOf("google play", "googleplay", "play store"), SUBSCRIPTIONS),
            MerchantRule("OpenAI", listOf("openai", "chatgpt"), SUBSCRIPTIONS),

            MerchantRule("Amazon", listOf("amazon", "amzn", "amazon pay", "amazonpay"), SHOPPING),
            MerchantRule("Flipkart", listOf("flipkart", "fkrt", "flipkart internet"), SHOPPING),
            MerchantRule("Myntra", listOf("myntra"), SHOPPING),
            MerchantRule("Ajio", listOf("ajio"), SHOPPING),
            MerchantRule("Meesho", listOf("meesho"), SHOPPING),
            MerchantRule("Nykaa", listOf("nykaa"), PERSONAL),
            MerchantRule("Tata CLiQ", listOf("tatacliq", "tata cliq"), SHOPPING),
            MerchantRule("Croma", listOf("croma", "infiniti retail"), SHOPPING),
            MerchantRule("Reliance Digital", listOf("reliance digital"), SHOPPING),
            MerchantRule("IKEA", listOf("ikea"), HOUSEHOLD),
            MerchantRule("Decathlon", listOf("decathlon"), SHOPPING),

            MerchantRule("Uber", listOf("uber", "uber india", "ubereats"), TRAVEL),
            MerchantRule("Ola", listOf("ola", "ola cabs", "olacabs", "ani technologies"), TRAVEL),
            MerchantRule("Rapido", listOf("rapido", "roppen"), TRAVEL),
            MerchantRule("IRCTC", listOf("irctc"), TRAVEL),
            MerchantRule("MakeMyTrip", listOf("makemytrip", "make my trip", "mmt"), TRAVEL),
            MerchantRule("Goibibo", listOf("goibibo"), TRAVEL),
            MerchantRule("IndiGo", listOf("indigo", "interglobe"), TRAVEL),
            MerchantRule("Air India", listOf("air india", "airindia"), TRAVEL),
            MerchantRule("redBus", listOf("redbus"), TRAVEL),
            MerchantRule("Metro", listOf("metro rail", "dmrc", "bmrcl", "mmrcl"), TRAVEL),
            MerchantRule("FASTag", listOf("fastag", "netc"), TRAVEL),

            MerchantRule("Indian Oil", listOf("indian oil", "iocl", "indianoil"), FUEL),
            MerchantRule("HP Petrol", listOf("hpcl", "hindustan petroleum"), FUEL),
            MerchantRule("Bharat Petroleum", listOf("bpcl", "bharat petroleum"), FUEL),
            MerchantRule("Shell", listOf("shell"), FUEL),
            MerchantRule("Petrol Pump", listOf("petrol", "fuel", "filling station", "petroleum"), FUEL),

            MerchantRule("Airtel", listOf("airtel", "bharti airtel"), BILLS_UTILITIES),
            MerchantRule("Jio", listOf("jio", "reliance jio"), BILLS_UTILITIES),
            MerchantRule("Vi", listOf("vodafone", "vi", "vodafone idea"), BILLS_UTILITIES),
            MerchantRule("BSNL", listOf("bsnl"), BILLS_UTILITIES),
            MerchantRule("Tata Power", listOf("tata power", "tatapower"), BILLS_UTILITIES),
            MerchantRule("Adani Electricity", listOf("adani electricity", "adani energy"), BILLS_UTILITIES),
            MerchantRule("BESCOM", listOf("bescom"), BILLS_UTILITIES),
            MerchantRule("MSEDCL", listOf("msedcl", "mahadiscom"), BILLS_UTILITIES),
            MerchantRule("Electricity Bill", listOf("electricity", "power bill"), BILLS_UTILITIES),
            MerchantRule("ACT Fibernet", listOf("act fibernet", "atria convergence"), BILLS_UTILITIES),
            MerchantRule("Tata Play", listOf("tata play", "tataplay", "tata sky"), BILLS_UTILITIES),

            MerchantRule("Apollo", listOf("apollo"), HEALTHCARE),
            MerchantRule("PharmEasy", listOf("pharmeasy"), HEALTHCARE),
            MerchantRule("Tata 1mg", listOf("1mg", "tata 1mg"), HEALTHCARE),
            MerchantRule("Practo", listOf("practo"), HEALTHCARE),
            MerchantRule("Pharmacy", listOf("pharmacy", "medical", "chemist", "hospital", "clinic"), HEALTHCARE),

            MerchantRule("BYJU'S", listOf("byju", "byjus"), EDUCATION),
            MerchantRule("Udemy", listOf("udemy"), EDUCATION),
            MerchantRule("Coursera", listOf("coursera"), EDUCATION),
            MerchantRule("Unacademy", listOf("unacademy"), EDUCATION),

            MerchantRule("NoBroker", listOf("nobroker"), RENT),
            MerchantRule("Rent", listOf("rent", "house rent"), RENT),
            MerchantRule("Bajaj Finserv", listOf("bajaj finserv", "bajaj finance"), EMI_LOANS),
            MerchantRule("LIC", listOf("lic", "life insurance corporation"), INSURANCE),
            MerchantRule("HDFC Life", listOf("hdfc life", "hdfclife"), INSURANCE),
            MerchantRule("ICICI Lombard", listOf("icici lombard"), INSURANCE),
            MerchantRule("Star Health", listOf("star health"), INSURANCE),
            MerchantRule("Zerodha", listOf("zerodha"), INVESTMENTS),
            MerchantRule("Groww", listOf("groww", "nextbillion"), INVESTMENTS),
            MerchantRule("Upstox", listOf("upstox"), INVESTMENTS),
            MerchantRule("Kuvera", listOf("kuvera"), INVESTMENTS),
            MerchantRule("Mutual Fund", listOf("mutual fund", "bse star mf", "nse mfss"), INVESTMENTS)
        )
    }
}

/**
 * Rule-based categorisation. Priority: remembered user choice → transaction type → known merchant → keywords → Other.
 */
class CategoryClassifier(private val keywordRules: List<Pair<List<String>, SpendingCategory>> = DEFAULT_KEYWORD_RULES) {

    fun categorize(
        type: TransactionType,
        merchant: MerchantMatch?,
        text: String,
        userOverrides: Map<String, SpendingCategory> = emptyMap()
    ): Pair<SpendingCategory, String?> {
        matchRule(userOverrides, merchant?.name, text, type)?.let { return it to merchant?.subcategory }
        val padded = TextNormalizer.wordPadded(text)
        fun has(words: List<String>) = words.any { padded.contains(" $it ") }

        when (type) {
            TransactionType.INCOME -> return when {
                has(listOf("salary", "sal", "payroll")) -> SALARY to null
                has(listOf("interest", "int pd", "int credited")) -> INTEREST to null
                has(listOf("cashback")) -> OTHER_INCOME to "Cashback"
                has(listOf("cash deposit", "cash deposited", "cdm")) -> OTHER_INCOME to "Cash Deposit"
                else -> OTHER_INCOME to null
            }
            TransactionType.REFUND -> return REFUNDS to null
            TransactionType.TRANSFER -> return TRANSFERS to null
            TransactionType.CASH_WITHDRAWAL -> return SpendingCategory.CASH_WITHDRAWAL to null
            TransactionType.CREDIT_CARD_PAYMENT -> return TRANSFERS to "Credit Card Bill"
            TransactionType.EXPENSE, TransactionType.UNKNOWN -> Unit
        }

        merchant?.category?.let { return it to merchant.subcategory }
        keywordRules.firstOrNull { has(it.first) }?.let { return it.second to null }
        return OTHER to null
    }

    companion object {
        /** Keywords shorter than this are too generic to be rules (e.g. "to", "rs"). */
        const val MIN_KEYWORD_LENGTH = 3

        /** Turns user input ("Swiggy Instamart", "rahul@okicici") into the stored keyword form. */
        fun normalizeKeyword(text: String): String = MerchantNormalizer.key(text)

        /**
         * Whether a category the user chose may be applied to a transaction of this type. Spending categories apply
         * to payments, income categories to money received. Refunds, ATM withdrawals and own-account transfers
         * keep their automatic category.
         */
        fun ruleApplies(type: TransactionType, category: SpendingCategory): Boolean = when (type) {
            TransactionType.EXPENSE, TransactionType.UNKNOWN -> !category.isIncomeCategory
            TransactionType.INCOME -> category.isIncomeCategory || category == TRANSFERS
            else -> false
        }

        /**
         * The user's keyword rules: keyword (normalised) → category. A rule matches when its keyword is the merchant,
         * or appears as whole words in the merchant name or the message text. The longest matching keyword wins,
         * so "swiggy instamart" beats "swiggy".
         */
        fun matchRule(rules: Map<String, SpendingCategory>, merchant: String?, text: String, type: TransactionType): SpendingCategory? {
            if (rules.isEmpty()) return null
            val padded = TextNormalizer.wordPadded((merchant ?: "") + " " + text)
            return rules.entries
                .filter { (keyword, category) -> keyword.length >= MIN_KEYWORD_LENGTH && ruleApplies(type, category) && padded.contains(" $keyword ") }
                .maxByOrNull { it.key.length }
                ?.value
        }

        val DEFAULT_KEYWORD_RULES: List<Pair<List<String>, SpendingCategory>> = listOf(
            listOf("emi", "loan", "equated monthly") to EMI_LOANS,
            listOf("insurance", "premium", "policy") to INSURANCE,
            listOf("sip", "mutual fund", "mf", "stocks", "demat") to INVESTMENTS,
            listOf("electricity", "electricity bill", "water bill", "gas bill", "broadband", "postpaid", "prepaid", "recharge", "dth", "bill payment", "bill") to BILLS_UTILITIES,
            listOf("rent", "house rent") to RENT,
            listOf("petrol", "diesel", "fuel") to FUEL,
            listOf("restaurant", "cafe", "food", "dining", "hotel") to FOOD_DINING,
            listOf("grocery", "groceries", "supermarket", "mart", "kirana") to GROCERIES,
            listOf("cab", "taxi", "flight", "airline", "railway", "bus", "toll", "parking") to TRAVEL,
            listOf("hospital", "pharmacy", "medical", "clinic", "diagnostic") to HEALTHCARE,
            listOf("school", "college", "tuition", "fees", "course") to EDUCATION,
            listOf("subscription", "renewal", "membership") to SUBSCRIPTIONS,
            listOf("movie", "cinema", "concert", "gaming") to ENTERTAINMENT,
            listOf("salon", "spa", "gym", "fitness") to PERSONAL
        )
    }
}
