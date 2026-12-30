package com.aim.mobilebackup

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.aim.mobilebackup.data.auth.OAuthCallbackHandler
import com.aim.mobilebackup.data.state.DiagnosticLog
import com.aim.mobilebackup.data.state.SyncConfigStore
import com.aim.mobilebackup.ui.components.AimMatrixButton
import com.aim.mobilebackup.ui.theme.AimMobileBackupTheme
import com.aim.mobilebackup.ui.theme.AimUiTheme
import com.aim.mobilebackup.ui.theme.LocalMatrixScramblePulse
import com.aim.mobilebackup.ui.theme.LocalMatrixScrambleTick
import com.aim.mobilebackup.worker.WorkManagerHelper
import java.io.File

/**
 * Pure-JVM lifecycle and runtime-toggle state policy for [BiometricLockScreen].
 */
object BiometricLockPolicy {
    /**
     * Re-locks the app whenever the host Activity transitions to `ON_STOP` (backgrounded to
     * Android Recents or screen off), while skipping transient configuration recreations
     * (screen rotation / theme change) and active system `BiometricPrompt` sheets.
     */
    fun shouldRelockOnStop(
        biometricEnabled: Boolean,
        isChangingConfigurations: Boolean,
        isPromptInFlight: Boolean
    ): Boolean {
        return biometricEnabled && !isChangingConfigurations && !isPromptInFlight
    }

    /**
     * Updates the unlocked flag when `biometricEnabled` is toggled at runtime in Settings:
     * - Turning OFF immediately unlocks (`true`).
     * - Turning ON from inside Settings keeps the active foreground session unlocked (`true`)
     *   so the toggle completes smoothly, and arms immediate lock on the next `ON_STOP`.
     */
    fun resolveUnlockedAfterConfigChange(
        previousBiometricEnabled: Boolean,
        newBiometricEnabled: Boolean,
        currentlyUnlocked: Boolean
    ): Boolean {
        return when {
            !newBiometricEnabled -> true
            !previousBiometricEnabled -> true
            else -> currentlyUnlocked
        }
    }
}

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        DiagnosticLog.installCrashHandler(File(filesDir, SyncConfigStore.STATE_DIR_NAME))
        OAuthCallbackHandler.handleRedirectIntent(this, intent)
        val startupConfig = SyncConfigStore(this).loadConfig()
        WorkManagerHelper.ensureInstantWatcherArmed(applicationContext, startupConfig)

        enableEdgeToEdge()
        setContent {
            val configStore = remember { SyncConfigStore(this) }
            val configRevision by SyncConfigStore.configRevision.collectAsState()
            val lifecycleOwner = LocalLifecycleOwner.current

            var liveConfig by remember { mutableStateOf(configStore.loadConfig()) }
            var currentTheme by remember { mutableStateOf(AimUiTheme.fromKey(liveConfig.uiTheme)) }
            var isAppUnlocked by remember { mutableStateOf(!liveConfig.biometricEnabled) }
            var isPromptInFlight by remember { mutableStateOf(false) }
            var globalScrambleTick by remember { mutableIntStateOf(0) }

            LaunchedEffect(configRevision) {
                val previousBiometric = liveConfig.biometricEnabled
                val reloaded = configStore.loadConfig()
                liveConfig = reloaded
                currentTheme = AimUiTheme.fromKey(reloaded.uiTheme)
                isAppUnlocked = BiometricLockPolicy.resolveUnlockedAfterConfigChange(
                    previousBiometricEnabled = previousBiometric,
                    newBiometricEnabled = reloaded.biometricEnabled,
                    currentlyUnlocked = isAppUnlocked
                )
            }

            DisposableEffect(lifecycleOwner, liveConfig.biometricEnabled) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_RESUME -> {
                            isPromptInFlight = false
                        }
                        Lifecycle.Event.ON_STOP -> {
                            if (BiometricLockPolicy.shouldRelockOnStop(
                                    biometricEnabled = liveConfig.biometricEnabled,
                                    isChangingConfigurations = this@MainActivity.isChangingConfigurations,
                                    isPromptInFlight = isPromptInFlight
                                )
                            ) {
                                isAppUnlocked = false
                            }
                        }
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                }
            }

            AimMobileBackupTheme(aimTheme = currentTheme) {
                CompositionLocalProvider(
                    LocalMatrixScramblePulse provides { globalScrambleTick++ },
                    LocalMatrixScrambleTick provides globalScrambleTick
                ) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        if (liveConfig.biometricEnabled && !isAppUnlocked) {
                            BiometricLockGate(
                                onPromptFlightChanged = { isPromptInFlight = it },
                                onUnlocked = { isAppUnlocked = true }
                            )
                        } else {
                            MainNavigation(
                                currentTheme = currentTheme,
                                onThemeChanged = { currentTheme = it }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        OAuthCallbackHandler.handleRedirectIntent(this, intent)
    }
}

fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}

@Composable
fun BiometricLockGate(
    onPromptFlightChanged: (Boolean) -> Unit,
    onUnlocked: () -> Unit
) {
    val context = LocalContext.current
    val activity = context.findFragmentActivity()
    var hasError by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }

    val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
        BiometricManager.Authenticators.DEVICE_CREDENTIAL

    val authenticate = {
        if (activity != null) {
            val canAuth = BiometricManager.from(context).canAuthenticate(authenticators)
            if (canAuth != BiometricManager.BIOMETRIC_SUCCESS &&
                canAuth != BiometricManager.BIOMETRIC_STATUS_UNKNOWN
            ) {
                // Device has no screen lock or biometric hardware enrolled — never brick access.
                onPromptFlightChanged(false)
                onUnlocked()
            } else {
                val executor = ContextCompat.getMainExecutor(context)
                val biometricPrompt = BiometricPrompt(
                    activity,
                    executor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            super.onAuthenticationError(errorCode, errString)
                            onPromptFlightChanged(false)
                            hasError = true
                            errorMessage = errString.toString()
                            Log.e("Biometric", "Auth Error: $errorCode - $errString")
                        }

                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            super.onAuthenticationSucceeded(result)
                            onPromptFlightChanged(false)
                            onUnlocked()
                        }

                        override fun onAuthenticationFailed() {
                            super.onAuthenticationFailed()
                            hasError = true
                            errorMessage = "Authentication failed. Try again."
                        }
                    }
                )

                val promptInfo = BiometricPrompt.PromptInfo.Builder()
                    .setTitle("Unlock A.I.M. Mobile Backup")
                    .setSubtitle("Authenticate to access your delta sync telemetry")
                    .setAllowedAuthenticators(authenticators)
                    .build()

                onPromptFlightChanged(true)
                biometricPrompt.authenticate(promptInfo)
            }
        } else {
            onPromptFlightChanged(false)
            hasError = true
            errorMessage = "Activity context not found."
        }
    }

    LaunchedEffect(Unit) {
        authenticate()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        if (hasError) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(errorMessage, color = MaterialTheme.colorScheme.error)
                Spacer(modifier = Modifier.height(16.dp))
                AimMatrixButton(
                    text = "Tap to Unlock",
                    onClick = {
                        hasError = false
                        authenticate()
                    }
                )
            }
        } else {
            CircularProgressIndicator()
        }
    }
}
