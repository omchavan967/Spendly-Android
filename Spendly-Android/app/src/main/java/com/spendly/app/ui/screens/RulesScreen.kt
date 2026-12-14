@file:OptIn(ExperimentalMaterial3Api::class)

package com.spendly.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Rule
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.spendly.app.MainViewModel
import com.spendly.app.data.AppData
import com.spendly.app.data.Ledger
import com.spendly.app.ui.ScreenScaffold
import com.spendly.app.ui.components.CategoryIcon
import com.spendly.app.ui.components.EmptyState
import com.spendly.app.ui.components.Footnote
import com.spendly.app.ui.components.Group
import com.spendly.app.ui.components.GroupDivider
import com.spendly.app.ui.components.Section
import com.spendly.app.ui.theme.Spacing
import com.spendly.core.CategoryClassifier
import com.spendly.core.SpendingCategory

@Composable
fun RulesScreen(vm: MainViewModel, onBack: () -> Unit) {
    val data by vm.data.collectAsState()
    RulesContent(data, onBack, onAddRule = vm::addRule, onRemoveRule = vm::removeRule, onRemoveAlias = vm::removeAlias)
}

/** Keyword → category rules and merchant renames; both beat Spendly's automatic choices. */
@Composable
fun RulesContent(
    data: AppData,
    onBack: () -> Unit,
    onAddRule: (String, SpendingCategory, Boolean) -> Unit,
    onRemoveRule: (String) -> Unit,
    onRemoveAlias: (String) -> Unit
) {
    val rules = data.merchantCategories.entries.sortedBy { it.key }.map { it.key to it.value }
    val aliases = data.merchantAliases.entries.sortedBy { it.value.lowercase() }.map { it.key to it.value }
    var adding by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<String?>(null) }

    ScreenScaffold(
        title = "Rules & renames",
        onBack = onBack,
        floatingActionButton = {
            FloatingActionButton(onClick = { adding = true }, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                Icon(Icons.Filled.Add, "Add rule")
            }
        }
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                Footnote("When a payment's name or SMS contains a keyword, it always goes to that category. Rules are created when you change a category, or add one with +.")
            }
            item {
                Section("Category rules") {
                    if (rules.isEmpty()) {
                        Group { EmptyState(Icons.AutoMirrored.Outlined.Rule, "No rules yet", "Change a transaction's category to create one.") }
                    } else Group {
                        rules.forEachIndexed { index, (keyword, category) ->
                            if (index > 0) GroupDivider(inset = 64.dp)
                            RuleRow(
                                leading = { CategoryIcon(category, 36.dp) },
                                title = "\"$keyword\"",
                                subtitle = "${category.displayName} · ${Ledger.countMatches(data, keyword, category)} transactions",
                                onRemove = { deleting = keyword }
                            )
                        }
                    }
                }
            }
            if (aliases.isNotEmpty()) item {
                Section("Renamed merchants") {
                    Group {
                        aliases.forEachIndexed { index, (original, renamed) ->
                            if (index > 0) GroupDivider()
                            RuleRow(leading = null, title = renamed, subtitle = "was \"$original\"", onRemove = { onRemoveAlias(original) })
                        }
                    }
                    Footnote("Removing a rename only affects new messages; existing transactions keep their name.")
                }
            }
        }
    }

    if (adding) {
        var keyword by remember { mutableStateOf("") }
        var category by remember { mutableStateOf(SpendingCategory.FOOD_DINING) }
        var applyAll by remember { mutableStateOf(true) }
        val valid = CategoryClassifier.normalizeKeyword(keyword).length >= CategoryClassifier.MIN_KEYWORD_LENGTH
        AlertDialog(
            onDismissRequest = { adding = false },
            title = { Text("New rule") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    OutlinedTextField(
                        value = keyword,
                        onValueChange = { keyword = it },
                        label = { Text("Keyword, e.g. swiggy or rahul") },
                        supportingText = { Text(if (valid) "Matches ${Ledger.countMatches(data, keyword, category)} existing" else "At least 3 letters") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    DropdownField("Category", category, SpendingCategory.entries, { it.displayName }, { category = it })
                    CheckRow(applyAll, { applyAll = it }, "Also update past transactions")
                }
            },
            confirmButton = { TextButton(enabled = valid, onClick = { onAddRule(keyword, category, applyAll); adding = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } }
        )
    }
    deleting?.let { keyword ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete rule?") },
            text = { Text("New payments with \"$keyword\" will be categorised automatically again. Existing transactions keep their category.") },
            confirmButton = { TextButton(onClick = { onRemoveRule(keyword); deleting = null }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun RuleRow(leading: (@Composable () -> Unit)?, title: String, subtitle: String, onRemove: () -> Unit) {
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().padding(start = Spacing.lg, end = Spacing.xs, top = Spacing.sm, bottom = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leading != null) {
            leading()
            androidx.compose.foundation.layout.Spacer(Modifier.padding(start = Spacing.md))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onRemove) { Icon(Icons.Outlined.Close, "Remove", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
