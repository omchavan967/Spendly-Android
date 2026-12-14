package com.spendly.app.data

import android.content.Context
import android.util.Log
import com.spendly.app.notifications.Notifier
import com.spendly.app.sms.SmsMessage
import com.spendly.core.ParsedTransaction
import com.spendly.core.SpendingCategory
import com.spendly.core.TransactionSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

data class ImportSummary(val added: Int = 0, val duplicates: Int = 0, val ignored: Int = 0, val needsReview: Int = 0, val scanned: Int = 0) {
    operator fun plus(outcome: SaveOutcome): ImportSummary = when (outcome) {
        is SaveOutcome.Inserted -> copy(added = added + 1, needsReview = needsReview + if (outcome.record.needsReview) 1 else 0)
        is SaveOutcome.UpdatedExisting -> copy(added = added)
        is SaveOutcome.SkippedDuplicate -> copy(duplicates = duplicates + 1)
        is SaveOutcome.Ignored -> copy(ignored = ignored + 1)
    }
}

/**
 * The single source of truth. Holds [AppData] in memory, applies [Ledger] rules under a lock and writes every change
 * to the encrypted on-device file. Nothing is ever sent anywhere: the app has no internet permission.
 */
class SpendlyRepository private constructor(private val context: Context) {
    private val store = EncryptedStore(context)
    /** Encrypted copy of the ledger taken right before duplicates are removed, so a cleanup can be undone. */
    private val snapshotStore = EncryptedStore(context, SNAPSHOT_FILE)
    private val mutex = Mutex()

    /** Set when the stored file could not be decrypted; the unreadable file is kept aside, never overwritten. */
    var storageWarning: String? = null
        private set

    /** One-time message after an update re-checked saved SMS (shown once in the app). */
    var upgradeMessage: String? = null
        private set

    private val state = MutableStateFlow(upgrade(load()))
    val data: StateFlow<AppData> = state.asStateFlow()

    /** After an app update with a better parser, fix transactions that older versions saved wrongly. */
    private fun upgrade(data: AppData): AppData {
        if (data.settings.parserVersion >= Ledger.PARSER_VERSION) return data
        val result = Ledger.reprocess(data)
        // One-time scan of the whole ledger for duplicates saved by earlier versions.
        val dedupe = Duplicates.cleanup(result.data)
        var snapshotAt = data.settings.cleanupSnapshotAt
        if (dedupe.removed.isNotEmpty() || result.removed > 0) {
            try {
                snapshotStore.write(JsonCodec.encode(data))
                snapshotAt = System.currentTimeMillis()
            } catch (error: Exception) {
                Log.e(TAG, "Could not back up before cleanup; leaving data unchanged", error)
                return data
            }
        }
        val upgraded = Ledger.refreshRecurringFlags(dedupe.data)
            .let { it.copy(settings = it.settings.copy(parserVersion = Ledger.PARSER_VERSION, cleanupSnapshotAt = snapshotAt)) }
        try {
            store.write(JsonCodec.encode(upgraded))
        } catch (error: Exception) {
            Log.e(TAG, "Could not save upgraded data", error)
            return data
        }
        val parts = buildList {
            if (result.removed > 0) add("removed ${result.removed} bill reminder${if (result.removed == 1) "" else "s"} or alert${if (result.removed == 1) "" else "s"} that weren't real payments")
            if (result.renamed > 0) add("fixed ${result.renamed} payee name${if (result.renamed == 1) "" else "s"}")
            if (dedupe.removed.isNotEmpty()) add("removed ${dedupe.removed.size} duplicate${if (dedupe.removed.size == 1) "" else "s"}")
            if (dedupe.flagged > 0) add("marked ${dedupe.flagged} possible duplicate${if (dedupe.flagged == 1) "" else "s"} for review")
        }
        if (parts.isNotEmpty()) {
            upgradeMessage = "Spendly re-checked your transactions: " + parts.joinToString(", ") + "." +
                if (snapshotAt != data.settings.cleanupSnapshotAt) " You can undo this in Settings." else ""
        }
        return upgraded
    }

    private fun load(): AppData = try {
        store.read()?.let { JsonCodec.decode(it) } ?: AppData()
    } catch (error: Exception) {
        Log.e(TAG, "Could not read stored data", error)
        val vault = File(context.noBackupFilesDir, "spendly.vault")
        if (vault.exists()) vault.renameTo(File(context.noBackupFilesDir, "spendly.vault.unreadable-${System.currentTimeMillis()}"))
        storageWarning = "Your previous data could not be decrypted (for example after a device security reset). It was set aside and a fresh, empty ledger was started."
        AppData()
    }

    /** Applies a change off the main thread, then encrypts and writes the whole ledger. */
    private suspend fun <T> mutate(touchesTransactions: Boolean = true, block: (AppData) -> Pair<AppData, T>): T = mutex.withLock {
        withContext(Dispatchers.Default) {
            val before = state.value
            val (changed, result) = block(before)
            if (changed == before) return@withContext result
            var after = changed
            var alerts = emptyList<BudgetAlerts.Alert>()
            if (touchesTransactions) {
                after = Ledger.refreshRecurringFlags(after)
                val evaluated = BudgetAlerts.evaluate(after, LocalDate.now())
                after = evaluated.first
                alerts = evaluated.second
            }
            val json = JsonCodec.encode(after)
            withContext(Dispatchers.IO) { store.write(json) }
            state.value = after
            alerts.forEach { Notifier.budgetAlert(context, it) }
            result
        }
    }

