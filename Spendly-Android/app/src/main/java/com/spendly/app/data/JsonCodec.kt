package com.spendly.app.data

import com.spendly.core.PaymentMethod
import com.spendly.core.SpendingCategory
import com.spendly.core.TransactionSource
import com.spendly.core.TransactionStatus
import com.spendly.core.TransactionType
import org.json.JSONArray
import org.json.JSONObject
import java.math.BigDecimal
import java.time.LocalDateTime

/** Serialises [AppData] to JSON. Used both for the encrypted on-device store and for user-initiated backups. */
object JsonCodec {
    private const val VERSION = 1

    fun encode(data: AppData, includeSettings: Boolean = true): String {
        val root = JSONObject()
        root.put("version", VERSION)
        root.put("transactions", JSONArray().apply { data.transactions.forEach { put(encodeTransaction(it)) } })
        root.put("accounts", JSONArray().apply {
            data.accounts.forEach {
                put(JSONObject().put("id", it.id).put("bankName", it.bankName).put("lastFour", it.lastFour)
                    .put("kind", it.kind.name).putOpt("nickname", it.nickname).put("isOwnAccount", it.isOwnAccount))
            }
        })
        root.put("budgets", JSONArray().apply {
            data.budgets.forEach {
                put(JSONObject().put("id", it.id).putOpt("category", it.category?.name).put("limit", it.limit.toPlainString())
                    .put("alertThresholds", JSONArray(it.alertThresholds)).put("lastAlertedThreshold", it.lastAlertedThreshold)
                    .putOpt("lastAlertPeriod", it.lastAlertPeriod))
            }
        })
        root.put("merchantCategories", JSONObject().apply { data.merchantCategories.forEach { (k, v) -> put(k, v.name) } })
        root.put("merchantAliases", JSONObject().apply { data.merchantAliases.forEach { (k, v) -> put(k, v) } })
        if (includeSettings) {
            val s = data.settings
            root.put("settings", JSONObject()
                .put("onboardingComplete", s.onboardingComplete).put("appLockEnabled", s.appLockEnabled)
                .put("blockScreenshots", s.blockScreenshots).put("smsSync", s.smsSync)
                .put("notifyOnAutoLog", s.notifyOnAutoLog).put("budgetAlerts", s.budgetAlerts)
                .put("theme", s.theme.name).put("lastSmsScanMillis", s.lastSmsScanMillis).put("cleanupSnapshotAt", s.cleanupSnapshotAt)
                .put("parserVersion", s.parserVersion))
        }
        return root.toString()
    }

    fun decode(json: String, fallbackSettings: AppSettings = AppSettings()): AppData {
        val root = JSONObject(json)
        val transactions = root.optJSONArray("transactions").objects().mapNotNull { runCatching { decodeTransaction(it) }.getOrNull() }
        val accounts = root.optJSONArray("accounts").objects().map {
            Account(
                id = it.getString("id"), bankName = it.getString("bankName"), lastFour = it.getString("lastFour"),
                kind = enumOr(it.optString("kind"), AccountKind.BANK_ACCOUNT), nickname = it.optStringOrNull("nickname"),
                isOwnAccount = it.optBoolean("isOwnAccount", true)
            )
        }
        val budgets = root.optJSONArray("budgets").objects().map {
            val thresholds = it.optJSONArray("alertThresholds")?.let { array -> (0 until array.length()).map(array::getInt) } ?: listOf(80, 90, 100)
            Budget(
                id = it.getString("id"), category = it.optStringOrNull("category")?.let { name -> enumOrNull<SpendingCategory>(name) },
                limit = BigDecimal(it.getString("limit")), alertThresholds = thresholds,
                lastAlertedThreshold = it.optInt("lastAlertedThreshold", 0), lastAlertPeriod = it.optStringOrNull("lastAlertPeriod")
            )
        }
        val aliases = root.optJSONObject("merchantAliases")?.let { obj ->
            obj.keys().asSequence().associateWith { key -> obj.getString(key) }
        } ?: emptyMap()
        val categories = root.optJSONObject("merchantCategories")?.let { obj ->
            obj.keys().asSequence().mapNotNull { key -> enumOrNull<SpendingCategory>(obj.getString(key))?.let { key to it } }.toMap()
        } ?: emptyMap()
        val settings = root.optJSONObject("settings")?.let { s ->
            AppSettings(
                onboardingComplete = s.optBoolean("onboardingComplete"), appLockEnabled = s.optBoolean("appLockEnabled"),
                blockScreenshots = s.optBoolean("blockScreenshots", true), smsSync = s.optBoolean("smsSync", true),
                notifyOnAutoLog = s.optBoolean("notifyOnAutoLog", true), budgetAlerts = s.optBoolean("budgetAlerts", true),
                theme = enumOr(s.optString("theme"), ThemeMode.SYSTEM), lastSmsScanMillis = s.optLong("lastSmsScanMillis"),
                cleanupSnapshotAt = s.optLong("cleanupSnapshotAt"),
                // Data saved before versioning existed counts as version 1, so it gets re-checked once.
                parserVersion = s.optInt("parserVersion", 1)
            )
        } ?: fallbackSettings
        return AppData(transactions, accounts, budgets, categories, aliases, settings)
    }

