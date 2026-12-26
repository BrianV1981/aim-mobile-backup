package com.example.smsbackuprestore.data.sync

import okhttp3.HttpUrl
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class SigV4SignedHeaders(
    val host: String,
    val amzDate: String,
    val contentSha256: String,
    val authorization: String
)

/**
 * Pure-JVM AWS Signature Version 4 (AWS4-HMAC-SHA256) request signer for S3-compatible
 * object storage (Cloudflare R2, Backblaze B2, MinIO, Wasabi, AWS S3) with zero AWS SDK bloat.
 */
object AwsSigV4Signer {
    const val EMPTY_PAYLOAD_SHA256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
    private const val SERVICE = "s3"
    private const val ALGORITHM = "AWS4-HMAC-SHA256"

    fun signRequest(
        method: String,
        url: HttpUrl,
        region: String,
        accessKeyId: String,
        secretAccessKey: String,
        payloadSha256Hex: String,
        timestampMs: Long = System.currentTimeMillis()
    ): SigV4SignedHeaders {
        val cleanRegion = region.trim().ifBlank { "auto" }
        val normalizedPayloadSha = payloadSha256Hex.trim().lowercase()
        val utc = TimeZone.getTimeZone("UTC")
        val date = Date(timestampMs)
        val amzDate = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US).apply { timeZone = utc }.format(date)
        val dateStamp = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = utc }.format(date)

        val hostHeader = formatHostHeader(url)
        val canonicalUri = buildCanonicalUri(url.encodedPath)
        val canonicalQuery = buildCanonicalQuery(url)

        val canonicalHeaders = "host:$hostHeader\n" +
            "x-amz-content-sha256:$normalizedPayloadSha\n" +
            "x-amz-date:$amzDate\n"
        val signedHeaders = "host;x-amz-content-sha256;x-amz-date"

        val canonicalRequest = listOf(
            method.uppercase(Locale.US),
            canonicalUri,
            canonicalQuery,
            canonicalHeaders,
            signedHeaders,
            normalizedPayloadSha
        ).joinToString("\n")

        val credentialScope = "$dateStamp/$cleanRegion/$SERVICE/aws4_request"
        val stringToSign = listOf(
            ALGORITHM,
            amzDate,
            credentialScope,
            sha256Hex(canonicalRequest.toByteArray(StandardCharsets.UTF_8))
        ).joinToString("\n")

        val signingKey = deriveSigningKey(secretAccessKey.trim(), dateStamp, cleanRegion)
        val signature = toHex(hmacSha256(signingKey, stringToSign))
        val authorization = "$ALGORITHM Credential=${accessKeyId.trim()}/$credentialScope, " +
            "SignedHeaders=$signedHeaders, Signature=$signature"

        return SigV4SignedHeaders(
            host = hostHeader,
            amzDate = amzDate,
            contentSha256 = normalizedPayloadSha,
            authorization = authorization
        )
    }

    internal fun formatHostHeader(url: HttpUrl): String {
        val defaultPort = (url.scheme == "http" && url.port == 80) || (url.scheme == "https" && url.port == 443)
        return if (defaultPort) url.host else "${url.host}:${url.port}"
    }

    internal fun buildCanonicalUri(encodedPath: String): String {
        if (encodedPath.isBlank()) return "/"
        return encodedPath
    }

    internal fun buildCanonicalQuery(url: HttpUrl): String {
        if (url.querySize == 0) return ""
        val pairs = (0 until url.querySize).map { i ->
            rfc3986Encode(url.queryParameterName(i)) to rfc3986Encode(url.queryParameterValue(i).orEmpty())
        }.sortedWith(compareBy({ it.first }, { it.second }))
        return pairs.joinToString("&") { "${it.first}=${it.second}" }
    }

    internal fun rfc3986Encode(input: String): String {
        val bytes = input.toByteArray(StandardCharsets.UTF_8)
        val sb = StringBuilder(bytes.size)
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            val isUnreserved = (c in 'A'.code..'Z'.code) ||
                (c in 'a'.code..'z'.code) ||
                (c in '0'.code..'9'.code) ||
                c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code
            if (isUnreserved) {
                sb.append(c.toChar())
            } else {
                sb.append(String.format(Locale.US, "%%%02X", c))
            }
        }
        return sb.toString()
    }

    private fun deriveSigningKey(secretKey: String, dateStamp: String, region: String): ByteArray {
        val kSecret = ("AWS4$secretKey").toByteArray(StandardCharsets.UTF_8)
        val kDate = hmacSha256(kSecret, dateStamp)
        val kRegion = hmacSha256(kDate, region)
        val kService = hmacSha256(kRegion, SERVICE)
        return hmacSha256(kService, "aws4_request")
    }

    private fun hmacSha256(key: ByteArray, data: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data.toByteArray(StandardCharsets.UTF_8))
    }

    private fun sha256Hex(bytes: ByteArray): String {
        return toHex(MessageDigest.getInstance("SHA-256").digest(bytes))
    }

    private fun toHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            sb.append(String.format(Locale.US, "%02x", b))
        }
        return sb.toString()
    }
}
