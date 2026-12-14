package com.spendly.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Autorenew
import androidx.compose.material.icons.outlined.Chair
import androidx.compose.material.icons.outlined.DirectionsCar
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.LocalAtm
import androidx.compose.material.icons.outlined.LocalGasStation
import androidx.compose.material.icons.outlined.LocalGroceryStore
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Percent
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Work
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.spendly.app.data.ThemeMode
import com.spendly.core.SpendingCategory

/** Spacing scale used everywhere (dp). */
object Spacing {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    /** Horizontal screen margin. */
    val gutter = 16.dp
}

/** One corner radius for every container, one for small elements. */
val GroupShape = RoundedCornerShape(16.dp)
val SmallShape = RoundedCornerShape(8.dp)

val Teal = Color(0xFF0E8A79)
val IncomeGreen = Color(0xFF178A4F)
val IncomeGreenDark = Color(0xFF5CCB8C)
val ExpenseRed = Color(0xFFC8433F)
val WarningAmber = Color(0xFFB7791F)

private val LightColors = lightColorScheme(
    primary = Teal,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3EFEA),
    onPrimaryContainer = Color(0xFF00201B),
    secondary = Color(0xFF4D6360),
    secondaryContainer = Color(0xFFD3EFEA),
    onSecondaryContainer = Color(0xFF00201B),
    background = Color(0xFFF5F7F6),
    onBackground = Color(0xFF151A19),
    surface = Color(0xFFF5F7F6),
    onSurface = Color(0xFF151A19),
    surfaceVariant = Color(0xFFE4E9E7),
    onSurfaceVariant = Color(0xFF5C6664),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEFF2F1),
    surfaceContainerHigh = Color(0xFFE9EDEC),
    surfaceContainerHighest = Color(0xFFE3E8E6),
    outline = Color(0xFFBFC8C5),
    outlineVariant = Color(0xFFE3E8E6),
    error = ExpenseRed
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF63D2C0),
    onPrimary = Color(0xFF00382F),
    primaryContainer = Color(0xFF0F4A41),
    onPrimaryContainer = Color(0xFFD3EFEA),
    secondary = Color(0xFFB2CCC7),
    secondaryContainer = Color(0xFF1E3C37),
    onSecondaryContainer = Color(0xFFD3EFEA),
    background = Color(0xFF0E1312),
    onBackground = Color(0xFFE2E7E5),
    surface = Color(0xFF0E1312),
    onSurface = Color(0xFFE2E7E5),
    surfaceVariant = Color(0xFF29322F),
    onSurfaceVariant = Color(0xFFA3AEAB),
    // In dark mode grouped sections sit slightly *above* the background.
    surfaceContainerLowest = Color(0xFF171D1C),
    surfaceContainerLow = Color(0xFF171D1C),
    surfaceContainer = Color(0xFF1C2322),
    surfaceContainerHigh = Color(0xFF232B29),
    surfaceContainerHighest = Color(0xFF2B3432),
    outline = Color(0xFF4A5452),
    outlineVariant = Color(0xFF263030),
    error = Color(0xFFFF8A80)
)

private val base = Typography()

/** Restrained type scale: one family, few sizes, semibold for emphasis instead of bold. */
private val SpendlyTypography = base.copy(
    headlineMedium = base.headlineMedium.copy(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
    headlineSmall = base.headlineSmall.copy(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = base.titleLarge.copy(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = base.titleSmall.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = base.bodyLarge.copy(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = base.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = base.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
    labelLarge = base.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.Medium),
    labelMedium = base.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Medium)
)

private val SpendlyShapes = Shapes(
    extraSmall = SmallShape,
    small = SmallShape,
    medium = RoundedCornerShape(12.dp),
    large = GroupShape,
    extraLarge = RoundedCornerShape(24.dp)
)

/** Tabular figures keep amounts aligned in lists. */
val MoneyStyle = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun SpendlyTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = SpendlyTypography,
        shapes = SpendlyShapes,
        content = content
    )
}

@Composable
fun incomeColor(): Color = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) IncomeGreenDark else IncomeGreen

private fun Color.luminance(): Float = 0.2126f * red + 0.7152f * green + 0.0722f * blue

