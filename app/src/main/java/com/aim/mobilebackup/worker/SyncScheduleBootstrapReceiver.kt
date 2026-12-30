package com.aim.mobilebackup.worker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.aim.mobilebackup.data.model.DeltaSyncConfig
import com.aim.mobilebackup.data.state.DiagnosticLog
import com.aim.mobilebackup.data.state.SyncConfigStore

/**
 * Pure-JVM policy for reboot (`ACTION_BOOT_COMPLETED`) and in-place APK upgrade
 * (`ACTION_MY_PACKAGE_REPLACED`) schedule & ContentUriTrigger watcher re-arming.
 */
object SyncScheduleBootstrapPolicy {
    const val ACTION_BOOT_COMPLETED = Intent.ACTION_BOOT_COMPLETED
    const val ACTION_MY_PACKAGE_REPLACED = Intent.ACTION_MY_PACKAGE_REPLACED

    private val SUPPORTED_ACTIONS = setOf(
        ACTION_BOOT_COMPLETED,
        ACTION_MY_PACKAGE_REPLACED
    )

    fun isBootstrapAction(action: String?): Boolean {
        return action != null && action in SUPPORTED_ACTIONS
    }

    fun shouldEnsurePeriodicArmed(config: DeltaSyncConfig): Boolean {
        return config.isReadyForSync && config.autoSyncEnabled
    }

    fun shouldEnsureInstantWatcherArmed(config: DeltaSyncConfig): Boolean {
        return config.isReadyForSync && config.instantSyncEnabled
    }
}

/**
 * Ensures periodic delta sync schedules and OS ContentUriTrigger instant watchers are armed
 * immediately after device reboot or `adb install -r` / Obtainium package upgrade without
 * waiting for the user to open MainActivity.
 */
class SyncScheduleBootstrapReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (!SyncScheduleBootstrapPolicy.isBootstrapAction(action)) {
            return
        }

        val appContext = context.applicationContext
        val config = SyncConfigStore(appContext).loadConfig()
        val armPeriodic = SyncScheduleBootstrapPolicy.shouldEnsurePeriodicArmed(config)
        val armInstant = SyncScheduleBootstrapPolicy.shouldEnsureInstantWatcherArmed(config)

        if (!armPeriodic && !armInstant) {
            DiagnosticLog.record(
                "ScheduleBootstrap",
                "Action=$action: no background schedules enabled (ready=${config.isReadyForSync})"
            )
            return
        }

        WorkManagerHelper.ensureSchedulesArmedOnBootstrap(appContext, config)
        DiagnosticLog.record(
            "ScheduleBootstrap",
            "Re-armed schedules on $action (periodic=$armPeriodic, instant=$armInstant)"
        )
    }
}
