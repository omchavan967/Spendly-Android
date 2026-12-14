@file:OptIn(ExperimentalMaterial3Api::class)

package com.spendly.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.EventRepeat
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.spendly.app.MainViewModel
import com.spendly.app.data.AppData
import com.spendly.app.data.Budget
import com.spendly.app.data.BudgetStatus
import com.spendly.app.data.Ledger
import com.spendly.app.data.SpendingAnalytics
import com.spendly.app.ui.Routes
import com.spendly.app.ui.ScreenScaffold
import com.spendly.app.ui.components.BarChart
import com.spendly.app.ui.components.BudgetRow
import com.spendly.app.ui.components.CategoryIcon
import com.spendly.app.ui.components.CategoryShareRow
import com.spendly.app.ui.components.EmptyState
import com.spendly.app.ui.components.Footnote
import com.spendly.app.ui.components.Group
import com.spendly.app.ui.components.GroupDivider
import com.spendly.app.ui.components.ListRow
import com.spendly.app.ui.components.Section
import com.spendly.app.ui.components.Stat
import com.spendly.app.ui.components.ThinProgress
import com.spendly.app.ui.components.budgetColor
import com.spendly.app.ui.formatCompact
import com.spendly.app.ui.formatDate
import com.spendly.app.ui.formatMoney
import com.spendly.app.ui.formatMonth
import com.spendly.app.ui.formatShortDate
import com.spendly.app.ui.formatShortMonth
import com.spendly.app.ui.parseUserAmount
import com.spendly.app.ui.theme.ExpenseRed
import com.spendly.app.ui.theme.GroupShape
import com.spendly.app.ui.theme.MoneyStyle
import com.spendly.app.ui.theme.Spacing
import com.spendly.app.ui.theme.incomeColor
import com.spendly.core.RecurringDetector
import com.spendly.core.SpendingCategory
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth

// region Analytics

private enum class Period(val label: String) { WEEKS("Weekly"), MONTH("Daily"), YEAR("Monthly") }

@Composable
fun AnalyticsScreen(vm: MainViewModel, nav: NavHostController) {
    val data by vm.data.collectAsState()
    AnalyticsContent(data, LocalDate.now(), onOpenRecurring = { nav.navigate(Routes.RECURRING) })
}

