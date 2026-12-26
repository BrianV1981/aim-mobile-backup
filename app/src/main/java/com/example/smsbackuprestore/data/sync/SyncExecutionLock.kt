package com.example.smsbackuprestore.data.sync

import kotlinx.coroutines.sync.Mutex

/**
 * Process-wide serialization lock ensuring Manual, Scheduled Periodic, and Instant
 * ContentUriTrigger delta syncs never race on watermarks or upload duplicate bundles.
 */
object SyncExecutionLock {
    val mutex: Mutex = Mutex()
}
