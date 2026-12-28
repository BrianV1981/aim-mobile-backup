package com.example.smsbackuprestore.data.restore

import com.example.smsbackuprestore.data.extraction.WatermarkQueryBuilder
import java.util.Locale

/**
 * Pure-JVM deterministic deduplication and zip-slip safety helpers for Sovereign Restore.
 */
object RestoreDeduplicationPolicy {

    /**
     * Normalizes phone numbers for duplicate comparison across formatting variations
     * (e.g., "+1 (555) 123-4567" vs "+15551234567") while preserving alphanumeric sender IDs.
     */
    fun normalizeAddress(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val hasLetters = trimmed.any { it.isLetter() }
        if (hasLetters) {
            return trimmed.lowercase(Locale.US).replace(Regex("\\s+"), " ")
        }
        val sb = StringBuilder(trimmed.length)
        for (idx in trimmed.indices) {
            val ch = trimmed[idx]
            if (ch.isDigit() || (ch == '+' && sb.isEmpty())) {
                sb.append(ch)
            }
        }
        return sb.toString().ifEmpty { trimmed.lowercase(Locale.US) }
    }

    /**
     * Compares two phone addresses allowing E.164 country code vs 10-digit US/local match
     * when both sides are numeric and at least 10 digits long.
     */
    fun addressesMatch(a: String, b: String): Boolean {
        val normA = normalizeAddress(a)
        val normB = normalizeAddress(b)
        if (normA == normB) return true
        val digitsA = normA.filter { it.isDigit() }
        val digitsB = normB.filter { it.isDigit() }
        if (digitsA.length >= 10 && digitsB.length >= 10 &&
            digitsA.length == normA.removePrefix("+").length &&
            digitsB.length == normB.removePrefix("+").length
        ) {
            return digitsA.takeLast(10) == digitsB.takeLast(10)
        }
        return false
    }

    fun smsFingerprint(address: String, dateMs: Long, type: Int, body: String): String {
        return "${normalizeAddress(address)}|$dateMs|$type|${body.trim()}"
    }

    fun mmsFingerprint(address: String, dateRaw: Long, msgBox: Int, textHint: String?): String {
        val sec = WatermarkQueryBuilder.normalizeMmsDateToSec(dateRaw)
        val normalizedHint = textHint?.trim()?.take(128).orEmpty()
        return "${normalizeAddress(address)}|$sec|$msgBox|$normalizedHint"
    }

    fun callFingerprint(number: String, dateMs: Long, type: Int, durationSec: Long): String {
        return "${normalizeAddress(number)}|$dateMs|$type|$durationSec"
    }

    /**
     * Validates a relative ZIP entry path against zip-slip traversal, absolute paths,
     * backslashes, and null bytes. Returns normalized forward-slash relative path or null if unsafe.
     */
    fun sanitizeSafeZipPath(rawPath: String): String? {
        if (rawPath.isBlank() || rawPath.contains('\u0000')) return null
        val normalized = rawPath.replace('\\', '/')
        if (normalized.startsWith("/") || normalized.startsWith("~")) return null
        // Reject Windows drive-letter prefixes such as "C:/..."
        if (normalized.length >= 2 && normalized[1] == ':') return null
        val segments = normalized.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null
        return normalized
    }
}
