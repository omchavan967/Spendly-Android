package com.spendly.app.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.spendly.app.MainActivity
import com.spendly.app.R
import com.spendly.app.data.BudgetAlerts
import com.spendly.app.data.TransactionRecord
import com.spendly.app.ui.formatMoney

/** Local notifications only. Amounts and merchants are hidden on the lock screen. */
object Notifier {
    private const val CHANNEL_BUDGETS = "budgets"
    private const val CHANNEL_TRANSACTIONS = "transactions"

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL_BUDGETS, "Budget alerts", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "When spending crosses a budget threshold"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
        })
        manager.createNotificationChannel(NotificationChannel(CHANNEL_TRANSACTIONS, "Logged transactions", NotificationManager.IMPORTANCE_LOW).apply {
            description = "When a bank SMS is recorded automatically"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PRIVATE
        })
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun budgetAlert(context: Context, alert: BudgetAlerts.Alert) {
        val title = if (alert.threshold >= 100) "${alert.budget.title} budget exceeded" else "${alert.budget.title} budget at ${alert.threshold}%"
        val text = "Spent ${formatMoney(alert.spent)} of ${formatMoney(alert.budget.limit)} this month"
        post(context, CHANNEL_BUDGETS, alert.budget.id.hashCode(), title, text, "Budget update")
    }

    fun transactionLogged(context: Context, record: TransactionRecord) {
        val verb = if (record.isInflow) "Received" else "Spent"
        val title = "$verb ${formatMoney(record.amount)}"
        val text = if (record.needsReview) "${record.displayName} · tap to review" else record.displayName
        post(context, CHANNEL_TRANSACTIONS, record.id.hashCode(), title, text, "New transaction logged")
    }

    private fun post(context: Context, channel: String, id: Int, title: String, text: String, publicTitle: String) {
        if (!canNotify(context)) return
        val intent = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val publicVersion = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_spendly)
            .setContentTitle(publicTitle)
            .build()
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_spendly)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(intent)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (_: SecurityException) {
            // Permission was revoked between the check and the call.
        }
    }
}
