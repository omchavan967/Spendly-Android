package com.spendly.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.spendly.app.data.BudgetStatus
import com.spendly.app.data.TransactionRecord
import com.spendly.app.ui.formatMoney
import com.spendly.app.ui.relativeDayLabel
import com.spendly.app.ui.theme.ExpenseRed
import com.spendly.app.ui.theme.GroupShape
import com.spendly.app.ui.theme.MoneyStyle
import com.spendly.app.ui.theme.Spacing
import com.spendly.app.ui.theme.WarningAmber
import com.spendly.app.ui.theme.categoryColor
import com.spendly.app.ui.theme.categoryIcon
import com.spendly.app.ui.theme.incomeColor
import com.spendly.core.PaymentMethod
import com.spendly.core.SpendingCategory
import com.spendly.core.TransactionStatus

// region Layout primitives

/** A titled block of content. The title row sits outside the grouped surface, iOS/Material-list style. */
@Composable
fun Section(
    title: String?,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier.fillMaxWidth().padding(top = Spacing.xl)) {
        if (title != null) {
            Row(
                Modifier.fillMaxWidth().padding(start = Spacing.gutter + Spacing.xs, end = Spacing.sm).heightIn(min = 36.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                if (actionLabel != null && onAction != null) {
                    TextButton(onClick = onAction) { Text(actionLabel, style = MaterialTheme.typography.labelLarge) }
                }
            }
        }
        content()
    }
}

/** The single container style: flat, rounded, no border or shadow. */
@Composable
fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = Spacing.gutter),
        shape = GroupShape,
        color = MaterialTheme.colorScheme.surfaceContainerLowest
    ) {
        Column(content = content)
    }
}

/** Divider between rows inside a [Group]; [inset] lines it up with the row text. */
@Composable
fun GroupDivider(inset: Dp = Spacing.lg) {
    HorizontalDivider(Modifier.padding(start = inset), thickness = 0.8.dp, color = MaterialTheme.colorScheme.outlineVariant)
}

/** Standard tappable row: optional leading icon, title + subtitle, optional trailing content, chevron when navigable. */
@Composable
fun ListRow(
    title: String,
    subtitle: String? = null,
    leadingIcon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
    showChevron: Boolean = onClick != null,
    titleColor: Color = Color.Unspecified,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 56.dp)
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leadingIcon != null) {
            Icon(leadingIcon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(Spacing.lg))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = titleColor)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        trailing()
        if (showChevron) {
            Spacer(Modifier.width(Spacing.xs))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline)
        }
    }
}

/** Slim notice row for things that need attention (review queue, sync off). */
@Composable
fun Notice(icon: ImageVector, text: String, tint: Color, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.gutter),
        shape = GroupShape,
        color = tint.copy(alpha = 0.10f)
    ) {
        Row(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.md), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, Modifier.size(20.dp), tint = tint)
            Spacer(Modifier.width(Spacing.md))
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = tint)
        }
    }
}

/** Small muted explanatory text under a group. */
@Composable
fun Footnote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(horizontal = Spacing.gutter + Spacing.xs, vertical = Spacing.sm),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

// endregion

// region Finance components

@Composable
fun CategoryIcon(category: SpendingCategory, size: Dp = 40.dp) {
    val color = categoryColor(category)
    Box(Modifier.size(size).clip(CircleShape).background(color.copy(alpha = 0.13f)), contentAlignment = Alignment.Center) {
        Icon(categoryIcon(category), contentDescription = category.displayName, Modifier.size(size * 0.5f), tint = color)
    }
}

/** "+₹65,000" in green for money in, "₹1,299" for money out, struck through when it didn't count. */
@Composable
fun AmountText(record: TransactionRecord, style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.bodyLarge) {
    val inactive = !record.status.countsTowardsTotals
    Text(
        (if (record.isInflow) "+" else "") + formatMoney(record.amount),
        style = style.merge(MoneyStyle),
        fontWeight = FontWeight.SemiBold,
        color = when {
            inactive -> MaterialTheme.colorScheme.onSurfaceVariant
            record.isInflow -> incomeColor()
            else -> MaterialTheme.colorScheme.onSurface
        },
        textDecoration = if (inactive) TextDecoration.LineThrough else null,
        maxLines = 1
    )
}

