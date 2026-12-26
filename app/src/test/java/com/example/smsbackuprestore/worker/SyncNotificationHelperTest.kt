package com.example.smsbackuprestore.worker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncNotificationHelperTest {

    @Test
    fun formatFailureTitle_includesDeviceSlugOrFallback() {
        assertEquals("A.I.M. Sync Failed (prod-primary)", SyncNotificationHelper.formatFailureTitle("prod-primary"))
        assertEquals("A.I.M. Sync Failed (device)", SyncNotificationHelper.formatFailureTitle("   "))
    }

    @Test
    fun formatFailureBody_differentiatesRetryableAndConfigErrors() {
        val retryableBody = SyncNotificationHelper.formatFailureBody("HTTP 503 Receiver unavailable", retryable = true)
        assertTrue(retryableBody.contains("HTTP 503"))
        assertTrue(retryableBody.contains("retry automatically"))

        val configBody = SyncNotificationHelper.formatFailureBody("HTTP 401 Unauthorized", retryable = false)
        assertTrue(configBody.contains("HTTP 401"))
        assertTrue(configBody.contains("Open Settings"))
    }
}