@Composable
fun AnalyticsContent(data: AppData, today: LocalDate, onOpenRecurring: () -> Unit) {
    var monthText by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    var period by rememberSaveable { mutableStateOf(Period.MONTH) }
    val month = YearMonth.parse(monthText)
    val currentMonth = YearMonth.from(today)
    val analytics = remember(data.transactions) { SpendingAnalytics(data.transactions) }
    val categories = remember(data.transactions, monthText) { analytics.categoryTotals(month) }
    val merchants = remember(data.transactions, monthText) { analytics.topMerchants(month) }
    val insights = remember(data.transactions, monthText) { analytics.insights(month, today) }
    val recurring = remember(data.transactions) { Ledger.recurringPatterns(data) }
    val spent = analytics.spent(month)
    val income = analytics.income(month)
    val previous = analytics.spent(month.minusMonths(1))
    val change = if (previous.signum() > 0) ((spent - previous).toDouble() / previous.toDouble() * 100).toInt() else null

    ScreenScaffold(title = "Analytics") { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = Spacing.xxl)) {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { monthText = month.minusMonths(1).toString() }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous month") }
                    Text(formatMonth(month), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    IconButton(onClick = { monthText = month.plusMonths(1).toString() }, enabled = month < currentMonth) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next month")
                    }
                }
            }
            item {
                Group {
                    Row(Modifier.padding(Spacing.lg).height(IntrinsicSize.Min)) {
                        Stat("Spent", formatCompact(spent), Modifier.weight(1f))
                        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Stat("Income", formatCompact(income), Modifier.weight(1f).padding(start = Spacing.md), valueColor = incomeColor())
                        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Stat(
                            "vs last month",
                            change?.let { (if (it > 0) "+" else "") + "$it%" } ?: "—",
                            Modifier.weight(1f).padding(start = Spacing.md),
                            valueColor = when {
                                change == null -> MaterialTheme.colorScheme.onSurfaceVariant
                                change > 0 -> ExpenseRed
                                else -> incomeColor()
                            }
                        )
                    }
                }
            }
            item {
                Section("Spending trend") {
                    Group {
                        Column(Modifier.padding(Spacing.lg)) {
                            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                                Period.entries.forEachIndexed { index, option ->
                                    SegmentedButton(
                                        selected = period == option,
                                        onClick = { period = option },
                                        shape = SegmentedButtonDefaults.itemShape(index, Period.entries.size),
                                        icon = {}
                                    ) { Text(option.label, maxLines = 1) }
                                }
                            }
                            Spacer(Modifier.height(Spacing.lg))
                            when (period) {
                                Period.MONTH -> {
                                    val series = analytics.dailySeries(month)
                                    val labels = series.indices.map { if (it % 7 == 0) "${it + 1}" else "" }
                                    BarChart(series.map { it.toFloat() }, labels, highlight = if (currentMonth == month) today.dayOfMonth - 1 else null)
                                    val days = if (currentMonth == month) today.dayOfMonth else month.lengthOfMonth()
                                    ChartCaption("Average ${formatMoney(spent.divide(BigDecimal(maxOf(1, days)), 0, RoundingMode.HALF_UP), false)} a day")
                                }
                                Period.WEEKS -> {
                                    val series = analytics.weeklySeries(today)
                                    BarChart(series.map { it.second.toFloat() }, series.mapIndexed { i, s -> if (i % 2 == 1) formatShortDate(s.first) else "" }, highlight = series.size - 1)
                                    ChartCaption("Last 8 weeks")
                                }
                                Period.YEAR -> {
                                    val series = analytics.monthlySeries(month)
                                    BarChart(series.map { it.second.toFloat() }, series.map { formatShortMonth(it.first) }, highlight = series.size - 1)
                                    ChartCaption("Last 6 months")
                                }
                            }
                        }
                    }
                }
            }
            item {
                Section("By category") {
                    if (categories.isEmpty()) {
                        Group { EmptyState(Icons.Outlined.Savings, "No spending", "Spending by category appears here once transactions are recorded.") }
                    } else {
                        Group {
                            categories.forEachIndexed { index, total ->
                                if (index > 0) GroupDivider(inset = 64.dp)
                                CategoryShareRow(total.category, total.amount, total.share)
                            }
                        }
                    }
                }
            }
            if (merchants.isNotEmpty()) item {
                Section("Top merchants") {
                    Group {
                        merchants.forEachIndexed { index, merchant ->
                            if (index > 0) GroupDivider()
                            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(merchant.merchant, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${merchant.count} payment${if (merchant.count == 1) "" else "s"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Text(formatMoney(merchant.amount, false), style = MaterialTheme.typography.bodyLarge.merge(MoneyStyle))
                            }
                        }
                    }
                }
            }
            if (insights.isNotEmpty()) item {
                Section("Insights") {
                    Group {
                        insights.forEachIndexed { index, insight ->
                            if (index > 0) GroupDivider()
                            Text(insight, Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            item {
                Section(null) {
                    Group {
                        ListRow(
                            title = "Recurring payments",
                            subtitle = if (recurring.isEmpty()) "None detected yet" else "${recurring.size} found · about ${formatMoney(RecurringDetector.monthlyTotal(recurring), false)} a month",
                            leadingIcon = Icons.Outlined.EventRepeat,
                            onClick = onOpenRecurring
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChartCaption(text: String) {
    Text(text, Modifier.padding(top = Spacing.sm), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun RecurringScreen(vm: MainViewModel, onBack: () -> Unit) {
    val data by vm.data.collectAsState()
    val patterns = remember(data.transactions) { Ledger.recurringPatterns(data) }
    ScreenScaffold(title = "Recurring payments", onBack = onBack) { padding ->
        if (patterns.isEmpty()) {
            Box(Modifier.padding(padding)) {
                EmptyState(Icons.Outlined.EventRepeat, "Nothing recurring yet", "Subscriptions, rent and EMIs appear here after they've been paid at least twice on a regular schedule.")
            }
            return@ScreenScaffold
        }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = Spacing.xxl)) {
            item {
                Column(Modifier.padding(horizontal = Spacing.gutter + Spacing.xs, vertical = Spacing.sm)) {
                    Text("About ${formatMoney(RecurringDetector.monthlyTotal(patterns), false)} a month", style = MaterialTheme.typography.headlineSmall.merge(MoneyStyle))
                    Text("${patterns.size} recurring payments", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                Section(null) {
                    Group {
                        patterns.forEachIndexed { index, pattern ->
                            if (index > 0) GroupDivider(inset = 68.dp)
                            Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                                CategoryIcon(pattern.category)
                                Spacer(Modifier.width(Spacing.md))
                                Column(Modifier.weight(1f)) {
                                    Text(pattern.merchant, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${pattern.frequency.displayName} · next ~${formatDate(pattern.nextExpectedDate)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(formatMoney(pattern.averageAmount, false), style = MaterialTheme.typography.bodyLarge.merge(MoneyStyle))
                            }
                        }
                    }
                }
            }
        }
    }
}

// endregion

// region Budgets

@Composable
fun BudgetsScreen(vm: MainViewModel) {
    val data by vm.data.collectAsState()
    BudgetsContent(data, LocalDate.now(), onSave = vm::saveBudget, onDelete = vm::deleteBudget)
}

@Composable
fun BudgetsContent(data: AppData, today: LocalDate, onSave: (Budget) -> Unit, onDelete: (String) -> Unit) {
    val month = YearMonth.from(today)
    val statuses = remember(data.budgets, data.transactions) { SpendingAnalytics(data.transactions).budgetStatuses(data.budgets, month) }
    val overall = statuses.firstOrNull { it.budget.category == null }
    val categoryStatuses = statuses.filter { it.budget.category != null }.sortedByDescending { it.progress }
    var editing by remember { mutableStateOf<Budget?>(null) }
    var creating by remember { mutableStateOf(false) }
    var creatingOverall by remember { mutableStateOf(false) }

    ScreenScaffold(
        title = "Budgets",
        floatingActionButton = {
            FloatingActionButton(onClick = { creating = true }, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                Icon(Icons.Filled.Add, "Add budget")
            }
        }
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                if (overall != null) OverallBudget(overall, today) { editing = overall.budget }
                else Group {
                    ListRow(
                        title = "Set a monthly budget",
                        subtitle = "One limit for all spending each month",
                        leadingIcon = Icons.Outlined.Savings,
                        onClick = { creatingOverall = true }
                    )
                }
            }
            item {
                Section("Categories") {
                    if (categoryStatuses.isEmpty()) {
                        Group {
                            ListRow(
                                title = "Add a category budget",
                                subtitle = "For example Food & Dining or Shopping",
                                onClick = { creating = true }
                            )
                        }
                    } else {
                        Group {
                            categoryStatuses.forEachIndexed { index, status ->
                                if (index > 0) GroupDivider(inset = 64.dp)
                                BudgetRow(status) { editing = status.budget }
                            }
                        }
                    }
                    Footnote("You'll get a notification when spending reaches your alert levels.")
                }
            }
        }
    }

    if (creating || creatingOverall || editing != null) {
        BudgetEditor(
            initial = editing,
            preferOverall = creatingOverall,
            taken = data.budgets.filter { it.id != editing?.id }.map { it.category }.toSet(),
            onDismiss = { creating = false; creatingOverall = false; editing = null },
            onSave = { onSave(it); creating = false; creatingOverall = false; editing = null },
            onDelete = editing?.let { budget -> { onDelete(budget.id); editing = null } }
        )
    }
}

/** The overall budget, shown as the screen's headline figure. */
@Composable
private fun OverallBudget(status: BudgetStatus, today: LocalDate, onClick: () -> Unit) {
    val month = YearMonth.from(today)
    val daysLeft = (month.lengthOfMonth() - today.dayOfMonth + 1).coerceAtLeast(1)
    val over = status.progress >= 1.0
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.xs),
        shape = GroupShape,
        color = MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
        Column(Modifier.padding(Spacing.xl)) {
            Text(if (over) "Over budget by" else "Left to spend in ${formatMonth(month)}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(Spacing.xs))
            Text(
                formatMoney(if (over) status.spent - status.budget.limit else status.remaining, false),
                style = MaterialTheme.typography.headlineMedium.merge(MoneyStyle),
                color = if (over) ExpenseRed else MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(Spacing.lg))
            ThinProgress(status.progress.toFloat(), budgetColor(status.progress, MaterialTheme.colorScheme.primary), height = 8.dp)
            Spacer(Modifier.height(Spacing.sm))
            Row {
                Text(
                    "${formatMoney(status.spent, false)} of ${formatMoney(status.budget.limit, false)}",
                    style = MaterialTheme.typography.bodySmall.merge(MoneyStyle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (!over) Text(
                    "${formatMoney(status.remaining.divide(BigDecimal(daysLeft), 0, RoundingMode.DOWN), false)}/day for $daysLeft days",
                    style = MaterialTheme.typography.bodySmall.merge(MoneyStyle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BudgetEditor(
    initial: Budget?,
    preferOverall: Boolean,
    taken: Set<SpendingCategory?>,
    onDismiss: () -> Unit,
    onSave: (Budget) -> Unit,
    onDelete: (() -> Unit)?
) {
    val options: List<SpendingCategory?> = (listOf<SpendingCategory?>(null) + SpendingCategory.expenseCategories).filter { it == initial?.category || it !in taken }
    var category by remember { mutableStateOf(initial?.category ?: if (preferOverall) null else options.firstOrNull { it != null } ?: options.firstOrNull()) }
    var amount by remember { mutableStateOf(initial?.limit?.stripTrailingZeros()?.toPlainString() ?: "") }
    var thresholds by remember { mutableStateOf(initial?.alertThresholds?.toSet() ?: setOf(80, 100)) }
    val limit = parseUserAmount(amount)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New budget" else "Edit budget") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                DropdownField("Applies to", category, options, { it?.displayName ?: "All spending (overall)" }, { category = it })
                OutlinedTextField(
                    value = amount,
                    onValueChange = { amount = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("Monthly limit") },
                    prefix = { Text("₹ ") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Notify me at", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    listOf(50, 75, 80, 90, 100).forEach { level ->
                        FilterChip(
                            selected = level in thresholds,
                            onClick = { thresholds = if (level in thresholds) thresholds - level else thresholds + level },
                            label = { Text("$level%") }
                        )
                    }
                }
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete budget", color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(
                enabled = limit != null && (initial != null || options.isNotEmpty()),
                onClick = {
                    val value = limit ?: return@Button
                    onSave(
                        (initial ?: Budget(limit = value)).copy(
                            category = category, limit = value, alertThresholds = thresholds.sorted(),
                            lastAlertedThreshold = 0, lastAlertPeriod = null
                        )
                    )
                }
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// endregion
