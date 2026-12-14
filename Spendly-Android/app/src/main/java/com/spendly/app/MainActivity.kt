package com.spendly.app

import android.app.Application
import android.app.KeyguardManager
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.spendly.app.data.SpendlyRepository
import com.spendly.app.notifications.Notifier
import com.spendly.app.sms.SmsSync
import com.spendly.app.ui.SpendlyRoot
import com.spendly.app.ui.theme.SpendlyTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class SpendlyApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifier.createChannels(this)
        SpendlyRepository.get(this)
        SmsSync.schedule(this)
    }
}

class MainActivity : FragmentActivity() {
    private val repository by lazy { SpendlyRepository.get(this) }
    private val locked = mutableStateOf(false)
    private var stoppedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val settings = repository.data.value.settings
        applyScreenshotBlocking(settings.blockScreenshots)
        locked.value = settings.appLockEnabled && savedInstanceState?.getBoolean(KEY_UNLOCKED) != true

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                repository.data.map { it.settings.blockScreenshots }.distinctUntilChanged().collect(::applyScreenshotBlocking)
            }
        }

        setContent {
            val data by repository.data.collectAsState()
            SpendlyTheme(data.settings.theme) {
                SpendlyRoot(
                    isLocked = locked.value,
                    onUnlock = { authenticate("Unlock Spendly") { locked.value = false } },
                    authenticate = { title, onSuccess -> authenticate(title, onSuccess) },
                    deviceSecure = ::isDeviceSecure
                )
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_UNLOCKED, !locked.value)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) stoppedAt = SystemClock.elapsedRealtime()
    }

    override fun onStart() {
        super.onStart()
        // Re-lock after the app has been in the background for a while. A short grace period lets the user
        // return from the file picker or a permission dialog without unlocking again.
        val away = stoppedAt > 0 && SystemClock.elapsedRealtime() - stoppedAt > LOCK_GRACE_MS
        if (repository.data.value.settings.appLockEnabled && away) locked.value = true
        // Pick up any bank SMS that arrived while the app was closed (e.g. if battery saver stopped the receiver).
        lifecycleScope.launch {
            try {
                SmsSync.catchUp(applicationContext)
            } catch (error: Exception) {
                android.util.Log.w("MainActivity", "SMS catch-up failed", error)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (locked.value) authenticate("Unlock Spendly") { locked.value = false }
    }

    private fun applyScreenshotBlocking(block: Boolean) {
        // FLAG_SECURE blocks screenshots, screen recording and the preview in the recent-apps screen.
        if (block) window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    private fun isDeviceSecure(): Boolean = getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    private var prompting = false

    /** Fingerprint / face unlock, falling back to the phone's PIN, pattern or password. */
    private fun authenticate(title: String, onSuccess: () -> Unit) {
        if (prompting) return
        if (!isDeviceSecure()) {
            // No screen lock is set on the phone, so there is nothing to verify against.
            onSuccess()
            return
        }
        prompting = true
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                prompting = false
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                prompting = false
            }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setSubtitle("Use your fingerprint, face or screen lock")
                .setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL)
                .build()
        )
    }

    companion object {
        private const val KEY_UNLOCKED = "unlocked"
        private const val LOCK_GRACE_MS = 30_000L
    }
}
