@file:OptIn(ExperimentalMaterial3Api::class)

package com.spendly.app.ui.screens

import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.spendly.app.MainViewModel
import com.spendly.app.data.AppData
import com.spendly.app.data.TransactionRecord
import com.spendly.app.ui.Routes
import com.spendly.app.ui.ScreenScaffold
import com.spendly.app.ui.components.CategoryIcon
import com.spendly.app.ui.components.EmptyState
import com.spendly.app.ui.components.TransactionRow
import com.spendly.app.ui.formatMoney
import com.spendly.app.ui.formatMonth
import com.spendly.app.ui.relativeDayLabel
import com.spendly.app.ui.theme.MoneyStyle
import com.spendly.app.ui.theme.Spacing
import com.spendly.core.SpendingCategory
import com.spendly.core.TransactionType
import java.math.BigDecimal
import java.time.YearMonth

enum class TypeFilter(val label: String) { ALL("All"), SPENDING("Spending"), INCOME("Income"), TRANSFERS("Transfers"), REVIEW("To review") }

/** Search across merchant, category, notes, bank, reference and amount (±10% for numeric queries). */
fun matchesSearch(record: TransactionRecord, query: String): Boolean {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return true
    q.replace(",", "").replace("₹", "").toBigDecimalOrNull()?.let { amount ->
        val low = amount.toDouble() * 0.9
        val high = amount.toDouble() * 1.1
        if (record.amount.toDouble() in low..high) return true
    }
    return listOfNotNull(record.merchant, record.category.displayName, record.notes, record.bankName, record.referenceNumber, record.subcategory, record.paymentMethod.displayName)
        .any { it.lowercase().contains(q) }
}

@Composable
fun TransactionsScreen(vm: MainViewModel, nav: NavHostController) {
    val data by vm.data.collectAsState()
    TransactionsContent(data, YearMonth.now(), onOpen = { nav.navigate(Routes.detail(it)) }, onAdd = { nav.navigate(Routes.ADD) })
}

@Composable
fun TransactionsContent(data: AppData, currentMonth: YearMonth, onOpen: (String) -> Unit, onAdd: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var typeFilter by rememberSaveable { mutableStateOf(TypeFilter.ALL) }
    var category by rememberSaveable { mutableStateOf<SpendingCategory?>(null) }
    var monthText by rememberSaveable { mutableStateOf<String?>(currentMonth.toString()) }
    val month = monthText?.let(YearMonth::parse)
    var categoryMenu by remember { mutableStateOf(false) }

    val filtered = remember(data.transactions, query, typeFilter, category, monthText) {
        data.transactions.asSequence()
            .filter { month == null || YearMonth.from(it.date) == month }
            .filter {
                when (typeFilter) {
                    TypeFilter.ALL -> true
                    TypeFilter.SPENDING -> it.type == TransactionType.EXPENSE || it.type == TransactionType.CASH_WITHDRAWAL
                    TypeFilter.INCOME -> it.type == TransactionType.INCOME || it.type == TransactionType.REFUND
                    TypeFilter.TRANSFERS -> it.type == TransactionType.TRANSFER || it.type == TransactionType.CREDIT_CARD_PAYMENT
                    TypeFilter.REVIEW -> it.needsReview
                }
            }
            .filter { category == null || it.category == category }
            .filter { matchesSearch(it, query) }
            .sortedByDescending { it.date }
            .toList()
    }
    val grouped = remember(filtered) { filtered.groupBy { it.date.toLocalDate() } }
    val spent = filtered.fold(BigDecimal.ZERO) { sum, t -> sum + t.spendingContribution }.max(BigDecimal.ZERO)

    ScreenScaffold(
        title = "Transactions",
        floatingActionButton = {
            FloatingActionButton(onClick = onAdd, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                Icon(Icons.Filled.Add, "Add transaction")
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter).heightIn(min = 52.dp),
                placeholder = { Text("Search name, category or amount") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, "Clear search") } },
                singleLine = true,
                shape = CircleShape,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                )
            )

            // Month switcher with the period's spending on the right.
            Row(Modifier.fillMaxWidth().padding(start = Spacing.xs, end = Spacing.gutter, top = Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { monthText = (month ?: currentMonth).minusMonths(1).toString() }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous month")
                }
                Text(month?.let(::formatMonth) ?: "All time", style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false)
                IconButton(
                    onClick = { monthText = (month ?: currentMonth).plusMonths(1).toString() },
                    enabled = month != null && month < currentMonth
                ) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next month") }
                Spacer(Modifier.weight(1f))
                Text(
                    "Spent ${formatMoney(spent, false)}",
                    style = MaterialTheme.typography.bodyMedium.merge(MoneyStyle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.gutter),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm)
            ) {
                TypeFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = typeFilter == filter,
                        onClick = { typeFilter = filter },
                        label = { Text(filter.label) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = MaterialTheme.colorScheme.primaryContainer)
                    )
                }
                Box {
                    FilterChip(
                        selected = category != null,
                        onClick = { categoryMenu = true },
                        label = { Text(category?.displayName ?: "Category") },
                        trailingIcon = { Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(18.dp)) }
                    )
                    DropdownMenu(expanded = categoryMenu, onDismissRequest = { categoryMenu = false }) {
                        DropdownMenuItem(text = { Text("All categories") }, onClick = { category = null; categoryMenu = false })
                        SpendingCategory.entries.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option.displayName) },
                                leadingIcon = { CategoryIcon(option, 28.dp) },
                                onClick = { category = option; categoryMenu = false }
                            )
                        }
                    }
                }
                FilterChip(
                    selected = month == null,
                    onClick = { monthText = if (month == null) currentMonth.toString() else null },
                    label = { Text("All time") }
                )
            }

            if (filtered.isEmpty()) {
                EmptyState(Icons.Outlined.SearchOff, "No transactions", "Nothing matches these filters.")
            } else {
                LazyColumn(contentPadding = PaddingValues(top = Spacing.sm, bottom = 96.dp)) {
                    grouped.forEach { (day, records) ->
                        item(key = "h$day") {
                            val dayTotal = records.fold(BigDecimal.ZERO) { sum, t -> sum + t.spendingContribution }
                            Row(
                                Modifier.fillMaxWidth().padding(start = Spacing.gutter, end = Spacing.gutter, top = Spacing.lg, bottom = Spacing.xs),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    relativeDayLabel(day),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                                if (dayTotal.signum() > 0) {
                                    Text(
                                        formatMoney(dayTotal, false),
                                        style = MaterialTheme.typography.labelLarge.merge(MoneyStyle),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        items(records, key = { it.id }) { record ->
                            TransactionRow(record, onClick = { onOpen(record.id) }, showDate = false)
                        }
                    }
                    item { Spacer(Modifier.height(Spacing.lg)) }
                }
            }
        }
    }
}
