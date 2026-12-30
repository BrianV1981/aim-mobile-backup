package com.aim.mobilebackup.data.sync

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ProtocolException
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Thrown fail-closed before opening a socket (and on any HTTPS -> HTTP redirect downgrade)
 * whenever a cleartext `http://` request targets a non-private / public WAN endpoint.
 * Extends [ProtocolException] (a subclass of [IOException]) so OkHttp's RetryAndFollowUpInterceptor
 * treats policy rejections as fatal and non-recoverable immediately without retry loops.
 */
class CleartextTransportBlockedException(
    val host: String,
    message: String
) : ProtocolException(message)

enum class EndpointSecurityProfile {
    /**
     * Self-hosted sovereign endpoints (`aim-calendar`, WebDAV, S3/MinIO):
     * - `https://` is always allowed (with optional TOFU SPKI SHA-256 certificate pinning).
     * - `http://` is allowed strictly for loopback, RFC-1918 private LAN (`10/8`, `172.16/12`,
     *   `192.168/16`), IPv4 link-local (`169.254/16`), Tailscale/WireGuard CGNAT (`100.64.0.0/10`
     *   & `*.ts.net`), IPv6 loopback/ULA/link-local (`::1`, `fc00::/7`, `fe80::/10`), and local
     *   mDNS/intranet hostnames (`*.local`, `*.lan`, `*.home.arpa`, `*.internal`, single-label).
     * - Public WAN `http://` fails closed before opening a socket.
     */
    SOVEREIGN_SELF_HOSTED,

    /**
     * Public OAuth 2.0 PKCE & consumer cloud APIs (Google Drive, Dropbox, OneDrive):
     * - `https://` is mandatory; `http://` is permitted strictly on loopback for local unit tests.
     */
    CLOUD_OAUTH_STRICT
}

data class ProbedTlsCertificate(
    val spkiPin: String,
    val certSha256ColonHex: String,
    val subjectDn: String,
    val issuerDn: String,
    val notAfterIso: String
)

/**
 * Pure-JVM transport security policy enforcing CIDR-aware cleartext restrictions (overcoming
 * Android XML `network_security_config`'s inability to express CIDR ranges), redirect-downgrade
 * blocking, and optional Trust-On-First-Use (TOFU) SPKI SHA-256 TLS pinning for self-signed HTTPS.
 */
object SovereignTransportSecurityPolicy {

    const val PIN_PREFIX = "sha256/"
    private const val SPKI_DIGEST_BYTES = 32

    private val PRIVATE_DOMAIN_SUFFIXES = listOf(
        ".ts.net",
        ".local",
        ".lan",
        ".home.arpa",
        ".internal",
        ".localdomain"
    )

    private val SINGLE_LABEL_HOSTNAME_REGEX = Regex("^[a-zA-Z0-9-]*[a-zA-Z][a-zA-Z0-9-]*$")
    private val NUMERIC_OR_HEX_LABEL_REGEX = Regex("^(0x[0-9a-fA-F]+|[0-9]+)$")

    private val localLoopbackHostName: String? by lazy {
        try {
            val name = InetAddress.getLoopbackAddress().hostName.trim().lowercase(Locale.US)
            if (name.isNotBlank() && !name.contains('.')) name else null
        } catch (_: Throwable) {
            null
        }
    }

    fun isAllowedUrl(
        rawUrl: String,
        profile: EndpointSecurityProfile = EndpointSecurityProfile.SOVEREIGN_SELF_HOSTED
    ): Boolean {
        val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return false
        return isAllowedHttpUrl(parsed, profile)
    }

    fun isAllowedHttpUrl(
        url: HttpUrl,
        profile: EndpointSecurityProfile = EndpointSecurityProfile.SOVEREIGN_SELF_HOSTED
    ): Boolean {
        if (url.isHttps) return true
        if (!url.scheme.equals("http", ignoreCase = true)) return false
        return when (profile) {
            EndpointSecurityProfile.SOVEREIGN_SELF_HOSTED -> isPrivateOrLoopbackHost(url.host)
            EndpointSecurityProfile.CLOUD_OAUTH_STRICT -> isLoopbackHost(url.host)
        }
    }

