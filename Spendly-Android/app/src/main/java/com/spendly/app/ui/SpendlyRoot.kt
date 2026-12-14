@file:OptIn(ExperimentalMaterial3Api::class)

package com.spendly.app.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.spendly.app.MainViewModel
import com.spendly.app.ui.screens.AccountsScreen
import com.spendly.app.ui.screens.AnalyticsScreen
import com.spendly.app.ui.screens.BudgetsScreen
import com.spendly.app.ui.screens.CsvMappingScreen
import com.spendly.app.ui.screens.EditTransactionScreen
import com.spendly.app.ui.screens.HomeScreen
import com.spendly.app.ui.screens.ImportScreen
import com.spendly.app.ui.screens.OnboardingScreen
import com.spendly.app.ui.screens.PrivacyScreen
import com.spendly.app.ui.screens.RecurringScreen
import com.spendly.app.ui.screens.ReviewScreen
import com.spendly.app.ui.screens.RulesScreen
import com.spendly.app.ui.screens.SettingsScreen
import com.spendly.app.ui.screens.TransactionDetailScreen
import com.spendly.app.ui.screens.TransactionsScreen
import com.spendly.app.ui.theme.Spacing

object Routes {
    const val HOME = "home"
    const val TRANSACTIONS = "transactions"
    const val ANALYTICS = "analytics"
    const val BUDGETS = "budgets"
    const val SETTINGS = "settings"
    const val IMPORT = "import"
    const val REVIEW = "review"
    const val RECURRING = "recurring"
    const val ACCOUNTS = "accounts"
    const val PRIVACY = "privacy"
    const val CSV = "csv"
    const val RULES = "rules"
    const val ADD = "edit"
    fun detail(id: String) = "detail/$id"
    fun edit(id: String) = "edit?id=$id"
}

private data class Tab(val route: String, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, "Home", Icons.Outlined.Home, Icons.Filled.Home),
    Tab(Routes.TRANSACTIONS, "Transactions", Icons.AutoMirrored.Outlined.ReceiptLong, Icons.AutoMirrored.Filled.ReceiptLong),
    Tab(Routes.BUDGETS, "Budgets", Icons.Outlined.Savings, Icons.Filled.Savings),
    Tab(Routes.ANALYTICS, "Analytics", Icons.Outlined.PieChart, Icons.Filled.PieChart),
    Tab(Routes.SETTINGS, "Settings", Icons.Outlined.Settings, Icons.Filled.Settings)
)

/** Asks the phone to verify the user (biometrics or screen lock) before a sensitive action. */
typealias Authenticator = (title: String, onSuccess: () -> Unit) -> Unit

@Composable
fun SpendlyRoot(isLocked: Boolean, onUnlock: () -> Unit, authenticate: Authenticator, deviceSecure: () -> Boolean) {
    val vm: MainViewModel = viewModel()
    val data by vm.data.collectAsState()

    if (isLocked) {
        LockScreen(onUnlock)
        return
    }
    if (!data.settings.onboardingComplete) {
        OnboardingScreen(vm)
        return
    }

    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(Unit) {
        vm.storageWarning?.let { snackbar.showSnackbar(it) }
        vm.upgradeMessage?.let { snackbar.showSnackbar(it, withDismissAction = true, duration = SnackbarDuration.Long) }
    }

    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val showTabs = tabs.any { it.route == route }

    Scaffold(
        bottomBar = {
            if (showTabs) SpendlyNavigationBar(selected = route) { target ->
                nav.navigate(target) {
                    popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { padding ->
        NavHost(
            nav,
            startDestination = Routes.HOME,
            modifier = Modifier.padding(padding),
            enterTransition = { fadeIn(tween(180)) },
            exitTransition = { fadeOut(tween(120)) },
            popEnterTransition = { fadeIn(tween(180)) },
            popExitTransition = { fadeOut(tween(120)) }
        ) {
            val back: () -> Unit = { nav.popBackStack() }
            composable(Routes.HOME) { HomeScreen(vm, nav) }
            composable(Routes.TRANSACTIONS) { TransactionsScreen(vm, nav) }
            composable(Routes.BUDGETS) { BudgetsScreen(vm) }
            composable(Routes.ANALYTICS) { AnalyticsScreen(vm, nav) }
            composable(Routes.SETTINGS) { SettingsScreen(vm, nav, authenticate, deviceSecure) }
            composable(Routes.IMPORT) { ImportScreen(vm, nav) }
            composable(Routes.REVIEW) { ReviewScreen(vm, nav) }
            composable(Routes.RECURRING) { RecurringScreen(vm, back) }
            composable(Routes.ACCOUNTS) { AccountsScreen(vm, back) }
            composable(Routes.PRIVACY) { PrivacyScreen(back) }
            composable(Routes.CSV) { CsvMappingScreen(vm, back) }
            composable(Routes.RULES) { RulesScreen(vm, back) }
            composable("detail/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) {
                TransactionDetailScreen(vm, nav, it.arguments?.getString("id").orEmpty())
            }
            composable("edit?id={id}", arguments = listOf(navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null })) {
                EditTransactionScreen(vm, back, it.arguments?.getString("id"))
            }
        }
    }
}

/** Five destinations; filled icon marks the current one. Flat, separated from content by a hairline. */
@Composable
fun SpendlyNavigationBar(selected: String?, onSelect: (String) -> Unit) {
    Column {
        HorizontalDivider(thickness = 0.8.dp, color = MaterialTheme.colorScheme.outlineVariant)
        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, tonalElevation = 0.dp) {
            tabs.forEach { tab ->
                val isSelected = selected == tab.route
                NavigationBarItem(
                    selected = isSelected,
                    onClick = { onSelect(tab.route) },
                    icon = { Icon(if (isSelected) tab.selectedIcon else tab.icon, contentDescription = null) },
                    label = {
                        Text(
                            tab.label,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Visible,
                            textAlign = TextAlign.Center
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
        }
    }
}

/**
 * Standard screen frame. Tab screens have no back arrow; inner screens pass [onBack].
 * The top bar shares the background colour and only tints slightly once content scrolls under it.
 */
@Composable
fun ScreenScaffold(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            )
        },
        floatingActionButton = floatingActionButton,
        bottomBar = bottomBar,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = if (onBack != null) WindowInsets.navigationBars else WindowInsets(0, 0, 0, 0),
        content = content
    )
}

@Composable
private fun LockScreen(onUnlock: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().padding(Spacing.xxl),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(Spacing.lg))
            Text("Spendly is locked", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(Spacing.sm))
            Text(
                "Unlock to see your finances.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(Spacing.xl))
            Button(onClick = onUnlock) { Text("Unlock") }
        }
    }
}
