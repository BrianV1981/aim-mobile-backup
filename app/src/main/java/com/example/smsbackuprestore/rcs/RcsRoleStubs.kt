package com.example.smsbackuprestore.rcs

import android.app.Activity
import android.app.Service
import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.provider.Telephony

/**
 * Helper for optional temporary ROLE_SMS switching to read Android 14+ RESTRICTED RCS messages
 * when the user prefers manual switching over the 1-time ADB READ_RESTRICTED_MESSAGES grant.
 */
object RcsRoleHelper {
    const val ADB_UNLOCK_COMMAND =
        "adb shell appops set com.aim.mobilebackup READ_RESTRICTED_MESSAGES allow"

    fun isHoldingDefaultSmsRole(context: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val rm = context.getSystemService(Context.ROLE_SERVICE) as? RoleManager
                rm?.isRoleHeld(RoleManager.ROLE_SMS) == true
            } else {
                Telephony.Sms.getDefaultSmsPackage(context) == context.packageName
            }
        } catch (_: Exception) {
            false
        }
    }

    fun createRequestDefaultSmsIntent(context: Context): Intent? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val rm = context.getSystemService(Context.ROLE_SERVICE) as? RoleManager
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_SMS)) {
                    rm.createRequestRoleIntent(RoleManager.ROLE_SMS)
                } else {
                    null
                }
            } else {
                Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT).apply {
                    putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, context.packageName)
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    fun openDefaultAppsSettings(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            // Fallback to general Android settings
            try {
                context.startActivity(
                    Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
                // Ignored
            }
        }
    }
}

/**
 * Minimal read-only no-op stubs required solely by Android's RoleManager.ROLE_SMS eligibility check
 * so users who opt into "Manual Restricted RCS Unlock" can temporarily grant ROLE_SMS during sync.
 */
class RcsRoleComposeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        finish()
    }
}

class RcsRoleSmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        // Strictly no-op: app is read-only and never replaces the user's daily messenger.
    }
}

class RcsRoleMmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        // Strictly no-op.
    }
}

class RcsRoleSendService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}
