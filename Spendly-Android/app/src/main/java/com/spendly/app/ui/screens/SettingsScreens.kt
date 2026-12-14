@file:OptIn(ExperimentalMaterial3Api::class)

package com.spendly.app.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Rule
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.CopyAll
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.CurrencyRupee
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Sms
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.spendly.app.BuildConfig
import com.spendly.app.MainViewModel
import com.spendly.app.ScanState
import com.spendly.app.data.Account
import com.spendly.app.data.AppData
import com.spendly.app.data.ThemeMode
import com.spendly.app.notifications.Notifier
import com.spendly.app.sms.SmsReader
import com.spendly.app.ui.Authenticator
import com.spendly.app.ui.Routes
import com.spendly.app.ui.ScreenScaffold
import com.spendly.app.ui.components.EmptyState
import com.spendly.app.ui.components.Footnote
import com.spendly.app.ui.components.Group
import com.spendly.app.ui.components.GroupDivider
import com.spendly.app.ui.components.ListRow
import com.spendly.app.ui.components.Section
import com.spendly.app.ui.formatDateTime
import com.spendly.app.ui.theme.Spacing
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZonedDateTime

// region Settings

/** Numbers shown before a duplicate cleanup runs. */
data class DuplicatePreview(val copies: Int, val groups: Int, val uncertain: Int)

/** Every action the Settings screen can trigger; keeps the screen itself free of Android plumbing. */
class SettingsActions(
    val onNavigate: (String) -> Unit = {},
    val onAppLock: (Boolean) -> Unit = {},
    val onHideContent: (Boolean) -> Unit = {},
    val onNotifyLogged: (Boolean) -> Unit = {},
    val onBudgetAlerts: (Boolean) -> Unit = {},
    val onTheme: (ThemeMode) -> Unit = {},
    val onExportCsv: () -> Unit = {},
    val onBackup: () -> Unit = {},
    val onRestore: () -> Unit = {},
    val onDeleteAll: () -> Unit = {},
    val onOpenAppSettings: () -> Unit = {},
    /** Counts what a duplicate cleanup would do, without changing anything. */
    val previewDuplicates: () -> DuplicatePreview = { DuplicatePreview(0, 0, 0) },
    val onRemoveDuplicates: () -> Unit = {},
    val onUndoCleanup: () -> Unit = {},
    val onLoadSample: () -> Unit = {}
)

@Composable
fun SettingsScreen(vm: MainViewModel, nav: NavHostController, authenticate: Authenticator, deviceSecure: () -> Boolean) {
    val data by vm.data.collectAsState()
    val context = LocalContext.current

    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.updateSettings { it.copy(budgetAlerts = true) } else vm.toast("Notifications are off for Spendly in system settings.")
    }
    val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> uri?.let(vm::exportCsv) }
    val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let(vm::exportBackup) }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::restoreBackup) }

    SettingsContent(
        data = data,
        budgetAlertsOn = data.settings.budgetAlerts && Notifier.canNotify(context),
        hasSmsAccess = SmsReader.hasReadPermission(context) || SmsReader.hasReceivePermission(context),
        isDebug = BuildConfig.DEBUG,
        version = BuildConfig.VERSION_NAME,
        actions = SettingsActions(
            onNavigate = { nav.navigate(it) },
            onAppLock = { on ->
                if (on && !deviceSecure()) vm.toast("Set a screen lock (PIN, pattern or password) on your phone first.")
                else authenticate(if (on) "Turn on app lock" else "Turn off app lock") { vm.updateSettings { it.copy(appLockEnabled = on) } }
            },
            onHideContent = { on -> vm.updateSettings { it.copy(blockScreenshots = on) } },
            onNotifyLogged = { on -> vm.updateSettings { it.copy(notifyOnAutoLog = on) } },
            onBudgetAlerts = { on ->
                if (on && !Notifier.canNotify(context) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else vm.updateSettings { it.copy(budgetAlerts = on) }
            },
            onTheme = { mode -> vm.updateSettings { it.copy(theme = mode) } },
            onExportCsv = { exportCsv.launch("spendly-${LocalDate.now()}.csv") },
            onBackup = { exportBackup.launch("spendly-backup-${LocalDate.now()}.json") },
            onRestore = { restore.launch(arrayOf("application/json", "*/*")) },
            onDeleteAll = { authenticate("Confirm delete all data") { vm.deleteAll() } },
            onOpenAppSettings = {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
            },
            onLoadSample = vm::loadSampleData,
            previewDuplicates = {
                val preview = vm.previewDuplicates()
                DuplicatePreview(preview.removed.size, preview.groups, preview.flagged)
            },
            onRemoveDuplicates = vm::cleanupDuplicates,
            onUndoCleanup = vm::undoDuplicateCleanup
        )
    )
}