    fun validateUrlErrorMessage(
        rawUrl: String,
        profile: EndpointSecurityProfile = EndpointSecurityProfile.SOVEREIGN_SELF_HOSTED
    ): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return "Endpoint URL is blank"
        if (!trimmed.startsWith("http://", ignoreCase = true) &&
            !trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return "URL must start with https:// or http://"
        }
        val parsed = trimmed.toHttpUrlOrNull() ?: return "Malformed endpoint URL"
        return if (isAllowedHttpUrl(parsed, profile)) {
            null
        } else {
            buildBlockedMessage(parsed.host, profile)
        }
    }

    @Throws(CleartextTransportBlockedException::class)
    fun validateUrlOrThrow(
        url: HttpUrl,
        profile: EndpointSecurityProfile = EndpointSecurityProfile.SOVEREIGN_SELF_HOSTED
    ) {
        if (!isAllowedHttpUrl(url, profile)) {
            throw CleartextTransportBlockedException(
                host = url.host,
                message = buildBlockedMessage(url.host, profile)
            )
        }
    }

    private fun buildBlockedMessage(host: String, profile: EndpointSecurityProfile): String {
        return when (profile) {
            EndpointSecurityProfile.SOVEREIGN_SELF_HOSTED ->
                "Blocked unsafe cleartext HTTP to public host '$host'. Use https:// or a private LAN / Tailscale IP."
            EndpointSecurityProfile.CLOUD_OAUTH_STRICT ->
                "Blocked unsafe cleartext HTTP to cloud/OAuth host '$host'. HTTPS is required."
        }
    }

    fun isLoopbackHost(rawHost: String): Boolean {
        val host = normalizeHostToken(rawHost)
        if (host.isEmpty()) return false
        if (host == "localhost" || (host.endsWith(".localhost") && host.length > ".localhost".length)) {
            return true
        }
        if (localLoopbackHostName != null && host == localLoopbackHostName) {
            return true
        }
        val ipv4 = parseIpv4Literal(host)
        if (ipv4 != null) {
            return isIpv4Loopback(ipv4)
        }
        if (host.contains(':')) {
            val ipv6 = parseIpv6Literal(host) ?: return false
            return isIpv6Loopback(ipv6)
        }
        return false
    }

    fun isPrivateOrLoopbackHost(rawHost: String): Boolean {
        val host = normalizeHostToken(rawHost)
        if (host.isEmpty()) return false
        if (isLoopbackHost(host)) return true

        val ipv4 = parseIpv4Literal(host)
        if (ipv4 != null) {
            return isIpv4PrivateOrTailscale(ipv4)
        }

        if (host.contains(':')) {
            val ipv6 = parseIpv6Literal(host) ?: return false
            return isIpv6PrivateOrLoopback(ipv6)
        }

        // Guard against octal/hex/decimal integer IPv4 obfuscation (e.g. http://2130706433 or http://0177.0.0.1)
        val labels = host.split('.')
        if (labels.any { it.isEmpty() } || labels.all { NUMERIC_OR_HEX_LABEL_REGEX.matches(it) }) {
            return false
        }

        if (labels.size == 1) {
            return SINGLE_LABEL_HOSTNAME_REGEX.matches(host) &&
                !host.startsWith("-") &&
                !host.endsWith("-")
        }

        for (suffix in PRIVATE_DOMAIN_SUFFIXES) {
            if (host.endsWith(suffix) && host.length > suffix.length) {
                return true
            }
        }
        return false
    }

    private fun normalizeHostToken(rawHost: String): String {
        var h = rawHost.trim().lowercase(Locale.US)
        if (h.startsWith("[") && h.endsWith("]") && h.length >= 2) {
            h = h.substring(1, h.length - 1)
        }
        val zoneIdx = h.indexOf('%')
        if (zoneIdx > 0) {
            h = h.substring(0, zoneIdx)
        }
        if (h.endsWith(".")) {
            h = h.dropLast(1)
        }
        return h
    }

    /**
     * Strict canonical dotted-decimal IPv4 parser returning unsigned 32-bit address in a [Long],
     * or `null` without performing any DNS resolution. Rejects octal leading zeros (e.g. `010`).
     */
    internal fun parseIpv4Literal(host: String): Long? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        var acc = 0L
        for (part in parts) {
            if (part.isEmpty() || part.length > 3) return null
            if (part.length > 1 && part[0] == '0') return null
            if (!part.all { it in '0'..'9' }) return null
            val octet = part.toIntOrNull() ?: return null
            if (octet !in 0..255) return null
            acc = (acc shl 8) or octet.toLong()
        }
        return acc
    }

    private fun isIpv4Loopback(u32: Long): Boolean {
        // 127.0.0.0/8
        return (u32 and 0xFF000000L) == 0x7F000000L
    }

    private fun isIpv4PrivateOrTailscale(u32: Long): Boolean {
        return isIpv4Loopback(u32) ||
            // 10.0.0.0/8 (RFC 1918)
            (u32 and 0xFF000000L) == 0x0A000000L ||
            // 172.16.0.0/12 (RFC 1918: 172.16.0.0 - 172.31.255.255)
            (u32 and 0xFFF00000L) == 0xAC100000L ||
            // 192.168.0.0/16 (RFC 1918)
            (u32 and 0xFFFF0000L) == 0xC0A80000L ||
            // 169.254.0.0/16 (RFC 3927 Link-Local)
            (u32 and 0xFFFF0000L) == 0xA9FE0000L ||
            // 100.64.0.0/10 (RFC 6598 Tailscale / WireGuard CGNAT: 100.64.0.0 - 100.127.255.255)
            (u32 and 0xFFC00000L) == 0x64400000L
    }

    /**
     * Pure-JVM RFC 4291 128-bit IPv6 literal parser (zero DNS resolution).
     */
    internal fun parseIpv6Literal(host: String): ByteArray? {
        if (!host.contains(':')) return null
        val doubleColonCount = Regex("::").findAll(host).count()
        if (doubleColonCount > 1) return null

        var working = host
        var embeddedIpv4: Long?
        val lastColon = working.lastIndexOf(':')
        if (lastColon >= 0 && working.substring(lastColon + 1).contains('.')) {
            embeddedIpv4 = parseIpv4Literal(working.substring(lastColon + 1)) ?: return null
            val hiWord = ((embeddedIpv4 ushr 16) and 0xFFFFL).toString(16)
            val loWord = (embeddedIpv4 and 0xFFFFL).toString(16)
            working = working.substring(0, lastColon + 1) + "$hiWord:$loWord"
        }

        val groups: List<String> = if (working.contains("::")) {
            val halves = working.split("::", limit = 2)
            val left = if (halves[0].isEmpty()) emptyList() else halves[0].split(':')
            val right = if (halves[1].isEmpty()) emptyList() else halves[1].split(':')
            val missing = 8 - (left.size + right.size)
            if (missing < 1) return null
            left + List(missing) { "0" } + right
        } else {
            val parts = working.split(':')
            if (parts.size != 8) return null
            parts
        }

        if (groups.size != 8) return null
        val out = ByteArray(16)
        for (i in 0 until 8) {
            val g = groups[i]
            if (g.isEmpty() || g.length > 4) return null
            val word = g.toIntOrNull(16) ?: return null
            out[i * 2] = ((word ushr 8) and 0xFF).toByte()
            out[i * 2 + 1] = (word and 0xFF).toByte()
        }
        return out
    }

    private fun isIpv6Loopback(bytes: ByteArray): Boolean {
        if (bytes.size != 16) return false
        for (i in 0 until 15) {
            if (bytes[i].toInt() != 0) {
                return extractIpv4MappedAddress(bytes)?.let { isIpv4Loopback(it) } ?: false
            }
        }
        return bytes[15].toInt() == 1
    }

    private fun isIpv6PrivateOrLoopback(bytes: ByteArray): Boolean {
        if (bytes.size != 16) return false
        if (isIpv6Loopback(bytes)) return true
        extractIpv4MappedAddress(bytes)?.let { mapped ->
            return isIpv4PrivateOrTailscale(mapped)
        }
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        // fc00::/7 Unique Local Unicast (includes fd00::/8 & Tailscale fd7a:115c:a1e0::/48)
        if ((b0 and 0xFE) == 0xFC) return true
        // fe80::/10 Link-Local Unicast
        if (b0 == 0xFE && (b1 and 0xC0) == 0x80) return true
        return false
    }

    private fun extractIpv4MappedAddress(bytes: ByteArray): Long? {
        for (i in 0 until 10) {
            if (bytes[i].toInt() != 0) return null
        }
        if ((bytes[10].toInt() and 0xFF) != 0xFF || (bytes[11].toInt() and 0xFF) != 0xFF) {
            return null
        }
        return ((bytes[12].toLong() and 0xFFL) shl 24) or
            ((bytes[13].toLong() and 0xFFL) shl 16) or
            ((bytes[14].toLong() and 0xFFL) shl 8) or
            (bytes[15].toLong() and 0xFFL)
    }

    /**
     * Normalizes an optional TLS SPKI SHA-256 pin into canonical `sha256/<Base64>`.
     * - Blank input -> `""` (pinning disabled; uses standard OS CA trust store)
     * - Accepts `sha256/<Base64>`, raw 43/44-char Base64, 64-char hex, or `AA:BB:...` colon-hex
     * - Malformed input -> `null`
     */
    fun normalizeSpkiPinOrNull(rawPin: String): String? {
        val trimmed = rawPin.trim()
        if (trimmed.isEmpty()) return ""

        val body = if (trimmed.startsWith(PIN_PREFIX, ignoreCase = true)) {
            trimmed.substring(PIN_PREFIX.length).trim()
        } else {
            trimmed
        }
        if (body.isEmpty()) return null

        val hexCandidate = body.replace(":", "").replace(" ", "")
        if (hexCandidate.length == 64 && hexCandidate.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            val bytes = ByteArray(SPKI_DIGEST_BYTES) { idx ->
                hexCandidate.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
            return PIN_PREFIX + encodeBase64(bytes)
        }

        val decoded = decodeBase64OrNull(body) ?: return null
        if (decoded.size != SPKI_DIGEST_BYTES) return null
        return PIN_PREFIX + encodeBase64(decoded)
    }

    fun computeSpkiPin(certificate: X509Certificate): String {
        val spkiDer = certificate.publicKey?.encoded
            ?: throw IllegalArgumentException("Certificate is missing SubjectPublicKeyInfo bytes")
        val digest = MessageDigest.getInstance("SHA-256").digest(spkiDer)
        return PIN_PREFIX + encodeBase64(digest)
    }

    fun computeCertificateColonHex(certificate: X509Certificate): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(certificate.encoded)
        return digest.joinToString(":") { "%02X".format(it) }
    }

    fun isNonRetryableSecurityFailure(error: Throwable): Boolean {
        var cur: Throwable? = error
        var depth = 0
        while (cur != null && depth < 8) {
            if (cur is CleartextTransportBlockedException ||
                cur is CertificateException ||
                cur is javax.net.ssl.SSLPeerUnverifiedException ||
                cur is javax.net.ssl.SSLHandshakeException
            ) {
                return true
            }
            cur = cur.cause
            depth++
        }
        return false
    }

    fun createSecurityInterceptor(
        profile: EndpointSecurityProfile = EndpointSecurityProfile.SOVEREIGN_SELF_HOSTED
    ): Interceptor = Interceptor { chain ->
        val request = chain.request()
        validateUrlOrThrow(request.url, profile)
        chain.proceed(request)
    }

    fun configureOkHttpBuilder(
        builder: OkHttpClient.Builder,
        profile: EndpointSecurityProfile = EndpointSecurityProfile.SOVEREIGN_SELF_HOSTED,
        pinnedSpkiSha256: String = ""
    ): OkHttpClient.Builder {
        val interceptor = createSecurityInterceptor(profile)
        // Layer 1 (call entry), Layer 2 (pre-DNS & pre-TCP redirect route guard), Layer 3 (pre-wire header gate)
        builder.addInterceptor(interceptor)
        builder.proxySelector(createRedirectGuardProxySelector(profile, ProxySelector.getDefault()))
        builder.addNetworkInterceptor(interceptor)

        val normalizedPin = normalizeSpkiPinOrNull(pinnedSpkiSha256)
            ?: throw IllegalArgumentException(
                "Invalid TLS SPKI SHA-256 pin '$pinnedSpkiSha256' (expected sha256/<base64> or 64-char SHA-256 hex)"
            )

        if (normalizedPin.isNotEmpty()) {
            val trustManager = PinnedSpkiTrustManager(normalizedPin)
            val sslContext = SSLContext.getInstance("TLS")
            sslContext.init(null, arrayOf<TrustManager>(trustManager), SecureRandom())
            val hostnameVerifier = HostnameVerifier { _, session ->
                try {
                    session.peerCertificates
                        .filterIsInstance<X509Certificate>()
                        .any { computeSpkiPin(it) == normalizedPin }
                } catch (_: Throwable) {
                    false
                }
            }
            builder.sslSocketFactory(sslContext.socketFactory, trustManager)
            builder.hostnameVerifier(hostnameVerifier)
        }
        return builder
    }

    fun buildHttpClient(
        connectTimeoutMs: Long = 15_000L,
        readTimeoutMs: Long = 120_000L,
        writeTimeoutMs: Long = 300_000L,
        profile: EndpointSecurityProfile = EndpointSecurityProfile.SOVEREIGN_SELF_HOSTED,
        pinnedSpkiSha256: String = ""
    ): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(writeTimeoutMs, TimeUnit.MILLISECONDS)
        return configureOkHttpBuilder(builder, profile, pinnedSpkiSha256).build()
    }

    /**
     * Performs a zero-credential TLS handshake against [rawHttpsUrl] to extract the leaf
     * certificate's SPKI SHA-256 pin (`sha256/<Base64>`) for Trust-On-First-Use (TOFU) setup.
     * Transmits zero HTTP headers, zero bearer tokens, and zero application bytes.
     */
    fun probeServerTlsCertificate(
        rawHttpsUrl: String,
        timeoutMs: Int = 8_000
    ): Result<ProbedTlsCertificate> {
        return runCatching {
            val trimmed = rawHttpsUrl.trim()
            val url = trimmed.toHttpUrlOrNull()
                ?: throw IllegalArgumentException("Enter a valid https:// URL before probing TLS certificate")
            if (!url.isHttps) {
                throw IllegalArgumentException("TLS certificate pinning requires an https:// endpoint URL")
            }

            var capturedChain: Array<X509Certificate>? = null
            val captureTrustManager = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                    if (chain.isNullOrEmpty()) {
                        throw CertificateException("Server presented an empty TLS certificate chain")
                    }
                    capturedChain = chain.map { it }.toTypedArray()
                }
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }

            val sslContext = SSLContext.getInstance("TLS")
            sslContext.init(null, arrayOf<TrustManager>(captureTrustManager), SecureRandom())

            val rawSocket = sslContext.socketFactory.createSocket() as SSLSocket
            rawSocket.use { sslSocket ->
                sslSocket.soTimeout = timeoutMs
                val host = url.host
                if (parseIpv4Literal(normalizeHostToken(host)) == null && !host.contains(':')) {
                    try {
                        val params = sslSocket.sslParameters
                        params.serverNames = listOf(SNIHostName(host))
                        sslSocket.sslParameters = params
                    } catch (_: Throwable) {
                        // Best-effort SNI attachment
                    }
                }
                sslSocket.connect(InetSocketAddress(host, url.port), timeoutMs)
                sslSocket.startHandshake()

                val leaf = capturedChain?.firstOrNull()
                    ?: sslSocket.session.peerCertificates.filterIsInstance<X509Certificate>().firstOrNull()
                    ?: throw CertificateException("Unable to read peer X.509 leaf certificate")

                val isoFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                ProbedTlsCertificate(
                    spkiPin = computeSpkiPin(leaf),
                    certSha256ColonHex = computeCertificateColonHex(leaf),
                    subjectDn = leaf.subjectX500Principal?.name.orEmpty(),
                    issuerDn = leaf.issuerX500Principal?.name.orEmpty(),
                    notAfterIso = leaf.notAfter?.let { isoFmt.format(it) }.orEmpty()
                )
            }
        }
    }

    private fun createRedirectGuardProxySelector(
        profile: EndpointSecurityProfile,
        delegate: ProxySelector?
    ): ProxySelector = object : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> {
            if (uri != null && (uri.scheme.equals("http", ignoreCase = true) || uri.scheme.equals("https", ignoreCase = true))) {
                val httpUrl = uri.toString().toHttpUrlOrNull()
                if (httpUrl != null) {
                    validateUrlOrThrow(httpUrl, profile)
                } else if (uri.scheme.equals("http", ignoreCase = true)) {
                    val host = uri.host.orEmpty()
                    throw CleartextTransportBlockedException(
                        host = host,
                        message = buildBlockedMessage(host, profile)
                    )
                }
            }
            return delegate?.select(uri) ?: listOf(Proxy.NO_PROXY)
        }

        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
            if (uri != null && sa != null && ioe != null) {
                delegate?.connectFailed(uri, sa, ioe)
            }
        }
    }

    private class PinnedSpkiTrustManager(
        private val expectedSpkiPin: String
    ) : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            throw CertificateException("Client certificate verification is not supported")
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            if (chain.isNullOrEmpty()) {
                throw CertificateException("Server presented empty X.509 certificate chain")
            }
            val matched = chain.firstOrNull { cert -> computeSpkiPin(cert) == expectedSpkiPin }
                ?: throw CertificateException(
                    "TLS SPKI SHA-256 pin mismatch: expected $expectedSpkiPin, server leaf presented ${computeSpkiPin(chain[0])}"
                )
            chain[0].checkValidity()
            matched.checkValidity()
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    // Pure-Kotlin RFC 4648 Base64 codec (compatible with Android minSdk=24 and pure-JVM unit tests)
    private val B64_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray()
    private val B64_DECODE_TABLE = IntArray(128) { -1 }.apply {
        B64_ALPHABET.forEachIndexed { idx, ch -> this[ch.code] = idx }
        this['-'.code] = 62
        this['_'.code] = 63
    }

    internal fun encodeBase64(bytes: ByteArray): String {
        val sb = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i++].toInt() and 0xFF
            val hasB1 = i < bytes.size
            val b1 = if (hasB1) bytes[i++].toInt() and 0xFF else 0
            val hasB2 = i < bytes.size
            val b2 = if (hasB2) bytes[i++].toInt() and 0xFF else 0

            sb.append(B64_ALPHABET[b0 ushr 2])
            sb.append(B64_ALPHABET[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            sb.append(if (hasB1) B64_ALPHABET[((b1 and 0x0F) shl 2) or (b2 ushr 6)] else '=')
            sb.append(if (hasB2) B64_ALPHABET[b2 and 0x3F] else '=')
        }
        return sb.toString()
    }

    internal fun decodeBase64OrNull(input: String): ByteArray? {
        val clean = input.trim().trimEnd('=')
        if (clean.isEmpty() || clean.length % 4 == 1) return null
        val outLen = (clean.length * 3) / 4
        val out = ByteArray(outLen)
        var outIdx = 0
        var i = 0
        while (i < clean.length) {
            val c0 = clean[i++].let { if (it.code < 128) B64_DECODE_TABLE[it.code] else -1 }
            val c1 = clean[i++].let { if (it.code < 128) B64_DECODE_TABLE[it.code] else -1 }
            if (c0 < 0 || c1 < 0) return null
            out[outIdx++] = ((c0 shl 2) or (c1 ushr 4)).toByte()

            if (i < clean.length) {
                val c2 = clean[i++].let { if (it.code < 128) B64_DECODE_TABLE[it.code] else -1 }
                if (c2 < 0) return null
                if (outIdx < outLen) {
                    out[outIdx++] = (((c1 and 0x0F) shl 4) or (c2 ushr 2)).toByte()
                }
                if (i < clean.length) {
                    val c3 = clean[i++].let { if (it.code < 128) B64_DECODE_TABLE[it.code] else -1 }
                    if (c3 < 0) return null
                    if (outIdx < outLen) {
                        out[outIdx++] = (((c2 and 0x03) shl 6) or c3).toByte()
                    }
                }
            }
        }
        return out
    }
}
