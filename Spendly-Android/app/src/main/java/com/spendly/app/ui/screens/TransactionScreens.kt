@file:OptIn(ExperimentalMaterial3Api::class)

package com.spendly.app.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.spendly.app.MainViewModel
import com.spendly.app.data.AppData
import com.spendly.app.data.Ledger
import com.spendly.app.data.TransactionRecord
import com.spendly.app.ui.Routes
import com.spendly.app.ui.ScreenScaffold
import com.spendly.app.ui.components.AmountText
import com.spendly.app.ui.components.CategoryIcon
import com.spendly.app.ui.components.EmptyState
import com.spendly.app.ui.components.Footnote
import com.spendly.app.ui.components.Group
import com.spendly.app.ui.components.GroupDivider
import com.spendly.app.ui.components.InfoRow
import com.spendly.app.ui.components.ListRow
import com.spendly.app.ui.components.Section
import com.spendly.app.ui.components.TransactionRow
import com.spendly.app.ui.formatDateTime
import com.spendly.app.ui.formatMoney
import com.spendly.app.ui.parseUserAmount
import com.spendly.app.ui.theme.ExpenseRed
import com.spendly.app.ui.theme.GroupShape
import com.spendly.app.ui.theme.Spacing
import com.spendly.app.ui.theme.WarningAmber
import com.spendly.core.CategoryClassifier
import com.spendly.core.MerchantNormalizer
import com.spendly.core.ParsedTransaction
import com.spendly.core.PaymentMethod
import com.spendly.core.SpendingCategory
import com.spendly.core.TransactionStatus
import com.spendly.core.TransactionType
import java.time.LocalDateTime

// region Detail

@Composable
fun TransactionDetailScreen(vm: MainViewModel, nav: NavHostController, id: String) {
    val data by vm.data.collectAsState()
    TransactionDetailContent(
        data = data,
        id = id,
        onBack = { nav.popBackStack() },
        onEdit = { nav.navigate(Routes.edit(id)) },
        onOpen = { nav.navigate(Routes.detail(it)) },
        onMarkReviewed = { vm.markReviewed(id) },
        onDelete = { nav.popBackStack(); vm.delete(id) },
        onChangeCategory = { category, keyword, applyAll -> vm.changeCategory(id, category, keyword, applyAll) }
    )
}

