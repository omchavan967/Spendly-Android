package com.spendly.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.NightMode
import com.spendly.app.ScanState
import com.spendly.app.data.AppData
import com.spendly.app.data.Budget
import com.spendly.app.data.ImportSummary
import com.spendly.app.data.Ledger
import com.spendly.app.data.SampleData
import com.spendly.app.data.ThemeMode
import com.spendly.app.ui.screens.AnalyticsContent
import com.spendly.app.ui.screens.BudgetsContent
import com.spendly.app.ui.screens.HomeContent
import com.spendly.app.ui.screens.ImportContent
import com.spendly.app.ui.screens.ReviewContent
import com.spendly.app.ui.screens.RulesContent
import com.spendly.app.ui.screens.SettingsActions
import com.spendly.app.ui.screens.SettingsContent
import com.spendly.app.ui.screens.TransactionDetailContent
import com.spendly.app.ui.screens.TransactionsContent
import com.spendly.app.ui.theme.SpendlyTheme
import com.spendly.core.SpendingCategory
import com.spendly.core.TransactionSource
import org.junit.Rule
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

/** Renders the main screens with realistic data so the layout can be reviewed without a phone. */
class ScreenShots {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5, maxPercentDifference = 100.0)

    private val now = LocalDateTime.of(2026, 11, 24, 18, 30)
    private val today: LocalDate = now.toLocalDate()

    private val data: AppData by lazy {
        var d = AppData()
        for ((text, time) in SampleData.messages(now)) d = Ledger.ingest(d, text, null, TransactionSource.SMS, true, time, now).data
        val extra = listOf(
            "ICICI Bank Acct XX9876 debited for Rs 92.00 on 23-Nov-26; SHAIKH FEROZ CH credited. UPI:631807217191. Avl Bal Rs 18,240.50" to now.minusDays(1),
            "Your HDFC Bank A/c XX1234 has been debited by Rs. 640.00 on 24-11-2026 at SWIGGY. Avl Bal Rs 42,315.20" to now.minusHours(2),
            "Rs 450 debited from A/c XX1234 at ZOMATO on 24-11-2026" to now.minusHours(1),
            "Rs 450 debited from A/c XX1234 at ZOMATO on 24-11-2026 order 2" to now.minusMinutes(20)
        )
        for ((text, time) in extra) d = Ledger.ingest(d, text, null, TransactionSource.SMS, true, time, now).data
        d = Ledger.addRule(d, "shaikh feroz", SpendingCategory.GROCERIES, true)
        d = Ledger.renameMerchant(d, "Shaikh Feroz CH", "Feroz Chicken Shop")
        Ledger.refreshRecurringFlags(d)
    }

    private fun shot(name: String, dark: Boolean = false, tabs: String? = null, content: @Composable () -> Unit) {
        paparazzi.unsafeUpdateConfig(
            deviceConfig = DeviceConfig.PIXEL_5.copy(nightMode = if (dark) NightMode.NIGHT else NightMode.NOTNIGHT)
        )
        paparazzi.snapshot(name) {
            SpendlyTheme(if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                if (tabs != null) {
                    Scaffold(bottomBar = { SpendlyNavigationBar(tabs) {} }, containerColor = MaterialTheme.colorScheme.background) { p ->
                        androidx.compose.foundation.layout.Box(Modifier.padding(p)) { content() }
                    }
                } else content()
            }
        }
    }

    @Test fun home() = shot("home", tabs = Routes.HOME) { HomeContent(data, today, syncOn = true) {} }
    @Test fun homeDark() = shot("home_dark", dark = true, tabs = Routes.HOME) { HomeContent(data, today, syncOn = false) {} }
    @Test fun homeEmpty() = shot("home_empty", tabs = Routes.HOME) { HomeContent(AppData(), today, syncOn = false) {} }

    @Test fun homeNarrow() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.NEXUS_5)
        paparazzi.snapshot("home_narrow_360dp") {
            SpendlyTheme(ThemeMode.LIGHT) {
                Scaffold(bottomBar = { SpendlyNavigationBar(Routes.HOME) {} }) { p ->
                    androidx.compose.foundation.layout.Box(Modifier.padding(p)) { HomeContent(data, today, syncOn = true) {} }
                }
            }
        }
    }

    @Test fun homeFull() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.PIXEL_5.copy(screenHeight = 4400))
        paparazzi.snapshot("home_full") { SpendlyTheme(ThemeMode.LIGHT) { HomeContent(data.copy(budgets = listOf(Budget(limit = BigDecimal("40000")))), today, true) {} } }
    }

    @Test fun transactions() = shot("transactions", tabs = Routes.TRANSACTIONS) { TransactionsContent(data, YearMonth.from(today), {}, {}) }

    @Test fun detail() {
        val id = data.transactions.first { it.merchant == "Feroz Chicken Shop" }.id
        shot("detail") { TransactionDetailContent(data, id, {}, {}, {}, {}, {}, { _, _, _ -> }) }
    }

    @Test fun detailReview() {
        val id = data.reviewQueue.first().id
        shot("detail_review") { TransactionDetailContent(data, id, {}, {}, {}, {}, {}, { _, _, _ -> }) }
    }

    @Test fun budgets() {
        val withBudgets = data.copy(budgets = data.budgets + Budget(category = SpendingCategory.ENTERTAINMENT, limit = BigDecimal("800")))
        shot("budgets", tabs = Routes.BUDGETS) { BudgetsContent(withBudgets, today, {}, {}) }
    }

    @Test fun budgetsEmpty() = shot("budgets_empty", tabs = Routes.BUDGETS) { BudgetsContent(data.copy(budgets = emptyList()), today, {}, {}) }

    @Test fun analytics() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.PIXEL_5.copy(screenHeight = 5200))
        paparazzi.snapshot("analytics_full") { SpendlyTheme(ThemeMode.LIGHT) { AnalyticsContent(data, today) {} } }
    }

    @Test fun settings() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.PIXEL_5.copy(screenHeight = 4600))
        paparazzi.snapshot("settings_full") {
            SpendlyTheme(ThemeMode.LIGHT) { SettingsContent(data, budgetAlertsOn = true, hasSmsAccess = true, isDebug = true, version = "1.4.0", actions = SettingsActions()) }
        }
    }

    @Test fun import() {
        paparazzi.unsafeUpdateConfig(deviceConfig = DeviceConfig.PIXEL_5.copy(screenHeight = 3600))
        paparazzi.snapshot("import_full") {
            SpendlyTheme(ThemeMode.LIGHT) {
                ImportContent(
                    data.copy(settings = data.settings.copy(lastSmsScanMillis = 1_764_000_000_000)),
                    ScanState.Done(ImportSummary(added = 12, duplicates = 3, needsReview = 1, scanned = 40)),
                    hasRead = true, hasReceive = true, onBack = {}, onToggleSync = {}, onSyncNow = {}, onScan = {}, onReview = {},
                    onOpenAppInfo = {}, preview = { Ledger.makeParser(data, false).analyze(it) }, onSavePasted = { _, _ -> }, onChooseCsv = {}
                )
            }
        }
    }

    @Test fun analyticsTop() = shot("analytics_top", tabs = Routes.ANALYTICS) { AnalyticsContent(data, today) {} }

    @Test fun review() = shot("review") { ReviewContent(data.reviewQueue, {}, {}, {}, {}, {}, {}) }

    @Test fun rules() = shot("rules") { RulesContent(data, {}, { _, _, _ -> }, {}, {}) }
}