/** One-line status tag shown in the row subtitle (at most one per row). */
private fun TransactionRecord.tag(): Pair<String, Color>? = when {
    isPossibleDuplicate -> "Possible duplicate" to WarningAmber
    needsReview -> "Review" to WarningAmber
    status == TransactionStatus.FAILED || status == TransactionStatus.REVERSED -> status.displayName to ExpenseRed
    status == TransactionStatus.PENDING || status == TransactionStatus.REFUNDED -> status.displayName to WarningAmber
    isRecurring -> "Recurring" to Color.Unspecified
    else -> null
}

/** Transaction list row: icon · name · category and date · amount. Fixed height so lists scan evenly. */
@Composable
fun TransactionRow(record: TransactionRecord, onClick: () -> Unit, showDate: Boolean = true) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val tag = record.tag()
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 64.dp).padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CategoryIcon(record.category)
        Spacer(Modifier.width(Spacing.md))
        Column(Modifier.weight(1f)) {
            Text(
                record.displayName,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val subtitle = buildAnnotatedString {
                // Date (in mixed lists), then the status tag if any — otherwise the category / payment method.
                if (showDate) append(relativeDayLabel(record.date.toLocalDate()) + " · ")
                if (tag != null) {
                    withStyle(SpanStyle(color = if (tag.second == Color.Unspecified) muted else tag.second, fontWeight = FontWeight.Medium)) { append(tag.first) }
                } else {
                    append(record.category.displayName)
                    if (!showDate && record.paymentMethod != PaymentMethod.UNKNOWN) append(" · ${record.paymentMethod.displayName}")
                }
            }
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(Spacing.sm))
        AmountText(record)
    }
}

/** Thin rounded progress bar. */
@Composable
fun ThinProgress(progress: Float, color: Color, modifier: Modifier = Modifier, height: Dp = 6.dp) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(modifier.fillMaxWidth().height(height)) {
        val radius = CornerRadius(size.height / 2, size.height / 2)
        drawRoundRect(track, cornerRadius = radius)
        val width = size.width * progress.coerceIn(0f, 1f)
        if (width > 0f) drawRoundRect(color, size = Size(maxOf(width, size.height), size.height), cornerRadius = radius)
    }
}

fun budgetColor(progress: Double, normal: Color): Color = when {
    progress >= 1.0 -> ExpenseRed
    progress >= 0.8 -> WarningAmber
    else -> normal
}

