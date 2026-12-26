package com.example.smsbackuprestore.data.sync

import com.example.smsbackuprestore.data.model.SyncDestinationType
import java.io.File

/**
 * Pluggable transport abstraction so DeltaSyncCoordinator can ship identical SHA-256 verified
 * delta ZIP bundles to A.I.M. HTTP (with LAN/Remote failover + Cloudflare Access), WebDAV,
 * S3-Compatible (R2/B2/MinIO/S3), and future pure-REST OAuth cloud targets.
 */
interface SyncDestination {
    val id: String
    val name: String
    val type: SyncDestinationType

    fun testHealth(): HealthCheckResult

    fun uploadBundle(
        deviceId: String,
        bundleId: String,
        sha256Hex: String,
        zipFile: File
    ): DeltaUploadResult
}
