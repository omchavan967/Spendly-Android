package com.spendly.app

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spendly.app.data.Account
import com.spendly.app.data.AppData
import com.spendly.app.data.AppSettings
import com.spendly.app.data.Budget
import com.spendly.app.data.Exporter
import com.spendly.app.data.ImportSummary
import com.spendly.app.data.Ledger
import com.spendly.app.data.SaveOutcome
import com.spendly.app.data.SpendlyRepository
import com.spendly.app.data.TransactionRecord
import com.spendly.app.sms.SmsReader
import com.spendly.app.sms.SmsSync
import com.spendly.core.CsvColumnMapping
import com.spendly.core.CsvImporter
import com.spendly.core.ParseOutcome
import com.spendly.core.ParsedTransaction
import com.spendly.core.SpendingCategory
import com.spendly.core.TransactionSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed class ScanState {
    data object Idle : ScanState()
    data object Scanning : ScanState()
    data class Done(val summary: ImportSummary) : ScanState()
    data class Failed(val message: String) : ScanState()
}

/** A CSV file loaded and waiting for the user to confirm its column mapping. */
data class CsvDraft(val fileName: String, val rows: List<List<String>>, val mapping: CsvColumnMapping)

class MainViewModel(private val app: Application) : AndroidViewModel(app) {
    val repository = SpendlyRepository.get(app)
    val data: StateFlow<AppData> = repository.data

    private val _scan = MutableStateFlow<ScanState>(ScanState.Idle)
    val scan: StateFlow<ScanState> = _scan.asStateFlow()

    private val _csv = MutableStateFlow<CsvDraft?>(null)
    val csv: StateFlow<CsvDraft?> = _csv.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val storageWarning: String? get() = repository.storageWarning
    val upgradeMessage: String? get() = repository.upgradeMessage

    fun toast(text: String) { _messages.tryEmit(text) }

    // region SMS

    fun scanInbox(sinceMillis: Long) {
        if (_scan.value == ScanState.Scanning) return
        viewModelScope.launch {
            _scan.value = ScanState.Scanning
            try {
                val now = System.currentTimeMillis()
                val messages = withContext(Dispatchers.IO) { SmsReader.readInbox(app, sinceMillis) }
                val (summary, _) = repository.ingestSms(messages, markScanTime = now)
                _scan.value = ScanState.Done(summary)
            } catch (error: SecurityException) {
                _scan.value = ScanState.Failed("SMS permission is needed to scan your inbox.")
            } catch (error: Exception) {
                _scan.value = ScanState.Failed(error.message ?: "Scanning failed.")
            }
        }
    }

    /** Catches up on bank SMS received since the last sync. */
    fun syncNow() {
        if (_scan.value == ScanState.Scanning) return
        viewModelScope.launch {
            _scan.value = ScanState.Scanning
            _scan.value = try {
                val result = SmsSync.catchUp(app)
                if (result == null) ScanState.Failed("Allow SMS access and turn on real-time sync first.") else ScanState.Done(result.first)
            } catch (error: Exception) {
                ScanState.Failed(error.message ?: "Sync failed.")
            }
        }
    }

    fun resetScan() { _scan.value = ScanState.Idle }

    // endregion

    // region transactions

    fun preview(text: String): ParseOutcome = Ledger.makeParser(data.value, strict = false).analyze(text)

    fun saveParsed(parsed: ParsedTransaction, source: TransactionSource, onDone: (SaveOutcome) -> Unit = {}) = viewModelScope.launch {
        val outcome = repository.save(parsed, source, reviewed = true)
        when (outcome) {
            is SaveOutcome.Inserted -> toast("Saved ${outcome.record.displayName}")
            is SaveOutcome.SkippedDuplicate -> toast("Already recorded — skipped as a duplicate")
            is SaveOutcome.UpdatedExisting -> toast("Updated the original transaction")
            is SaveOutcome.Ignored -> toast("Not a transaction")
        }
        onDone(outcome)
    }

    fun addManual(parsed: ParsedTransaction, notes: String?) = viewModelScope.launch {
        // Manual entries go through the same duplicate rules, so a payment already logged from SMS isn't added twice.
        when (val outcome = repository.save(parsed, TransactionSource.MANUAL, reviewed = true)) {
            is SaveOutcome.Inserted -> {
                if (!notes.isNullOrBlank()) repository.update(outcome.record.copy(notes = notes))
                toast(if (outcome.record.isPossibleDuplicate) "Added — it looks similar to another transaction, so it's marked for review" else "Transaction added")
            }
            is SaveOutcome.SkippedDuplicate -> toast("Already recorded — this payment is in your transactions")
            else -> toast("Transaction added")
        }
    }

    fun update(record: TransactionRecord) = viewModelScope.launch { repository.update(record.copy(isReviewed = true)) }

    /** Saves an edit; optionally renames the merchant everywhere and/or makes the category a keyword rule. */
    fun saveEdit(record: TransactionRecord, renameFrom: String?, ruleKeyword: String?) = viewModelScope.launch {
        repository.applyEdit(record.copy(isReviewed = true), renameFrom, ruleKeyword)
        val notes = buildList {
            if (renameFrom != null && record.merchant != null) add("\"$renameFrom\" is now \"${record.merchant}\" everywhere")
            if (ruleKeyword != null) add("\"$ruleKeyword\" payments go to ${record.category.displayName}")
        }
        toast(if (notes.isEmpty()) "Saved" else notes.joinToString(" · "))
    }

