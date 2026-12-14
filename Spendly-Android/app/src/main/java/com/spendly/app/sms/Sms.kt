package com.spendly.app.sms

import android.Manifest
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Telephony
import android.util.Log
import androidx.core.content.ContextCompat
import com.spendly.app.data.ImportSummary
import com.spendly.app.data.SpendlyRepository
import com.spendly.app.data.TransactionRecord
import com.spendly.app.notifications.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

data class SmsMessage(val address: String, val body: String, val timestamp: Long)

/**
 * Keeps the ledger in step with the SMS inbox. New messages are logged instantly by [SmsReceiver]; this catch-up
 * reads anything that arrived since the last sync, so messages are not lost when the phone's battery saver
 * stops the receiver. It runs when the app opens and every ~15 minutes in the background.
 * Already-recorded messages are recognised and skipped.
 */
object SmsSync {
    private const val JOB_ID = 4201
    private const val OVERLAP_MS = 15 * 60 * 1000L
    private val FIRST_SYNC_WINDOW_MS = TimeUnit.DAYS.toMillis(30)
    private val lock = Mutex()

    fun isActive(context: Context): Boolean {
        val settings = SpendlyRepository.get(context).data.value.settings
        return settings.smsSync && settings.onboardingComplete && SmsReader.hasReadPermission(context)
    }

    /** Reads inbox messages since the last sync and records new transactions. Returns null when sync is off. */
    suspend fun catchUp(context: Context): Pair<ImportSummary, List<TransactionRecord>>? = lock.withLock {
        if (!isActive(context)) return@withLock null
        val repository = SpendlyRepository.get(context)
        val now = System.currentTimeMillis()
        val last = repository.data.value.settings.lastSmsScanMillis
        val since = if (last > 0) last - OVERLAP_MS else now - FIRST_SYNC_WINDOW_MS
        val messages = withContext(Dispatchers.IO) { SmsReader.readInbox(context, since) }
        repository.ingestSms(messages, markScanTime = now)
    }

    fun schedule(context: Context) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        if (scheduler.getPendingJob(JOB_ID) != null) return
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, SmsSyncJob::class.java))
            .setPeriodic(TimeUnit.MINUTES.toMillis(15))
            .setPersisted(true)
            .build()
        scheduler.schedule(job)
    }
}

/** Periodic background catch-up (see [SmsSync]). Runs entirely on the phone; it never uses the network. */
class SmsSyncJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            try {
                val result = SmsSync.catchUp(applicationContext)
                val settings = SpendlyRepository.get(applicationContext).data.value.settings
                if (result != null && settings.notifyOnAutoLog) {
                    result.second.takeLast(5).forEach { Notifier.transactionLogged(applicationContext, it) }
                }
            } catch (error: Exception) {
                Log.w("SmsSyncJob", "Background sync failed", error)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true
}

object SmsReader {
    fun hasReadPermission(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    fun hasReceivePermission(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED

    /**
     * Banks and payment apps send from alphanumeric sender IDs (e.g. "VM-HDFCBK"). Messages from phone numbers —
     * i.e. personal conversations — are skipped without their text ever being read by the parser.
     */
    fun isBusinessSender(address: String): Boolean = address.any { it.isLetter() }

    /** Reads inbox messages received at or after [sinceMillis], oldest first, from business senders only. */
    fun readInbox(context: Context, sinceMillis: Long): List<SmsMessage> {
        if (!hasReadPermission(context)) return emptyList()
        val projection = arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE)
        val messages = mutableListOf<SmsMessage>()
        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            projection,
            "${Telephony.Sms.DATE} >= ?",
            arrayOf(sinceMillis.toString()),
            "${Telephony.Sms.DATE} ASC"
        )?.use { cursor ->
            val address = cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val body = cursor.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val date = cursor.getColumnIndexOrThrow(Telephony.Sms.DATE)
            while (cursor.moveToNext()) {
                val sender = cursor.getString(address) ?: continue
                if (!isBusinessSender(sender)) continue
                val text = cursor.getString(body) ?: continue
                messages += SmsMessage(sender, text, cursor.getLong(date))
            }
        }
        return messages
    }
}

/**
 * Logs bank SMS the moment they arrive (real-time SMS sync, on by default once SMS access is allowed).
 * Protected by BROADCAST_SMS in the manifest, so only the system can call it.
 */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val repository = SpendlyRepository.get(context)
        val settings = repository.data.value.settings
        if (!settings.smsSync) return

        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val messages = parts.filterNotNull()
            .groupBy { it.originatingAddress.orEmpty() }
            .filterKeys { SmsReader.isBusinessSender(it) }
            .map { (address, pieces) -> SmsMessage(address, pieces.joinToString("") { it.messageBody.orEmpty() }, pieces.first().timestampMillis) }
        if (messages.isEmpty()) return

        val pending = goAsync()
        scope.launch {
            try {
                val (_, inserted) = repository.ingestSms(messages)
                if (settings.notifyOnAutoLog) inserted.forEach { Notifier.transactionLogged(context, it) }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