@Composable
fun TransactionDetailContent(
    data: AppData,
    id: String,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onOpen: (String) -> Unit,
    onMarkReviewed: () -> Unit,
    onDelete: () -> Unit,
    onChangeCategory: (SpendingCategory, String?, Boolean) -> Unit
) {
    val record = data.transaction(id)
    var showCategory by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var showMessage by remember { mutableStateOf(false) }

    ScreenScaffold(
        title = "",
        onBack = onBack,
        actions = {
            if (record != null) {
                IconButton(onClick = onEdit) { Icon(Icons.Outlined.Edit, "Edit") }
                IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Outlined.Delete, "Delete") }
            }
        }
    ) { padding ->
        if (record == null) {
            Box(Modifier.padding(padding)) { EmptyState(Icons.Outlined.TaskAlt, "Transaction removed", "This transaction no longer exists.") }
            return@ScreenScaffold
        }
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = Spacing.xxl)) {
            // Header: what, how much, when.
            Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.sm), horizontalAlignment = Alignment.CenterHorizontally) {
                CategoryIcon(record.category, size = 56.dp)
                Spacer(Modifier.height(Spacing.md))
                Text(record.displayName, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                Spacer(Modifier.height(Spacing.xs))
                AmountText(record, MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(Spacing.xs))
                Text(formatDateTime(record.date), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (record.status != TransactionStatus.SUCCESSFUL) {
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        record.status.displayName + if (!record.status.countsTowardsTotals) " · not counted in totals" else "",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (record.status.countsTowardsTotals) WarningAmber else ExpenseRed
                    )
                }
            }

            if (record.needsReview) {
                Surface(
                    Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.md),
                    shape = GroupShape,
                    color = WarningAmber.copy(alpha = 0.10f)
                ) {
                    Column(Modifier.padding(Spacing.lg)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.WarningAmber, null, tint = WarningAmber)
                            Spacer(Modifier.width(Spacing.md))
                            Text(
                                if (record.isPossibleDuplicate) "This may be a duplicate of a transaction already recorded."
                                else "Spendly wasn't fully sure about this one. Please check the details.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        Row(Modifier.padding(top = Spacing.md), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            Button(onClick = onMarkReviewed) { Text(if (record.isPossibleDuplicate) "Keep it" else "Looks right") }
                            if (record.isPossibleDuplicate) OutlinedButton(onClick = onDelete) { Text("Delete") }
                            else OutlinedButton(onClick = onEdit) { Text("Edit") }
                        }
                    }
                }
            }

            Section(null) {
                Group {
                    ListRow(
                        title = record.category.displayName,
                        subtitle = record.subcategory ?: "Category · tap to change",
                        onClick = { showCategory = true },
                        trailing = {}
                    )
                    GroupDivider()
                    InfoRow("Type", record.type.displayName)
                    GroupDivider()
                    InfoRow("Paid via", record.paymentMethod.displayName)
                    record.bankName?.let { GroupDivider(); InfoRow("Bank / app", it) }
                    record.accountLastFour?.let { GroupDivider(); InfoRow("Account", "XX$it") }
                    record.counterpartyAccountLastFour?.let { GroupDivider(); InfoRow("Other account", "XX$it") }
                    record.availableBalance?.let { GroupDivider(); InfoRow("Balance after", formatMoney(it)) }
                    record.referenceNumber?.let { GroupDivider(); InfoRow("Reference", it) }
                    GroupDivider()
                    InfoRow("Source", record.source.displayName + if (record.isRecurring) " · recurring" else "")
                }
            }

            record.linkedTransactionId?.let { data.transaction(it) }?.let { linked ->
                Section(if (record.type == TransactionType.TRANSFER) "Other side of this transfer" else "Linked transaction") {
                    Group { TransactionRow(linked, onClick = { onOpen(linked.id) }) }
                }
            }

            record.notes?.takeIf { it.isNotBlank() }?.let { notes ->
                Section("Notes") {
                    Group { Text(notes, Modifier.padding(Spacing.lg), style = MaterialTheme.typography.bodyMedium) }
                }
            }

            if (record.rawText.isNotBlank()) {
                Section(null) {
                    Group {
                        ListRow(
                            title = "Original message",
                            subtitle = "Read with ${(record.confidence * 100).toInt()}% confidence",
                            onClick = { showMessage = !showMessage },
                            showChevron = false,
                            trailing = { Icon(if (showMessage) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, null, tint = MaterialTheme.colorScheme.outline) }
                        )
                        AnimatedVisibility(showMessage) {
                            SelectionContainer {
                                Text(
                                    record.rawText,
                                    Modifier.padding(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.lg),
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCategory && record != null) {
        CategoryChangeDialog(
            current = record.category,
            suggestedKeyword = Ledger.suggestedKeyword(record),
            countMatches = { keyword, category -> Ledger.countMatches(data, keyword, category) },
            onDismiss = { showCategory = false },
            onConfirm = { category, keyword, applyAll ->
                onChangeCategory(category, keyword, applyAll)
                showCategory = false
            }
        )
    }
    if (confirmDelete && record != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete transaction?") },
            text = { Text("${record.displayName} · ${formatMoney(record.amount)} will be removed from this phone. This can't be undone.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

// endregion

// region Pickers

/**
 * Picks a category and, by default, turns the choice into a keyword rule so every payment containing that keyword
 * (in the merchant name or the SMS text) always lands in the same category — including past ones.
 */
@Composable
fun CategoryChangeDialog(
    current: SpendingCategory,
    suggestedKeyword: String,
    countMatches: (String, SpendingCategory) -> Int,
    onDismiss: () -> Unit,
    onConfirm: (SpendingCategory, String?, Boolean) -> Unit
) {
    var selected by remember { mutableStateOf(current) }
    var keyword by remember { mutableStateOf(suggestedKeyword) }
    var always by remember { mutableStateOf(true) }
    var applyAll by remember { mutableStateOf(true) }
    val keywordValid = CategoryClassifier.normalizeKeyword(keyword).length >= CategoryClassifier.MIN_KEYWORD_LENGTH
    val matches = remember(keyword, selected) { if (keywordValid) countMatches(keyword, selected) else 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Category") },
        text = {
            Column {
                LazyColumn(Modifier.heightIn(max = 280.dp)) {
                    items(SpendingCategory.entries) { category ->
                        Row(
                            Modifier.fillMaxWidth().clickable { selected = category }.padding(vertical = Spacing.sm),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CategoryIcon(category, size = 32.dp)
                            Spacer(Modifier.width(Spacing.md))
                            Text(category.displayName, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            if (category == selected) Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = Spacing.sm), color = MaterialTheme.colorScheme.outlineVariant)
                CheckRow(always, { always = it }, "Always use ${selected.displayName} for this keyword")
                if (always) {
                    OutlinedTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        label = { Text("Keyword") },
                        supportingText = {
                            Text(
                                if (!keywordValid) "Use at least 3 letters, e.g. a shop or person's name"
                                else "Matches the name or SMS text · $matches existing"
                            )
                        },
                        isError = !keywordValid,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    CheckRow(applyAll, { applyAll = it }, "Also update past transactions")
                }
            }
        },
        confirmButton = {
            TextButton(enabled = !always || keywordValid, onClick = { onConfirm(selected, if (always) keyword.trim() else null, always && applyAll) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun CheckRow(checked: Boolean, onChange: (Boolean) -> Unit, text: String) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = onChange)
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun <T> DropdownField(label: String, value: T, options: List<T>, display: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedTextField(
            value = display(value),
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, null) },
            modifier = Modifier.fillMaxWidth()
        )
        // Transparent overlay so a tap anywhere on the field opens the menu.
        Box(Modifier.matchParentSize().clickable { expanded = true })
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option ->
                DropdownMenuItem(text = { Text(display(option)) }, onClick = { onSelect(option); expanded = false })
            }
        }
    }
}

// endregion

// region Add / edit

@Composable
fun EditTransactionScreen(vm: MainViewModel, onBack: () -> Unit, id: String?) {
    val data by vm.data.collectAsState()
    val existing = id?.let { data.transaction(it) }
    val context = LocalContext.current

    var amount by rememberSaveable { mutableStateOf(existing?.amount?.stripTrailingZeros()?.toPlainString() ?: "") }
    var type by rememberSaveable { mutableStateOf(existing?.type ?: TransactionType.EXPENSE) }
    var merchant by rememberSaveable { mutableStateOf(existing?.merchant ?: "") }
    var category by rememberSaveable { mutableStateOf(existing?.category ?: SpendingCategory.FOOD_DINING) }
    var categoryTouched by rememberSaveable { mutableStateOf(false) }
    var rememberCategory by rememberSaveable { mutableStateOf(true) }
    var renameEverywhere by rememberSaveable { mutableStateOf(true) }
    // The name (or UPI ID keyword) this transaction had before editing; renaming it renames every match.
    val originalName = existing?.let { it.merchant ?: Ledger.suggestedKeyword(it).ifBlank { null } }
    var method by rememberSaveable { mutableStateOf(existing?.paymentMethod ?: PaymentMethod.UPI) }
    var status by rememberSaveable { mutableStateOf(existing?.status ?: TransactionStatus.SUCCESSFUL) }
    var account by rememberSaveable { mutableStateOf(existing?.accountLastFour ?: "") }
    var notes by rememberSaveable { mutableStateOf(existing?.notes ?: "") }
    var dateText by rememberSaveable { mutableStateOf((existing?.date ?: LocalDateTime.now().withSecond(0).withNano(0)).toString()) }
    val date = LocalDateTime.parse(dateText)
    val parsedAmount = parseUserAmount(amount)
    val nameChanged = originalName != null && merchant.trim().isNotEmpty() && merchant.trim() != originalName
    val ruleKeyword = merchant.trim().ifEmpty { existing?.let { Ledger.suggestedKeyword(it) } ?: "" }

    fun save() {
        val value = parsedAmount ?: return
        val merchantName = merchant.trim().ifEmpty { null }
        if (existing != null) {
            val updated = existing.copy(
                amount = value, type = type, merchant = merchantName, category = category, paymentMethod = method,
                status = status, accountLastFour = account.ifEmpty { null }, notes = notes.ifBlank { null }, date = date
            )
            val renameFrom = if (nameChanged && renameEverywhere) originalName else null
            // A category picked by hand becomes a rule for this merchant / keyword, now and in future.
            val rule = if (category != existing.category && rememberCategory) Ledger.suggestedKeyword(updated).ifBlank { null } else null
            vm.saveEdit(updated, renameFrom, rule)
        } else {
            if (merchantName != null && categoryTouched && rememberCategory) vm.addRule(merchantName, category, applyToExisting = true)
            vm.addManual(
                ParsedTransaction(
                    amount = value, type = type, status = status, merchant = merchantName, accountLastFour = account.ifEmpty { null },
                    date = date, paymentMethod = method, category = category, confidence = 1.0
                ),
                notes.ifBlank { null }
            )
        }
        onBack()
    }

    ScreenScaffold(
        title = if (existing == null) "New transaction" else "Edit transaction",
        onBack = onBack,
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.background) {
                Button(
                    onClick = ::save,
                    enabled = parsedAmount != null,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.md).heightIn(min = 52.dp).imePadding()
                ) { Text(if (existing == null) "Add transaction" else "Save changes") }
            }
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.gutter, vertical = Spacing.sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.md)
        ) {
            OutlinedTextField(
                value = amount,
                onValueChange = { amount = it.filter { c -> c.isDigit() || c == '.' || c == ',' } },
                label = { Text("Amount") },
                prefix = { Text("₹ ") },
                textStyle = MaterialTheme.typography.headlineSmall,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                isError = amount.isNotEmpty() && parsedAmount == null,
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            DropdownField("Type", type, TransactionType.entries.filter { it != TransactionType.UNKNOWN }, { it.displayName }, {
                type = it
                if (it == TransactionType.INCOME && !category.isIncomeCategory) category = SpendingCategory.SALARY
                if (it == TransactionType.EXPENSE && category.isIncomeCategory) category = SpendingCategory.OTHER
                if (it == TransactionType.TRANSFER || it == TransactionType.CREDIT_CARD_PAYMENT) category = SpendingCategory.TRANSFERS
                if (it == TransactionType.REFUND) category = SpendingCategory.REFUNDS
                if (it == TransactionType.CASH_WITHDRAWAL) { category = SpendingCategory.CASH_WITHDRAWAL; method = PaymentMethod.ATM }
            })
            OutlinedTextField(
                value = merchant,
                onValueChange = { merchant = it },
                label = { Text(if (type == TransactionType.INCOME) "From" else "Merchant or person") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            if (nameChanged) {
                val others = data.transactions.count { t ->
                    t.id != existing?.id && t.merchant?.let(MerchantNormalizer::key) == MerchantNormalizer.key(originalName!!)
                }
                CheckRow(renameEverywhere, { renameEverywhere = it }, "Rename \"$originalName\" everywhere, past and future ($others others)")
            }
            DropdownField("Category", category, SpendingCategory.entries, { it.displayName }, { category = it; categoryTouched = true })
            if (categoryTouched && CategoryClassifier.normalizeKeyword(ruleKeyword).length >= CategoryClassifier.MIN_KEYWORD_LENGTH) {
                CheckRow(rememberCategory, { rememberCategory = it }, "Always put \"$ruleKeyword\" in ${category.displayName}")
            }
            Box {
                OutlinedTextField(
                    value = formatDateTime(date),
                    onValueChange = {},
                    readOnly = true,
                    singleLine = true,
                    label = { Text("Date & time") },
                    modifier = Modifier.fillMaxWidth()
                )
                Box(Modifier.matchParentSize().clickable {
                    DatePickerDialog(context, { _, y, m, d ->
                        val withDate = date.withYear(y).withMonth(m + 1).withDayOfMonth(d)
                        TimePickerDialog(context, { _, h, min ->
                            dateText = withDate.withHour(h).withMinute(min).toString()
                        }, withDate.hour, withDate.minute, false).show()
                    }, date.year, date.monthValue - 1, date.dayOfMonth).apply {
                        datePicker.maxDate = System.currentTimeMillis()
                    }.show()
                })
            }

            Text("More details", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = Spacing.sm))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                DropdownField("Paid via", method, PaymentMethod.entries, { it.displayName }, { method = it }, Modifier.weight(1f))
                DropdownField("Status", status, TransactionStatus.entries.filter { it != TransactionStatus.UNKNOWN }, { it.displayName }, { status = it }, Modifier.weight(1f))
            }
            OutlinedTextField(
                value = account,
                onValueChange = { account = it.filter(Char::isDigit).take(4) },
                label = { Text("Account last 4 digits") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
            Text(
                "Never enter card numbers, CVV, UPI PIN or passwords — Spendly doesn't need them.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// endregion

// region Review

@Composable
fun ReviewScreen(vm: MainViewModel, nav: NavHostController) {
    val data by vm.data.collectAsState()
    ReviewContent(
        queue = data.reviewQueue,
        onBack = { nav.popBackStack() },
        onOpen = { nav.navigate(Routes.detail(it)) },
        onEdit = { nav.navigate(Routes.edit(it)) },
        onConfirm = vm::markReviewed,
        onDelete = vm::delete,
        onConfirmAll = { vm.confirmAll(it) }
    )
}

@Composable
fun ReviewContent(
    queue: List<TransactionRecord>,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onEdit: (String) -> Unit,
    onConfirm: (String) -> Unit,
    onDelete: (String) -> Unit,
    onConfirmAll: (List<String>) -> Unit
) {
    val confirmable = queue.filter { !it.isPossibleDuplicate }
    ScreenScaffold(
        title = "Review",
        onBack = onBack,
        actions = { if (confirmable.isNotEmpty()) TextButton(onClick = { onConfirmAll(confirmable.map { it.id }) }) { Text("Confirm all") } }
    ) { padding ->
        if (queue.isEmpty()) {
            Box(Modifier.padding(padding)) { EmptyState(Icons.Outlined.TaskAlt, "All caught up", "Nothing is waiting for review.") }
            return@ScreenScaffold
        }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = Spacing.xxl)) {
            item { Footnote("Spendly wasn't fully sure about these, or they look like duplicates. Confirm, fix or delete each one.") }
            items(queue, key = { it.id }) { record ->
                Column(Modifier.padding(top = Spacing.md)) {
                    Group {
                        TransactionRow(record, onClick = { onOpen(record.id) })
                        if (record.rawText.isNotBlank()) {
                            Text(
                                record.rawText,
                                Modifier.padding(horizontal = Spacing.lg),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                        Row(Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.xs)) {
                            TextButton(onClick = { onConfirm(record.id) }) { Text(if (record.isPossibleDuplicate) "Keep" else "Confirm") }
                            TextButton(onClick = { onEdit(record.id) }) { Text("Edit") }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { onDelete(record.id) }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
        }
    }
}

// endregion