/** Muted category colours (used at low opacity behind the icon, and for chart segments). */
fun categoryColor(category: SpendingCategory): Color = when (category) {
    SpendingCategory.FOOD_DINING -> Color(0xFFE07B39)
    SpendingCategory.SHOPPING -> Color(0xFF7C64D8)
    SpendingCategory.TRAVEL -> Color(0xFF3A7BD5)
    SpendingCategory.FUEL -> Color(0xFFA0612B)
    SpendingCategory.GROCERIES -> Color(0xFF2E9A68)
    SpendingCategory.BILLS_UTILITIES -> Color(0xFFC79A1E)
    SpendingCategory.ENTERTAINMENT -> Color(0xFFD14D7E)
    SpendingCategory.SUBSCRIPTIONS -> Color(0xFFB0457A)
    SpendingCategory.HEALTHCARE -> Color(0xFFD45555)
    SpendingCategory.EDUCATION -> Color(0xFF5A63D6)
    SpendingCategory.RENT -> Color(0xFF2B8FB8)
    SpendingCategory.EMI_LOANS -> Color(0xFF64748B)
    SpendingCategory.INSURANCE -> Color(0xFF16958A)
    SpendingCategory.INVESTMENTS -> Color(0xFF2F8F4E)
    SpendingCategory.TRANSFERS -> Color(0xFF7D8B99)
    SpendingCategory.CASH_WITHDRAWAL -> Color(0xFF6E9A2A)
    SpendingCategory.PERSONAL -> Color(0xFFA56CC8)
    SpendingCategory.HOUSEHOLD -> Color(0xFF94692A)
    SpendingCategory.SALARY -> Color(0xFF178A4F)
    SpendingCategory.INTEREST -> Color(0xFF138075)
    SpendingCategory.REFUNDS -> Color(0xFF1C8AA6)
    SpendingCategory.OTHER_INCOME -> Color(0xFF178A4F)
    SpendingCategory.OTHER -> Color(0xFF8A9491)
}

/** One outlined icon per category, so lists look consistent (no emoji). */
fun categoryIcon(category: SpendingCategory): ImageVector = when (category) {
    SpendingCategory.FOOD_DINING -> Icons.Outlined.Restaurant
    SpendingCategory.SHOPPING -> Icons.Outlined.ShoppingBag
    SpendingCategory.TRAVEL -> Icons.Outlined.DirectionsCar
    SpendingCategory.FUEL -> Icons.Outlined.LocalGasStation
    SpendingCategory.GROCERIES -> Icons.Outlined.LocalGroceryStore
    SpendingCategory.BILLS_UTILITIES -> Icons.AutoMirrored.Outlined.ReceiptLong
    SpendingCategory.ENTERTAINMENT -> Icons.Outlined.Movie
    SpendingCategory.SUBSCRIPTIONS -> Icons.Outlined.Autorenew
    SpendingCategory.HEALTHCARE -> Icons.Outlined.MedicalServices
    SpendingCategory.EDUCATION -> Icons.Outlined.School
    SpendingCategory.RENT -> Icons.Outlined.Home
    SpendingCategory.EMI_LOANS -> Icons.Outlined.AccountBalance
    SpendingCategory.INSURANCE -> Icons.Outlined.Shield
    SpendingCategory.INVESTMENTS -> Icons.Outlined.Insights
    SpendingCategory.TRANSFERS -> Icons.Outlined.SwapHoriz
    SpendingCategory.CASH_WITHDRAWAL -> Icons.Outlined.LocalAtm
    SpendingCategory.PERSONAL -> Icons.Outlined.Spa
    SpendingCategory.HOUSEHOLD -> Icons.Outlined.Chair
    SpendingCategory.SALARY -> Icons.Outlined.Work
    SpendingCategory.INTEREST -> Icons.Outlined.Percent
    SpendingCategory.REFUNDS -> Icons.AutoMirrored.Outlined.Undo
    SpendingCategory.OTHER_INCOME -> Icons.Outlined.Payments
    SpendingCategory.OTHER -> Icons.Outlined.MoreHoriz
}
