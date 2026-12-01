package de.vertragsmanager

import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import de.vertragsmanager.ui.VaultScreen

class MainActivity : FragmentActivity() {
    private val model: VaultViewModel by viewModels()
    private var locked by mutableStateOf(false)
    private var foreground by mutableStateOf(false)
    private var backgroundAt: Long? = null
    private var authenticating = false
    private val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
        BiometricManager.Authenticators.DEVICE_CREDENTIAL

    override fun onCreate(savedInstanceState: Bundle?) {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        locked = model.lockEnabled
        setContent {
            VaultScreen(model, foreground, locked, ::unlock, ::configureLock,
                canLock = BiometricManager.from(this).canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS)
        }
    }

    override fun onStart() {
        super.onStart()
        val elapsed = backgroundAt?.let { SystemClock.elapsedRealtime() - it }
        if (model.lockEnabled && elapsed != null && elapsed >= model.timeoutSeconds * 1000L) locked = true
        foreground = true
        if (locked) window.decorView.post { if (foreground && locked) unlock() }
        else {
            model.start()
            model.reschedule()
        }
    }

    override fun onStop() {
        foreground = false
        backgroundAt = SystemClock.elapsedRealtime()
        super.onStop()
    }

    private fun unlock() = authenticate {
        locked = false
        model.start()
        model.reschedule()
    }

    private fun configureLock(enabled: Boolean, seconds: Int) {
        if (enabled != model.lockEnabled) authenticate { model.security(enabled, seconds) }
        else model.security(enabled, seconds)
    }

    private fun authenticate(success: () -> Unit) {
        if (authenticating || BiometricManager.from(this).canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) return
        authenticating = true
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    authenticating = false
                    success()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    authenticating = false
                }
            })
        try {
            prompt.authenticate(BiometricPrompt.PromptInfo.Builder().setTitle("Vertragsmanager entsperren")
                .setAllowedAuthenticators(authenticators).build())
        } catch (_: IllegalStateException) {
            authenticating = false
        }
    }
}
