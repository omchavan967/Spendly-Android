@file:OptIn(ExperimentalMaterial3Api::class)

package com.spendly.app.ui.screens

import android.Manifest
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.spendly.app.MainViewModel
import com.spendly.app.ScanState
import com.spendly.app.data.AppData
import com.spendly.app.data.ImportSummary
import com.spendly.app.sms.SmsReader
import com.spendly.app.ui.Routes
import com.spendly.app.ui.ScreenScaffold
import com.spendly.app.ui.components.Footnote
import com.spendly.app.ui.components.Group
import com.spendly.app.ui.components.GroupDivider
import com.spendly.app.ui.components.InfoRow
import com.spendly.app.ui.components.ListRow
import com.spendly.app.ui.components.Section
import com.spendly.app.ui.formatDateTime
import com.spendly.app.ui.formatMoney
import com.spendly.app.ui.theme.Spacing
import com.spendly.core.CsvColumnRole
import com.spendly.core.ParseOutcome
import com.spendly.core.TransactionSource
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

enum class ScanRange(val label: String, val months: Long?) {
    NEW("Since last sync", null), ONE("1 month", 1), THREE("3 months", 3), SIX("6 months", 6), YEAR("12 months", 12)
}

fun summaryText(summary: ImportSummary): String = buildString {
    append("Added ${summary.added}")
    if (summary.duplicates > 0) append(" · ${summary.duplicates} already recorded")
    if (summary.needsReview > 0) append(" · ${summary.needsReview} to review")
}

@Composable
fun ImportScreen(vm: MainViewModel, nav: NavHostController) {
    val data by vm.data.collectAsState()
    val scan by vm.scan.collectAsState()
    val context = LocalContext.current
    var hasRead by remember { mutableStateOf(SmsReader.hasReadPermission(context)) }
    var hasReceive by remember { mutableStateOf(SmsReader.hasReceivePermission(context)) }
    var pendingScanSince by remember { mutableStateOf<Long?>(null) }

    val smsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        hasRead = result[Manifest.permission.READ_SMS] == true
        hasReceive = result[Manifest.permission.RECEIVE_SMS] == true
        if (hasReceive) vm.updateSettings { it.copy(smsSync = true) }
        if (hasRead) pendingScanSince?.let(vm::scanInbox)
        else vm.toast("Without SMS access you can still paste messages or import a CSV.")
        pendingScanSince = null
    }
    val csvPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            } ?: "statement.csv"
            vm.loadCsv(uri, name)
            nav.navigate(Routes.CSV)
        }
    }
    val askSms: (Long?) -> Unit = { since ->
        pendingScanSince = since
        smsPermission.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS))
    }

    ImportContent(
        data = data,
        scan = scan,
        hasRead = hasRead,
        hasReceive = hasReceive,
        onBack = { nav.popBackStack() },
        onToggleSync = { on ->
            if (!on) vm.updateSettings { it.copy(smsSync = false) }
            else if (hasRead && hasReceive) vm.updateSettings { it.copy(smsSync = true) }
            else askSms(null)
        },
        onSyncNow = vm::syncNow,
        onScan = { since -> if (hasRead) vm.scanInbox(since) else askSms(since) },
        onReview = { nav.navigate(Routes.REVIEW) },
        onOpenAppInfo = {
            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
        },
        preview = vm::preview,
        onSavePasted = { parsed, done -> vm.saveParsed(parsed, TransactionSource.PASTED_MESSAGE) { done() } },
        onChooseCsv = { csvPicker.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "application/vnd.ms-excel", "*/*")) }
    )
}