    // region transactions

    suspend fun ingestText(text: String, source: TransactionSource, strict: Boolean): SaveOutcome = mutate { data ->
        val result = Ledger.ingest(data, text, null, source, strict)
        result.data to result.outcome
    }

    /** Parses SMS messages in one pass (one disk write), e.g. an inbox scan or a newly received message. */
    suspend fun ingestSms(messages: List<SmsMessage>, markScanTime: Long? = null): Pair<ImportSummary, List<TransactionRecord>> = mutate { start ->
        var data = start
        var summary = ImportSummary(scanned = messages.size)
        val inserted = mutableListOf<TransactionRecord>()
        for (message in messages) {
            val time = LocalDateTime.ofInstant(Instant.ofEpochMilli(message.timestamp), ZoneId.systemDefault())
            val result = Ledger.ingest(data, message.body, message.address, TransactionSource.SMS, strict = true, messageTime = time)
            data = result.data
            summary += result.outcome
            (result.outcome as? SaveOutcome.Inserted)?.let { inserted += it.record }
        }
        if (markScanTime != null) data = data.copy(settings = data.settings.copy(lastSmsScanMillis = markScanTime))
        data to (summary to inserted.toList())
    }

    suspend fun save(parsed: ParsedTransaction, source: TransactionSource, reviewed: Boolean, allowDuplicate: Boolean = false): SaveOutcome = mutate { data ->
        val result = Ledger.save(data, parsed, source, reviewed, allowDuplicate)
        result.data to result.outcome
    }

    suspend fun saveAll(items: List<ParsedTransaction>, source: TransactionSource): ImportSummary = mutate { start ->
        var data = start
        var summary = ImportSummary(scanned = items.size)
        for (item in items) {
            val result = Ledger.save(data, item, source, reviewed = false)
            data = result.data
            summary += result.outcome
        }
        data to summary
    }

    suspend fun update(record: TransactionRecord) = mutate { Ledger.update(it, record) to Unit }

    suspend fun applyEdit(record: TransactionRecord, renameFrom: String?, ruleKeyword: String?) =
        mutate { Ledger.applyEdit(it, record, renameFrom, ruleKeyword) to Unit }

    suspend fun removeAlias(key: String) = mutate(false) { Ledger.removeAlias(it, key) to Unit }

    suspend fun delete(id: String) = mutate { Ledger.delete(it, id) to Unit }

    suspend fun markReviewed(id: String) = mutate { data ->
        val record = data.transaction(id) ?: return@mutate data to Unit
        // Reviewing a possible duplicate and keeping it means "these are separate payments" — remember that.
        Ledger.update(data, record.copy(isReviewed = true, isPossibleDuplicate = false, keptAsUnique = record.keptAsUnique || record.isPossibleDuplicate)) to Unit
    }

    // region duplicate cleanup

    /** What a cleanup would do right now, without changing anything. */
    fun previewDuplicateCleanup(): Duplicates.CleanupResult = Duplicates.cleanup(state.value)

    /** Removes confirmed duplicates from the stored ledger (after an encrypted backup) and flags uncertain ones. */
    suspend fun cleanupDuplicates(): Duplicates.CleanupResult = mutate { data ->
        val result = Duplicates.cleanup(data)
        if (!result.changed) return@mutate data to result
        var cleaned = result.data
        if (result.removed.isNotEmpty()) {
            snapshotStore.write(JsonCodec.encode(data))
            cleaned = cleaned.copy(settings = cleaned.settings.copy(cleanupSnapshotAt = System.currentTimeMillis()))
        }
        cleaned to result
    }

    /**
     * Puts back the ledger saved before the last cleanup. Transactions recorded since then are kept,
     * and settings stay as they are now. Returns the number of transactions restored, or null if no backup exists.
     */
    suspend fun undoDuplicateCleanup(): Int? = mutate { data ->
        val json = snapshotStore.read() ?: return@mutate data to null
        val before = JsonCodec.decode(json)
        val takenAt = data.settings.cleanupSnapshotAt
        val beforeIds = before.transactions.map { it.id }.toSet()
        val since = data.transactions.filter { it.id !in beforeIds && it.createdAt > takenAt }
        val restored = before.copy(
            transactions = before.transactions + since,
            settings = data.settings.copy(cleanupSnapshotAt = 0)
        )
        snapshotStore.delete()
        restored to (before.transactions.size - data.transactions.count { it.id in beforeIds })
    }

    // endregion

    suspend fun changeCategory(id: String, category: SpendingCategory, keyword: String?, applyToExisting: Boolean) =
        mutate { Ledger.changeCategory(it, id, category, keyword, applyToExisting) to Unit }

    suspend fun addRule(keyword: String, category: SpendingCategory, applyToExisting: Boolean) =
        mutate { Ledger.addRule(it, keyword, category, applyToExisting) to Unit }