    fun removeAlias(key: String) = viewModelScope.launch { repository.removeAlias(key) }
    fun delete(id: String) = viewModelScope.launch { repository.delete(id); toast("Transaction deleted") }
    fun markReviewed(id: String) = viewModelScope.launch { repository.markReviewed(id) }
    fun confirmAll(ids: List<String>) = viewModelScope.launch { ids.forEach { repository.markReviewed(it) } }
    fun changeCategory(id: String, category: SpendingCategory, keyword: String?, applyToExisting: Boolean) = viewModelScope.launch {
        repository.changeCategory(id, category, keyword, applyToExisting)
        if (keyword != null) toast("Payments matching \"${keyword.trim()}\" will always go to ${category.displayName}")
    }

    fun addRule(keyword: String, category: SpendingCategory, applyToExisting: Boolean) = viewModelScope.launch {
        repository.addRule(keyword, category, applyToExisting)
        toast("Payments matching \"${keyword.trim()}\" will always go to ${category.displayName}")
    }

    fun removeRule(keyword: String) = viewModelScope.launch { repository.removeRule(keyword) }

    // endregion

    // region CSV import

    fun loadCsv(uri: Uri, fileName: String) = viewModelScope.launch {
        try {
            val text = withContext(Dispatchers.IO) {
                app.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
            }
            val rows = CsvImporter.parseRows(text)
            if (rows.isEmpty()) toast("That file has no rows") else _csv.value = CsvDraft(fileName, rows, CsvImporter.detectMapping(rows))
        } catch (error: Exception) {
            toast("Could not read the file: ${error.message}")
        }
    }

    fun updateCsvMapping(mapping: CsvColumnMapping) { _csv.value = _csv.value?.copy(mapping = mapping) }
    fun cancelCsv() { _csv.value = null }

    fun importCsv(onDone: (ImportSummary) -> Unit) = viewModelScope.launch {
        val draft = _csv.value ?: return@launch
        try {
            val parsed = withContext(Dispatchers.Default) { CsvImporter(Ledger.makeParser(data.value)).transactions(draft.rows, draft.mapping) }
            val summary = repository.saveAll(parsed, TransactionSource.CSV)
            _csv.value = null
            onDone(summary)
        } catch (error: Exception) {
            toast(error.message ?: "Import failed")
        }
    }

    // endregion

    // region budgets, accounts, settings, data

    fun saveBudget(budget: Budget) = viewModelScope.launch { repository.upsertBudget(budget) }
    fun deleteBudget(id: String) = viewModelScope.launch { repository.deleteBudget(id) }
    fun saveAccount(account: Account) = viewModelScope.launch { repository.upsertAccount(account) }
    fun deleteAccount(id: String) = viewModelScope.launch { repository.deleteAccount(id) }
    fun updateSettings(transform: (AppSettings) -> AppSettings) = viewModelScope.launch { repository.updateSettings(transform) }

    fun exportCsv(uri: Uri) = writeTo(uri) { Exporter.csv(data.value.transactions) }
    fun exportBackup(uri: Uri) = writeTo(uri) { repository.exportJson() }

    private fun writeTo(uri: Uri, content: () -> String) = viewModelScope.launch {
        try {
            val text = withContext(Dispatchers.Default) { content() }
            withContext(Dispatchers.IO) {
                app.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    ?: error("Could not open the file")
            }
            toast("Exported")
        } catch (error: Exception) {
            toast("Export failed: ${error.message}")
        }
    }

    fun restoreBackup(uri: Uri) = viewModelScope.launch {
        try {
            val text = withContext(Dispatchers.IO) { app.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "" }
            val added = repository.restoreBackup(text)
            toast("Restored $added transactions")
        } catch (error: Exception) {
            toast("That file is not a Spendly backup")
        }
    }

    /** Counts only; nothing is changed. */
    fun previewDuplicates(): com.spendly.app.data.Duplicates.CleanupResult = repository.previewDuplicateCleanup()

    fun cleanupDuplicates() = viewModelScope.launch {
        val result = repository.cleanupDuplicates()
        toast(
            when {
                result.removed.isNotEmpty() -> "Removed ${result.removed.size} duplicate${if (result.removed.size == 1) "" else "s"}" +
                    (if (result.flagged > 0) " · ${result.flagged} marked for review" else "") + ". Backup saved."
                result.flagged > 0 -> "${result.flagged} possible duplicate${if (result.flagged == 1) "" else "s"} marked for review"
                else -> "No duplicates found"
            }
        )
    }

    fun undoDuplicateCleanup() = viewModelScope.launch {
        val restored = repository.undoDuplicateCleanup()
        toast(if (restored == null) "No cleanup backup to restore" else "Restored $restored transaction${if (restored == 1) "" else "s"} from before the cleanup")
    }

    fun deleteAll() = viewModelScope.launch { repository.deleteAllData(); toast("All data deleted") }
    fun loadSampleData() = viewModelScope.launch { repository.loadSampleData(); toast("Sample data added") }

    // endregion
}
