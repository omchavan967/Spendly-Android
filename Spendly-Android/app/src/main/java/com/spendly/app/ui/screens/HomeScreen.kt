@file:OptIn(ExperimentalMaterial3Api::class)

package com.spendly.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.SyncDisabled
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.spendly.app.MainViewModel
import com.spendly.app.data.AppData
import com.spendly.app.data.SpendingAnalytics
import com.spendly.app.sms.SmsReader
import com.spendly.app.ui.Routes
import com.spendly.app.ui.ScreenScaffold
import com.spendly.app.ui.components.CategoryShareRow
import com.spendly.app.ui.components.EmptyState
import com.spendly.app.ui.components.Group
import com.spendly.app.ui.components.GroupDivider
import com.spendly.app.ui.components.Notice
import com.spendly.app.ui.components.Section
import com.spendly.app.ui.components.StackedShareBar
import com.spendly.app.ui.components.Stat
import com.spendly.app.ui.components.ThinProgress
import com.spendly.app.ui.components.TransactionRow
import com.spendly.app.ui.components.budgetColor
import com.spendly.app.ui.formatCompact
import com.spendly.app.ui.formatMoney
import com.spendly.app.ui.formatMonth
import com.spendly.app.ui.relativeDayLabel
import com.spendly.app.ui.theme.ExpenseRed
import com.spendly.app.ui.theme.GroupShape
import com.spendly.app.ui.theme.MoneyStyle
import com.spendly.app.ui.theme.Spacing
import com.spendly.app.ui.theme.WarningAmber
import com.spendly.app.ui.theme.categoryColor
import com.spendly.app.ui.theme.incomeColor
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun HomeScreen(vm: MainViewModel, nav: NavHostController) {
    val data by vm.data.collectAsState()
    val context = LocalContext.current
    val syncOn = data.settings.smsSync && SmsReader.hasReadPermission(context) && SmsReader.hasReceivePermission(context)
    HomeContent(data, LocalDate.now(), syncOn, onNavigate = { nav.navigate(it) })
}

/** Dashboard: balance and month totals first, then only what needs attention, a spending summary and recent activity. */
@Composable
fun HomeContent(data: AppData, today: LocalDate, syncOn: Boolean, onNavigate: (String) -> Unit) {
    val month = YearMonth.from(today)
    val analytics = remember(data.transactions) { SpendingAnalytics(data.transactions) }
    val spent = remember(data.transactions, month) { analytics.spent(month) }
    val income = remember(data.transactions, month) { analytics.income(month) }
    val balance = remember(data.transactions, data.accounts) { analytics.availableBalance(data.accounts) }
    val overall = remember(data.budgets, data.transactions) { analytics.budgetStatuses(data.budgets.filter { it.category == null }, month).firstOrNull() }
    val categories = remember(data.transactions, month) { analytics.categoryTotals(month) }
    val recent = remember(data.transactions) { data.transactions.sortedByDescending { it.date }.take(5) }
    val reviewCount = data.reviewQueue.size

    ScreenScaffold(
        title = "Spendly",
        actions = { IconButton(onClick = { onNavigate(Routes.IMPORT) }) { Icon(Icons.Outlined.Download, "Import & SMS sync") } },
        floatingActionButton = {
            FloatingActionButton(
                onClick = { onNavigate(Routes.ADD) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ) { Icon(Icons.Filled.Add, "Add transaction") }
        }
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
            // 1–4: balance, income, expenses, budget left — one summary block.
            item {
                Surface(
                    Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter, vertical = Spacing.xs),
                    shape = GroupShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest
                ) {
                    Column(Modifier.padding(Spacing.xl)) {
                        Text(
                            if (balance != null) "Available balance" else "Net this month",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(Spacing.xs))
                        Text(
                            formatMoney(balance?.total ?: (income - spent), showDecimals = false),
                            style = MaterialTheme.typography.headlineMedium.merge(MoneyStyle),
                            maxLines = 1
                        )
                        Text(
                            if (balance != null) "${balance.accounts} account${if (balance.accounts == 1) "" else "s"} · as of ${relativeDayLabel(balance.asOf.toLocalDate(), today).lowercase()}"
                            else formatMonth(month),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(Spacing.xl))
                        Row(Modifier.height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
                            Stat("Income", formatCompact(income), Modifier.weight(1f), valueColor = incomeColor())
                            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Stat("Spent", formatCompact(spent), Modifier.weight(1f).padding(start = Spacing.md))
                            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Stat(
                                "Budget left",
                                overall?.let { if (it.progress >= 1.0) "−" + formatCompact(it.spent - it.budget.limit) else formatCompact(it.remaining) } ?: "Not set",
                                Modifier.weight(1f).padding(start = Spacing.md),
                                valueColor = when {
                                    overall == null -> MaterialTheme.colorScheme.onSurfaceVariant
                                    overall.progress >= 1.0 -> ExpenseRed
                                    else -> MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                        if (overall != null) {
                            Spacer(Modifier.height(Spacing.lg))
                            ThinProgress(overall.progress.toFloat(), budgetColor(overall.progress, MaterialTheme.colorScheme.primary))
                        }
                    }
                }
            }

            // Only what needs action.
            if (reviewCount > 0 || !syncOn) {
                item { Spacer(Modifier.height(Spacing.md)) }
                if (reviewCount > 0) item {
                    Notice(Icons.Outlined.WarningAmber, "$reviewCount transaction${if (reviewCount == 1) "" else "s"} to review", WarningAmber) { onNavigate(Routes.REVIEW) }
                }
                if (reviewCount > 0 && !syncOn) item { Spacer(Modifier.height(Spacing.sm)) }
                if (!syncOn) item {
                    Notice(Icons.Outlined.SyncDisabled, "SMS sync is off — turn it on to log payments automatically", MaterialTheme.colorScheme.primary) {
                        onNavigate(Routes.IMPORT)
                    }
                }
            }

            if (data.transactions.isEmpty()) {
                item {
                    EmptyState(
                        Icons.Outlined.Inbox,
                        "No transactions yet",
                        "Sync your bank SMS, import a statement or add a payment. Everything stays on this phone.",
                        "Import transactions"
                    ) { onNavigate(Routes.IMPORT) }
                }
                return@LazyColumn
            }

            // 6: spending overview — top categories only; full breakdown lives in Analytics.
            if (categories.isNotEmpty()) item {
                Section("Spending this month", actionLabel = "Analytics", onAction = { onNavigate(Routes.ANALYTICS) }) {
                    Group {
                        StackedShareBar(
                            categories.map { it.amount.toFloat() to categoryColor(it.category) },
                            Modifier.padding(start = Spacing.lg, end = Spacing.lg, top = Spacing.lg, bottom = Spacing.xs)
                        )
                        categories.take(4).forEachIndexed { index, total ->
                            if (index > 0) GroupDivider(inset = 64.dp)
                            CategoryShareRow(total.category, total.amount, total.share, showBar = false)
                        }
                    }
                }
            }

            // 5: recent transactions.
            item {
                Section("Recent", actionLabel = "See all", onAction = { onNavigate(Routes.TRANSACTIONS) }) {
                    Group {
                        recent.forEachIndexed { index, record ->
                            if (index > 0) GroupDivider(inset = 68.dp)
                            TransactionRow(record, onClick = { onNavigate(Routes.detail(record.id)) })
                        }
                    }
                }
            }
        }
    }
}