    suspend fun removeRule(keyword: String) = mutate(false) { Ledger.removeRule(it, keyword) to Unit }

    // endregion

    // region budgets, accounts, settings

    suspend fun upsertBudget(budget: Budget) = mutate { data ->
        val others = data.budgets.filterNot { it.id == budget.id || (it.category == budget.category) }
        data.copy(budgets = others + budget) to Unit
    }

    suspend fun deleteBudget(id: String) = mutate(false) { it.copy(budgets = it.budgets.filterNot { b -> b.id == id }) to Unit }

    suspend fun upsertAccount(account: Account) = mutate(false) { data ->
        val exists = data.accounts.any { it.id == account.id }
        data.copy(accounts = if (exists) data.accounts.map { if (it.id == account.id) account else it } else data.accounts + account) to Unit
    }

    suspend fun deleteAccount(id: String) = mutate(false) { it.copy(accounts = it.accounts.filterNot { a -> a.id == id }) to Unit }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) = mutate(false) { it.copy(settings = transform(it.settings)) to Unit }

    // endregion

    // region backup & reset

    fun exportJson(): String = JsonCodec.encode(state.value, includeSettings = false)

    /** Restores a backup file. Existing transactions are kept; restored ones are de-duplicated by id. */
    suspend fun restoreBackup(json: String): Int = mutate { data ->
        val backup = JsonCodec.decode(json)
        val existingIds = data.transactions.map { it.id }.toSet()
        // A backup can contain the same payment under a different id: run it through the duplicate rules too.
        val newOnes = mutableListOf<TransactionRecord>()
        for (candidate in backup.transactions.filter { it.id !in existingIds }) {
            when (Duplicates.classify(candidate, data.transactions + newOnes)) {
                is Duplicates.Match.Confirmed -> Unit
                is Duplicates.Match.Possible -> newOnes += candidate.copy(isPossibleDuplicate = !candidate.keptAsUnique, isReviewed = candidate.keptAsUnique)
                Duplicates.Match.Unique -> newOnes += candidate
            }
        }
        val accounts = data.accounts + backup.accounts.filter { b -> data.accounts.none { it.lastFour == b.lastFour && it.bankName == b.bankName } }
        val budgets = data.budgets + backup.budgets.filter { b -> data.budgets.none { it.category == b.category } }
        data.copy(
            transactions = data.transactions + newOnes,
            accounts = accounts,
            budgets = budgets,
            merchantCategories = backup.merchantCategories + data.merchantCategories,
            merchantAliases = backup.merchantAliases + data.merchantAliases
        ) to newOnes.size
    }

    suspend fun deleteAllData() = mutate(false) { data ->
        AppData(settings = data.settings.copy(lastSmsScanMillis = 0)) to Unit
    }

    suspend fun loadSampleData() = mutate { data ->
        var result = data
        for ((text, time) in SampleData.messages(LocalDateTime.now())) {
            result = Ledger.ingest(result, text, null, TransactionSource.SAMPLE, strict = true, messageTime = time).data
        }
        if (result.budgets.isEmpty()) {
            result = result.copy(
                budgets = listOf(
                    Budget(limit = BigDecimal("40000")),
                    Budget(category = SpendingCategory.FOOD_DINING, limit = BigDecimal("6000")),
                    Budget(category = SpendingCategory.SHOPPING, limit = BigDecimal("8000"))
                )
            )
        }
        result to Unit
    }

    // endregion

    companion object {
        private const val TAG = "SpendlyRepository"
        private const val SNAPSHOT_FILE = "spendly-before-cleanup.vault"

        @Volatile private var instance: SpendlyRepository? = null

        fun get(context: Context): SpendlyRepository = instance ?: synchronized(this) {
            instance ?: SpendlyRepository(context.applicationContext).also { instance = it }
        }
    }
}

/** Decides which budget thresholds were newly crossed this month. Pure, so it is unit-tested. */
object BudgetAlerts {
    data class Alert(val budget: Budget, val threshold: Int, val spent: BigDecimal)

    fun evaluate(data: AppData, today: LocalDate): Pair<AppData, List<Alert>> {
        if (!data.settings.budgetAlerts || data.budgets.isEmpty()) return data to emptyList()
        val month = YearMonth.from(today)
        val period = month.toString()
        val analytics = SpendingAnalytics(data.transactions)
        val alerts = mutableListOf<Alert>()
        val budgets = data.budgets.map { budget ->
            if (budget.limit.signum() <= 0) return@map budget
            val spent = analytics.spent(month, budget.category)
            val percent = spent.toDouble() / budget.limit.toDouble() * 100
            val last = if (budget.lastAlertPeriod == period) budget.lastAlertedThreshold else 0
            val crossed = budget.alertThresholds.filter { it <= percent && it > last }.maxOrNull()
            if (crossed != null) {
                alerts += Alert(budget, crossed, spent)
                budget.copy(lastAlertedThreshold = crossed, lastAlertPeriod = period)
            } else budget
        }
        return (if (alerts.isEmpty()) data else data.copy(budgets = budgets)) to alerts
    }
}
