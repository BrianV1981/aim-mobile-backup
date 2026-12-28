package com.example.smsbackuprestore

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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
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
import com.example.smsbackuprestore.data.auth.OAuthCallbackHandler
import com.example.smsbackuprestore.data.state.DiagnosticLog
import com.example.smsbackuprestore.data.state.SyncConfigStore
import com.example.smsbackuprestore.ui.components.AimMatrixButton
import com.example.smsbackuprestore.ui.theme.AdFreeSmsBackupTheme
import com.example.smsbackuprestore.ui.theme.AimUiTheme
import com.example.smsbackuprestore.ui.theme.LocalMatrixScramblePulse
import com.example.smsbackuprestore.ui.theme.LocalMatrixScrambleTick
import com.example.smsbackuprestore.worker.WorkManagerHelper
import java.io.File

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
            val initialConfig = remember { configStore.loadConfig() }
            var currentTheme by remember { mutableStateOf(AimUiTheme.fromKey(initialConfig.uiTheme)) }
            var globalScrambleTick by remember { mutableIntStateOf(0) }

            AdFreeSmsBackupTheme(aimTheme = currentTheme) {
                CompositionLocalProvider(
                    LocalMatrixScramblePulse provides { globalScrambleTick++ },
                    LocalMatrixScrambleTick provides globalScrambleTick
                ) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        if (initialConfig.biometricEnabled) {
                            BiometricLockScreen(
                                onUnlocked = {
                                    MainNavigation(
                                        currentTheme = currentTheme,
                                        onThemeChanged = { currentTheme = it }
                                    )
                                }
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
fun BiometricLockScreen(onUnlocked: @Composable () -> Unit) {
    val context = LocalContext.current
    val activity = context.findFragmentActivity()
    var isUnlocked by remember { mutableStateOf(false) }
    var hasError by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }

    val authenticate = {
        if (activity != null) {
            val executor = ContextCompat.getMainExecutor(context)
            val biometricPrompt = BiometricPrompt(
                activity,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        super.onAuthenticationError(errorCode, errString)
                        hasError = true
                        errorMessage = errString.toString()
                        Log.e("Biometric", "Auth Error: $errorCode - $errString")
                    }

                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        super.onAuthenticationSucceeded(result)
                        isUnlocked = true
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
                .setAllowedAuthenticators(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL
                )
                .build()

            biometricPrompt.authenticate(promptInfo)
        } else {
            hasError = true
            errorMessage = "Activity context not found."
        }
    }

    LaunchedEffect(Unit) {
        authenticate()
    }

    if (isUnlocked) {
        onUnlocked()
    } else {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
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
}