@Composable
fun ImportContent(
    data: AppData,
    scan: ScanState,
    hasRead: Boolean,
    hasReceive: Boolean,
    onBack: () -> Unit,
    onToggleSync: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onScan: (Long) -> Unit,
    onReview: () -> Unit,
    onOpenAppInfo: () -> Unit,
    preview: (String) -> ParseOutcome,
    onSavePasted: (com.spendly.core.ParsedTransaction, () -> Unit) -> Unit,
    onChooseCsv: () -> Unit
) {
    val settings = data.settings
    val syncOn = settings.smsSync && hasRead && hasReceive
    var range by rememberSaveable { mutableStateOf(if (settings.lastSmsScanMillis > 0) ScanRange.NEW else ScanRange.THREE) }
    val busy = scan == ScanState.Scanning

    ScreenScaffold(title = "Import & sync", onBack = onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = Spacing.xxl)) {
            Footnote("Only messages from banks and payment apps are read. Messages from people are skipped, and nothing leaves your phone.")

            // Real-time sync: the main way transactions arrive.
            Section("SMS sync", modifier = Modifier) {
                Group {
                    ListRow(
                        "Real-time sync",
                        if (syncOn) "Bank SMS are logged as they arrive" else "Turn on to log bank SMS automatically",
                        Icons.Outlined.Sync
                    ) { Switch(checked = syncOn, onCheckedChange = onToggleSync) }
                    if (syncOn) {
                        GroupDivider(inset = 54.dp)
                        ListRow(
                            "Last synced",
                            settings.lastSmsScanMillis.takeIf { it > 0 }?.let {
                                formatDateTime(LocalDateTime.ofInstant(Instant.ofEpochMilli(it), ZoneId.systemDefault()))
                            } ?: "Not yet",
                            showChevron = false
                        ) {
                            if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            else TextButton(onClick = onSyncNow) { Text("Sync now") }
                        }
                    }
                }
                ScanResult(scan, onReview)
                if (syncOn) {
                    Footnote("Not seeing new payments? Your phone's battery saver may be stopping Spendly. In app info, set Battery to Unrestricted and turn on Autostart if available.")
                    TextButton(onClick = onOpenAppInfo, modifier = Modifier.padding(start = Spacing.sm)) { Text("Open app info") }
                }
            }

            // Older messages already in the inbox.
            Section("Scan older messages") {
                Group {
                    Column(Modifier.padding(Spacing.lg)) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            ScanRange.entries.filter { it != ScanRange.NEW || settings.lastSmsScanMillis > 0 }.forEach { option ->
                                FilterChip(selected = range == option, onClick = { range = option }, label = { Text(option.label) })
                            }
                        }
                        Spacer(Modifier.size(Spacing.md))
                        OutlinedButton(
                            onClick = {
                                val since = range.months?.let { ZonedDateTime.now().minusMonths(it).toInstant().toEpochMilli() } ?: settings.lastSmsScanMillis
                                onScan(since)
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) { Text(if (hasRead) "Scan inbox" else "Allow SMS access & scan") }
                    }
                }
            }

            PasteSection(preview, onSavePasted)

            Section("Bank statement") {
                Group {
                    ListRow("Import CSV file", "Download it from net banking, then choose it here", Icons.Outlined.TableChart, onClick = onChooseCsv)
                }
            }
        }
    }
}