    private fun encodeTransaction(t: TransactionRecord): JSONObject = JSONObject()
        .put("id", t.id).put("amount", t.amount.toPlainString()).put("type", t.type.name).put("status", t.status.name)
        .putOpt("merchant", t.merchant).putOpt("bankName", t.bankName).putOpt("accountLastFour", t.accountLastFour)
        .putOpt("counterpartyAccountLastFour", t.counterpartyAccountLastFour).put("date", t.date.toString())
        .put("paymentMethod", t.paymentMethod.name).putOpt("referenceNumber", t.referenceNumber).put("category", t.category.name)
        .putOpt("subcategory", t.subcategory).putOpt("availableBalance", t.availableBalance?.toPlainString())
        .put("confidence", t.confidence).put("rawText", t.rawText).put("source", t.source.name).putOpt("notes", t.notes)
        .put("isReviewed", t.isReviewed).put("isPossibleDuplicate", t.isPossibleDuplicate).put("keptAsUnique", t.keptAsUnique)
        .putOpt("linkedTransactionId", t.linkedTransactionId).put("isRecurring", t.isRecurring).put("createdAt", t.createdAt)

    private fun decodeTransaction(o: JSONObject) = TransactionRecord(
        id = o.getString("id"),
        amount = BigDecimal(o.getString("amount")),
        type = enumOr(o.optString("type"), TransactionType.EXPENSE),
        status = enumOr(o.optString("status"), TransactionStatus.SUCCESSFUL),
        merchant = o.optStringOrNull("merchant"),
        bankName = o.optStringOrNull("bankName"),
        accountLastFour = o.optStringOrNull("accountLastFour"),
        counterpartyAccountLastFour = o.optStringOrNull("counterpartyAccountLastFour"),
        date = LocalDateTime.parse(o.getString("date")),
        paymentMethod = enumOr(o.optString("paymentMethod"), PaymentMethod.UNKNOWN),
        referenceNumber = o.optStringOrNull("referenceNumber"),
        category = enumOr(o.optString("category"), SpendingCategory.OTHER),
        subcategory = o.optStringOrNull("subcategory"),
        availableBalance = o.optStringOrNull("availableBalance")?.let(::BigDecimal),
        confidence = o.optDouble("confidence", 1.0),
        rawText = o.optString("rawText", ""),
        source = enumOr(o.optString("source"), TransactionSource.MANUAL),
        notes = o.optStringOrNull("notes"),
        isReviewed = o.optBoolean("isReviewed", true),
        isPossibleDuplicate = o.optBoolean("isPossibleDuplicate"),
        keptAsUnique = o.optBoolean("keptAsUnique"),
        linkedTransactionId = o.optStringOrNull("linkedTransactionId"),
        isRecurring = o.optBoolean("isRecurring"),
        createdAt = o.optLong("createdAt", System.currentTimeMillis())
    )

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    private fun JSONObject.optStringOrNull(key: String): String? = if (has(key) && !isNull(key)) getString(key) else null

    private inline fun <reified E : Enum<E>> enumOrNull(name: String?): E? = enumValues<E>().firstOrNull { it.name == name }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E = enumOrNull<E>(name) ?: default
}