/** Category budget row: icon, name, spent of limit, thin bar. */
@Composable
fun BudgetRow(status: BudgetStatus, onClick: () -> Unit) {
    val progress = status.progress
    val color = budgetColor(progress, MaterialTheme.colorScheme.primary)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        status.budget.category?.let { CategoryIcon(it, 36.dp) }
        if (status.budget.category != null) Spacer(Modifier.width(Spacing.md))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(status.budget.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Text(
                    if (progress >= 1.0) "Over by ${formatMoney(status.spent - status.budget.limit, false)}" else "${formatMoney(status.remaining, false)} left",
                    style = MaterialTheme.typography.bodyMedium.merge(MoneyStyle),
                    color = if (progress >= 1.0) ExpenseRed else MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(Modifier.height(Spacing.sm))
            ThinProgress(progress.toFloat(), color)
            Spacer(Modifier.height(Spacing.xs))
            Text(
                "${formatMoney(status.spent, false)} of ${formatMoney(status.budget.limit, false)}",
                style = MaterialTheme.typography.bodySmall.merge(MoneyStyle),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Label above a value, used in compact summary rows. */
@Composable
fun Stat(label: String, value: String, modifier: Modifier = Modifier, valueColor: Color = Color.Unspecified, alignEnd: Boolean = false) {
    Column(modifier, horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(
            value,
            style = MaterialTheme.typography.titleMedium.merge(MoneyStyle),
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Category share row with a proportional bar (replaces pie-chart legends). */
@Composable
fun CategoryShareRow(category: SpendingCategory, amount: java.math.BigDecimal, share: Double, onClick: (() -> Unit)? = null, showBar: Boolean = true) {
    if (!showBar) {
        Row(
            Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = Spacing.lg, vertical = Spacing.md),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CategoryIcon(category, 36.dp)
            Spacer(Modifier.width(Spacing.md))
            Text(category.displayName, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${(share * 100).toInt()}%",
                Modifier.padding(end = Spacing.md),
                style = MaterialTheme.typography.bodySmall.merge(MoneyStyle),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(formatMoney(amount, false), style = MaterialTheme.typography.bodyLarge.merge(MoneyStyle), fontWeight = FontWeight.Medium)
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CategoryIcon(category, 36.dp)
        Spacer(Modifier.width(Spacing.md))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(category.displayName, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(formatMoney(amount, false), style = MaterialTheme.typography.bodyLarge.merge(MoneyStyle), fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ThinProgress(share.toFloat(), categoryColor(category), Modifier.weight(1f), height = 4.dp)
                Text(
                    "${(share * 100).toInt()}%",
                    Modifier.width(44.dp),
                    style = MaterialTheme.typography.bodySmall.merge(MoneyStyle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End
                )
            }
        }
    }
}

/** One horizontal bar split by category share. */
@Composable
fun StackedShareBar(slices: List<Pair<Float, Color>>, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp))) {
        drawRect(track)
        val total = slices.sumOf { it.first.toDouble() }.toFloat()
        if (total <= 0f) return@Canvas
        var x = 0f
        val gap = 2.dp.toPx()
        slices.forEach { (value, color) ->
            val w = size.width * value / total
            drawRect(color, topLeft = Offset(x, 0f), size = Size((w - gap).coerceAtLeast(1f), size.height))
            x += w
        }
    }
}

// endregion

// region States

@Composable
fun EmptyState(icon: ImageVector, title: String, message: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Spacing.xxl, vertical = Spacing.xxl), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.outline)
        Spacer(Modifier.height(Spacing.md))
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(Spacing.xs))
        Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(Spacing.sm))
            TextButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@Composable
fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = Spacing.lg, vertical = Spacing.md), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.42f))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.58f), textAlign = TextAlign.End)
    }
}

// endregion

// region Charts

/** Vertical bar chart with a highlighted bar (e.g. today). */
@Composable
fun BarChart(values: List<Float>, labels: List<String>, modifier: Modifier = Modifier, highlight: Int? = null, height: Dp = 140.dp) {
    val primary = MaterialTheme.colorScheme.primary
    val muted = primary.copy(alpha = 0.28f)
    val grid = MaterialTheme.colorScheme.outlineVariant
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            drawLine(grid, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 1.dp.toPx())
            if (values.isEmpty()) return@Canvas
            val max = values.maxOrNull()?.takeIf { it > 0f } ?: 1f
            val slot = size.width / values.size
            val barWidth = (slot * 0.56f).coerceIn(2f, 28.dp.toPx())
            values.forEachIndexed { index, value ->
                if (value <= 0f) return@forEachIndexed
                val barHeight = ((value / max) * (size.height - 4.dp.toPx())).coerceAtLeast(3.dp.toPx())
                drawRoundRect(
                    color = if (highlight == null || index == highlight) primary else muted,
                    topLeft = Offset(index * slot + (slot - barWidth) / 2, size.height - barHeight),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(barWidth / 3, barWidth / 3)
                )
            }
        }
        if (labels.isNotEmpty()) {
            Row(Modifier.fillMaxWidth().padding(top = Spacing.xs)) {
                labels.forEach { label ->
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Visible,
                            modifier = Modifier.wrapContentWidth(unbounded = true)
                        )
                    }
                }
            }
        }
    }
}

// endregion

/** Kept for screens that build their own row spacing. */
val RowSpacing = Arrangement.spacedBy(Spacing.sm)