@Composable
private fun ScanResult(scan: ScanState, onReview: () -> Unit) {
    when (scan) {
        is ScanState.Done -> Row(Modifier.padding(horizontal = Spacing.gutter + Spacing.xs, vertical = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Checked ${scan.summary.scanned} messages. ${summaryText(scan.summary)}.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            if (scan.summary.needsReview > 0) TextButton(onClick = onReview) { Text("Review") }
        }
        is ScanState.Failed -> Footnote(scan.message)
        else -> Unit
    }
}

@Composable
private fun PasteSection(preview: (String) -> ParseOutcome, onSave: (com.spendly.core.ParsedTransaction, () -> Unit) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val outcome = remember(text) { if (text.isBlank()) null else preview(text) }
    Section("Paste a message") {
        Group {
            Column(Modifier.padding(Spacing.lg)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("e.g. Rs 450 debited from A/c XX1234 at SWIGGY") },
                    leadingIcon = { androidx.compose.material3.Icon(Icons.Outlined.ContentPaste, null) },
                    minLines = 2
                )
                when (outcome) {
                    null -> Unit
                    is ParseOutcome.Ignored -> Text(
                        when (outcome.kind.name) {
                            "OTP" -> "That's an OTP — Spendly never records those."
                            "PROMOTIONAL" -> "That looks like an offer, not a transaction."
                            "REMINDER" -> "That's a reminder (payment due), not a completed payment."
                            "COLLECT_REQUEST" -> "That's a payment request, not a payment."
                            "BALANCE_NOTIFICATION" -> "That's a balance update, not a transaction."
                            else -> "No amount found in that text."
                        },
                        Modifier.padding(top = Spacing.md),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    is ParseOutcome.Transaction -> {
                        val parsed = outcome.parsed
                        Column(Modifier.padding(top = Spacing.sm)) {
                            Row { InfoLine("Amount", formatMoney(parsed.amount)); InfoLine("Type", parsed.type.displayName) }
                            Row { InfoLine("Merchant", parsed.merchant ?: "—"); InfoLine("Category", parsed.category.displayName) }
                            Button(
                                onClick = { onSave(parsed) { text = "" } },
                                modifier = Modifier.fillMaxWidth().padding(top = Spacing.md).heightIn(min = 48.dp)
                            ) { Text("Save transaction") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.InfoLine(label: String, value: String) {
    Column(Modifier.weight(1f).padding(vertical = Spacing.xs)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
    }
}

@Composable
fun CsvMappingScreen(vm: MainViewModel, onBack: () -> Unit) {
    val draft by vm.csv.collectAsState()
    val current = draft
    ScreenScaffold(title = "Match columns", onBack = { vm.cancelCsv(); onBack() }) { padding ->
        if (current == null) {
            Column(Modifier.padding(padding).padding(Spacing.xl)) { CircularProgressIndicator() }
            return@ScreenScaffold
        }
        val header = if (current.mapping.hasHeaderRow) current.rows.first() else current.rows.first().indices.map { "Column ${it + 1}" }
        val sample = if (current.mapping.hasHeaderRow) current.rows.getOrNull(1) else current.rows.first()
        val dataRows = current.rows.size - if (current.mapping.hasHeaderRow) 1 else 0
        val columnCount = current.rows.maxOf { it.size }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = Spacing.xxl)) {
            item {
                Footnote("${current.fileName} · $dataRows rows. You need a Date, a Description, and an Amount or Debit/Credit column.")
                Group {
                    ListRow("First row is a header", showChevron = false) {
                        Switch(checked = current.mapping.hasHeaderRow, onCheckedChange = { vm.updateCsvMapping(current.mapping.copy(hasHeaderRow = it)) })
                    }
                }
            }
            item {
                Section("Columns") {
                    Group {
                        for (index in 0 until columnCount) {
                            if (index > 0) GroupDivider()
                            val role = current.mapping.roles.getOrElse(index) { CsvColumnRole.IGNORE }
                            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(header.getOrElse(index) { "Column ${index + 1}" }, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                                    sample?.getOrNull(index)?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                    }
                                }
                                Spacer(Modifier.width(Spacing.md))
                                DropdownField("Contains", role, CsvColumnRole.entries, { it.displayName }, { newRole ->
                                    val roles = MutableList(columnCount) { i -> current.mapping.roles.getOrElse(i) { CsvColumnRole.IGNORE } }
                                    // Each role (except Ignore) can only be assigned to one column.
                                    if (newRole != CsvColumnRole.IGNORE) roles.replaceAll { if (it == newRole) CsvColumnRole.IGNORE else it }
                                    roles[index] = newRole
                                    vm.updateCsvMapping(current.mapping.copy(roles = roles))
                                }, Modifier.width(170.dp))
                            }
                        }
                    }
                }
            }
            item {
                Button(
                    onClick = { vm.importCsv { summary -> vm.toast("${summaryText(summary)}."); onBack() } },
                    enabled = current.mapping.isComplete,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.xl).heightIn(min = 52.dp)
                ) { Text("Import $dataRows rows") }
            }
        }
    }
}