@Composable
fun SettingsContent(data: AppData, budgetAlertsOn: Boolean, hasSmsAccess: Boolean, isDebug: Boolean, version: String, actions: SettingsActions) {
    val settings = data.settings
    var confirmDelete by remember { mutableStateOf(false) }
    var themeDialog by remember { mutableStateOf(false) }
    var duplicatePreview by remember { mutableStateOf<DuplicatePreview?>(null) }
    var confirmUndo by remember { mutableStateOf(false) }

    ScreenScaffold(title = "Settings") { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = Spacing.xxl)) {
            item {
                Section("Data sources", modifier = Modifier.padding(top = 0.dp)) {
                    Group {
                        ListRow("SMS sync & import", if (settings.smsSync && hasSmsAccess) "On · bank SMS are logged automatically" else "Off", Icons.Outlined.Sms, onClick = { actions.onNavigate(Routes.IMPORT) })
                        GroupDivider(inset = 54.dp)
                        ListRow("Accounts & cards", "${data.accounts.size} found in your messages", Icons.Outlined.CreditCard, onClick = { actions.onNavigate(Routes.ACCOUNTS) })
                        GroupDivider(inset = 54.dp)
                        ListRow(
                            "Rules & renames",
                            "${data.merchantCategories.size} category rule${if (data.merchantCategories.size == 1) "" else "s"} · ${data.merchantAliases.size} renamed",
                            Icons.AutoMirrored.Outlined.Rule,
                            onClick = { actions.onNavigate(Routes.RULES) }
                        )
                    }
                }
            }
            item {
                Section("Security") {
                    Group {
                        ListRow("App lock", "Fingerprint, face or screen lock", Icons.Outlined.Fingerprint) {
                            Switch(checked = settings.appLockEnabled, onCheckedChange = actions.onAppLock)
                        }
                        GroupDivider(inset = 54.dp)
                        ListRow("Hide app content", "Block screenshots and recent-apps preview", Icons.Outlined.VisibilityOff) {
                            Switch(checked = settings.blockScreenshots, onCheckedChange = actions.onHideContent)
                        }
                    }
                }
            }
            item {
                Section("Notifications") {
                    Group {
                        ListRow("Budget alerts", "When spending reaches your limits", Icons.Outlined.Notifications) {
                            Switch(checked = budgetAlertsOn, onCheckedChange = actions.onBudgetAlerts)
                        }
                        GroupDivider(inset = 54.dp)
                        ListRow("New transaction alerts", "Lock screen hides the amount", Icons.Outlined.Sms) {
                            Switch(checked = settings.notifyOnAutoLog, onCheckedChange = actions.onNotifyLogged)
                        }
                    }
                }
            }
            item {
                Section("Appearance") {
                    Group {
                        ListRow("Theme", settings.theme.displayName, Icons.Outlined.DarkMode, onClick = { themeDialog = true })
                        GroupDivider(inset = 54.dp)
                        ListRow("Currency", "Indian Rupee (₹)", Icons.Outlined.CurrencyRupee)
                    }
                }
            }
            item {
                Section("Your data") {
                    Group {
                        ListRow("Remove duplicates", "Scan all transactions for copies", Icons.Outlined.CopyAll, onClick = { duplicatePreview = actions.previewDuplicates() })
                        if (settings.cleanupSnapshotAt > 0) {
                            GroupDivider(inset = 54.dp)
                            ListRow(
                                "Undo duplicate cleanup",
                                "Backup from ${formatDateTime(java.time.LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(settings.cleanupSnapshotAt), java.time.ZoneId.systemDefault()))}",
                                Icons.Outlined.Restore,
                                onClick = { confirmUndo = true }
                            )
                        }
                        GroupDivider(inset = 54.dp)
                        ListRow("Export CSV", "For Excel or Google Sheets", Icons.Outlined.TableChart, onClick = actions.onExportCsv)
                        GroupDivider(inset = 54.dp)
                        ListRow("Back up", "Save a file you can restore later", Icons.Outlined.Backup, onClick = actions.onBackup)
                        GroupDivider(inset = 54.dp)
                        ListRow("Restore backup", "Add transactions from a backup file", Icons.Outlined.Restore, onClick = actions.onRestore)
                        GroupDivider(inset = 54.dp)
                        ListRow(
                            "Delete all data",
                            null,
                            Icons.Outlined.DeleteForever,
                            onClick = { confirmDelete = true },
                            showChevron = false,
                            titleColor = MaterialTheme.colorScheme.error
                        )
                    }
                    Footnote("Exported files aren't encrypted. Keep them private and delete them when you're done.")
                }
            }
            item {
                Section("About") {
                    Group {
                        ListRow("Privacy", "How your data stays on this phone", Icons.Outlined.PrivacyTip, onClick = { actions.onNavigate(Routes.PRIVACY) })
                        if (hasSmsAccess) {
                            GroupDivider(inset = 54.dp)
                            ListRow("App permissions", "Manage or revoke SMS access", Icons.Outlined.Shield, onClick = actions.onOpenAppSettings)
                        }
                        GroupDivider(inset = 54.dp)
                        ListRow("Version", version, Icons.Outlined.Info)
                    }
                }
            }
            if (isDebug) item {
                Section("Developer") {
                    Group { ListRow("Load sample data", "Debug builds only", Icons.Outlined.Science, onClick = actions.onLoadSample) }
                }
            }
        }
    }

    if (themeDialog) {
        AlertDialog(
            onDismissRequest = { themeDialog = false },
            title = { Text("Theme") },
            text = {
                Column {
                    ThemeMode.entries.forEach { mode ->
                        Row(
                            Modifier.fillMaxWidth().clickable { actions.onTheme(mode); themeDialog = false }.padding(vertical = Spacing.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = mode == settings.theme, onClick = { actions.onTheme(mode); themeDialog = false })
                            Text(mode.displayName, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { themeDialog = false }) { Text("Close") } }
        )
    }
    duplicatePreview?.let { preview ->
        val nothing = preview.copies == 0 && preview.uncertain == 0
        AlertDialog(
            onDismissRequest = { duplicatePreview = null },
            title = { Text(if (nothing) "No duplicates found" else "Remove duplicates?") },
            text = {
                Text(
                    when {
                        nothing -> "Every transaction appears only once."
                        preview.copies == 0 -> "No exact copies found. ${preview.uncertain} transaction${if (preview.uncertain == 1) " looks" else "s look"} similar to another one and will be marked for you to review — nothing is deleted."
                        else -> buildString {
                            append("Found ${preview.copies} extra cop${if (preview.copies == 1) "y" else "ies"} of ${preview.groups} transaction${if (preview.groups == 1) "" else "s"} ")
                            append("(same amount, same time and the same payment). The original is kept with its category and details; the copies are deleted. ")
                            if (preview.uncertain > 0) append("${preview.uncertain} more look similar but aren't certain — they'll be marked for review instead. ")
                            append("A backup is saved first, so you can undo this.")
                        }
                    }
                )
            },
            confirmButton = {
                if (nothing) TextButton(onClick = { duplicatePreview = null }) { Text("OK") }
                else TextButton(onClick = { duplicatePreview = null; actions.onRemoveDuplicates() }) {
                    Text(if (preview.copies > 0) "Remove ${preview.copies}" else "Mark for review")
                }
            },
            dismissButton = { if (!nothing) TextButton(onClick = { duplicatePreview = null }) { Text("Cancel") } }
        )
    }
    if (confirmUndo) {
        AlertDialog(
            onDismissRequest = { confirmUndo = false },
            title = { Text("Undo duplicate cleanup?") },
            text = { Text("Your transactions go back to how they were before the last cleanup. Anything recorded since then is kept.") },
            confirmButton = { TextButton(onClick = { confirmUndo = false; actions.onUndoCleanup() }) { Text("Undo cleanup") } },
            dismissButton = { TextButton(onClick = { confirmUndo = false }) { Text("Cancel") } }
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete all data?") },
            text = { Text("Every transaction, budget, account and rule will be permanently erased from this phone. This cannot be undone. Your SMS inbox is not touched.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; actions.onDeleteAll() }) { Text("Delete everything", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } }
        )
    }
}

// endregion

// region Accounts

@Composable
fun AccountsScreen(vm: MainViewModel, onBack: () -> Unit) {
    val data by vm.data.collectAsState()
    AccountsContent(data.accounts, onBack, onSave = vm::saveAccount, onDelete = vm::deleteAccount)
}

@Composable
fun AccountsContent(accounts: List<Account>, onBack: () -> Unit, onSave: (Account) -> Unit, onDelete: (String) -> Unit) {
    var editing by remember { mutableStateOf<Account?>(null) }
    ScreenScaffold(title = "Accounts & cards", onBack = onBack) { padding ->
        if (accounts.isEmpty()) {
            Box(Modifier.padding(padding)) {
                EmptyState(Icons.Outlined.AccountBalance, "No accounts yet", "Accounts are added automatically from the last 4 digits in your bank messages.")
            }
            return@ScreenScaffold
        }
        LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(bottom = Spacing.xxl)) {
            item {
                Group {
                    accounts.forEachIndexed { index, account ->
                        if (index > 0) GroupDivider(inset = 54.dp)
                        ListRow(
                            title = account.title,
                            subtitle = "${account.kind.displayName} · XX${account.lastFour}" + if (account.isOwnAccount) "" else " · not mine",
                            leadingIcon = if (account.kind == com.spendly.app.data.AccountKind.CREDIT_CARD) Icons.Outlined.CreditCard else Icons.Outlined.AccountBalance,
                            onClick = { editing = account },
                            showChevron = false
                        ) {
                            Switch(checked = account.isOwnAccount, onCheckedChange = { onSave(account.copy(isOwnAccount = it)) })
                        }
                    }
                }
                Footnote("Switch on accounts that are yours, so money moved between them counts as a transfer rather than spending or income. Only the last 4 digits are stored.")
            }
        }
    }
    editing?.let { account ->
        var nickname by remember(account.id) { mutableStateOf(account.nickname ?: "") }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("${account.bankName} ••${account.lastFour}") },
            text = {
                Column {
                    OutlinedTextField(value = nickname, onValueChange = { nickname = it }, label = { Text("Nickname, e.g. Salary account") }, singleLine = true)
                    TextButton(onClick = { onDelete(account.id); editing = null }) { Text("Remove account", color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = { TextButton(onClick = { onSave(account.copy(nickname = nickname.ifBlank { null })); editing = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } }
        )
    }
}

// endregion

// region Privacy

private data class PrivacyPoint(val icon: ImageVector, val title: String, val body: String)

private val privacyPoints = listOf(
    PrivacyPoint(Icons.Outlined.CloudOff, "No internet access", "Spendly doesn't have Android's internet permission, so it can't send anything off your phone. No accounts, ads, trackers or analytics."),
    PrivacyPoint(Icons.Outlined.Lock, "Encrypted on your phone", "Your data is stored in Spendly's private storage, encrypted with AES-256. The key lives in the Android Keystore and can't be copied out."),
    PrivacyPoint(Icons.Outlined.Sms, "Only bank messages are read", "Spendly only processes SMS from business senders such as VM-HDFCBK. Messages from people are skipped and OTPs are never stored."),
    PrivacyPoint(Icons.Outlined.Fingerprint, "Locked when you want it", "App lock asks for your fingerprint, face or screen lock. Screenshots and the recent-apps preview are blocked by default."),
    PrivacyPoint(Icons.Outlined.Shield, "Nothing sensitive is kept", "No passwords, UPI PINs, CVVs or card numbers — only the last 4 digits shown in bank messages. Cloud backup is off.")
)

@Composable
fun PrivacyScreen(onBack: () -> Unit) {
    ScreenScaffold(title = "Privacy", onBack = onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = Spacing.xxl)) {
            Group {
                privacyPoints.forEachIndexed { index, point ->
                    if (index > 0) GroupDivider(inset = 54.dp)
                    Row(Modifier.padding(Spacing.lg)) {
                        Icon(point.icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(Spacing.lg))
                        Column {
                            Text(point.title, style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(2.dp))
                            Text(point.body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            Footnote("Uninstalling Spendly or using \"Delete all data\" permanently removes everything. Back up first if you want to keep it.")
        }
    }
}

// endregion

// region Onboarding

@Composable
fun OnboardingScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val pager = rememberPagerState { 3 }
    val scope = rememberCoroutineScope()
    val scan by vm.scan.collectAsState()

    fun finish() = vm.updateSettings { it.copy(onboardingComplete = true) }

    val smsPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result[Manifest.permission.READ_SMS] == true) {
            vm.scanInbox(ZonedDateTime.now().minusMonths(3).toInstant().toEpochMilli())
            if (result[Manifest.permission.RECEIVE_SMS] == true) vm.updateSettings { it.copy(smsSync = true) }
        } else {
            vm.toast("No problem — you can paste messages or import a CSV instead.")
        }
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { finish() }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().padding(horizontal = Spacing.xl, vertical = Spacing.xxl)) {
            HorizontalPager(pager, Modifier.weight(1f)) { page ->
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    when (page) {
                        0 -> OnboardingPage(Icons.Outlined.AccountBalance, "Welcome to Spendly", "Track every rupee automatically from your bank SMS — UPI, cards, ATM, salary and refunds — with budgets and clear insights.")
                        1 -> OnboardingPage(Icons.Outlined.Shield, "Private by design", "No internet access, no account, no ads. Your data is encrypted and never leaves this phone.")
                        else -> {
                            OnboardingPage(
                                Icons.Outlined.Sms,
                                "Read bank SMS?",
                                "Allow SMS access to bring in the last 3 months of bank transactions and log new ones as they arrive. Only bank and payment-app senders are read."
                            )
                            Spacer(Modifier.height(Spacing.xl))
                            when (val state = scan) {
                                ScanState.Scanning -> Text("Reading bank messages…", color = MaterialTheme.colorScheme.primary)
                                is ScanState.Done -> Text("Found ${state.summary.added} transactions", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
                                else -> if (!SmsReader.hasReadPermission(context)) Button(onClick = {
                                    smsPermission.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS))
                                }) { Text("Allow SMS access") }
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    repeat(3) { index ->
                        Box(
                            Modifier.size(if (pager.currentPage == index) 20.dp else 8.dp, 8.dp).clip(CircleShape)
                                .clickable { scope.launch { pager.animateScrollToPage(index) } }
                        ) {
                            Surface(Modifier.fillMaxSize(), color = if (pager.currentPage == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant) {}
                        }
                    }
                }
                if (pager.currentPage < 2) {
                    TextButton(onClick = { finish() }) { Text("Skip") }
                    Button(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }) { Text("Next") }
                } else {
                    Button(onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !Notifier.canNotify(context)) {
                            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else finish()
                    }) { Text(if (SmsReader.hasReadPermission(context)) "Get started" else "Skip for now") }
                }
            }
        }
    }
}

@Composable
private fun OnboardingPage(icon: ImageVector, title: String, body: String) {
    Surface(Modifier.size(80.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(36.dp), tint = MaterialTheme.colorScheme.primary) }
    }
    Spacer(Modifier.height(Spacing.xl))
    Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
    Spacer(Modifier.height(Spacing.md))
    Text(body, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// endregion
