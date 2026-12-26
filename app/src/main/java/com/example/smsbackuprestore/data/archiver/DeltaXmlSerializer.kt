package com.example.smsbackuprestore.data.archiver

import com.example.smsbackuprestore.data.model.CallLogEntry
import com.example.smsbackuprestore.data.model.MmsMessage
import com.example.smsbackuprestore.data.model.MmsPart
import com.example.smsbackuprestore.data.model.SmsMessage

/**
 * Pure-JVM XML serializer conforming to A.I.M. Calendar Wire Contract v1:
 * - sms/sms_delta.xml uses <smses count="..."> root
 * - MMS binary parts reference raw ZIP entries via file="media/<filename>" (ZERO Base64 bloat)
 * - calls/calls_delta.xml uses <calls count="..."> root
 */
object DeltaXmlSerializer {

    fun smsHeader(count: Int): String =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<smses count=\"$count\">\n"

    fun smsFooter(): String = "</smses>\n"

    fun callsHeader(count: Int): String =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<calls count=\"$count\">\n"

    fun callsFooter(): String = "</calls>\n"

    fun serializeSms(sms: SmsMessage): String {
        return buildString {
            append("  <sms")
            append(" address=\"").append(escapeXml(sms.address)).append('"')
            append(" date=\"").append(sms.date).append('"')
            append(" type=\"").append(sms.type).append('"')
            append(" body=\"").append(escapeXml(sms.body)).append('"')
            append(" read=\"").append(sms.read).append('"')
            append(" date_sent=\"").append(sms.dateSent).append('"')
            append(" locked=\"").append(sms.locked).append('"')
            append(" sub_id=\"").append(sms.subscriptionId).append('"')
            if (!sms.contactName.isNullOrBlank()) {
                append(" contact_name=\"").append(escapeXml(sms.contactName)).append('"')
            }
            append(" />\n")
        }
    }

    /**
     * Serializes an MMS message where [mediaPathsByPartId] maps each exported binary partId
     * to its relative ZIP path (e.g. "media/mms_1042_3_IMG_001.jpg").
     */
    fun serializeMms(
        mms: MmsMessage,
        mediaPathsByPartId: Map<String, String>
    ): String {
        return buildString {
            append("  <mms")
            append(" address=\"").append(escapeXml(mms.address)).append('"')
            append(" date=\"").append(mms.date).append('"')
            append(" msg_box=\"").append(mms.msgBox).append('"')
            append(" read=\"").append(mms.read).append('"')
            append(" date_sent=\"").append(mms.dateSent).append('"')
            append(" locked=\"").append(mms.locked).append('"')
            append(" sub_id=\"").append(mms.subscriptionId).append('"')
            append(">\n")
            append("    <parts>\n")
            mms.parts.forEachIndexed { index, part ->
                when {
                    part.contentType == "text/plain" -> {
                        append("      <part")
                        append(" seq=\"").append(index).append('"')
                        append(" ct=\"").append(escapeXml(part.contentType)).append('"')
                        append(" name=\"").append(escapeXml(part.name ?: "text_${part.partId}.txt")).append('"')
                        append(" text=\"").append(escapeXml(part.text ?: "")).append('"')
                        append(" />\n")
                    }
                    mediaPathsByPartId.containsKey(part.partId) -> {
                        val zipPath = mediaPathsByPartId.getValue(part.partId)
                        append("      <part")
                        append(" seq=\"").append(index).append('"')
                        append(" ct=\"").append(escapeXml(part.contentType)).append('"')
                        append(" name=\"").append(escapeXml(part.name ?: zipPath.substringAfterLast('/'))).append('"')
                        append(" file=\"").append(escapeXml(zipPath)).append('"')
                        append(" />\n")
                    }
                }
            }
            append("    </parts>\n")
            append("  </mms>\n")
        }
    }

    fun serializeCall(call: CallLogEntry): String {
        return buildString {
            append("  <call")
            append(" number=\"").append(escapeXml(call.number)).append('"')
            append(" date=\"").append(call.date).append('"')
            append(" duration=\"").append(call.duration).append('"')
            append(" type=\"").append(call.type).append('"')
            append(" presentation=\"").append(call.presentation).append('"')
            append(" name=\"").append(escapeXml(call.contactName ?: "")).append('"')
            append(" sub_id=\"").append(call.subscriptionId).append('"')
            append(" />\n")
        }
    }

    fun isBinaryMediaPart(part: MmsPart): Boolean {
        val ct = part.contentType.lowercase()
        if (ct.isBlank() || ct == "text/plain" || ct == "application/smil") return false
        return part.dataUri != null
    }

    /**
     * Generates a strictly safe, zip-slip-proof relative media entry path:
     * media/mms_<mid>_<partId>_<sanitizedName>
     */
    fun buildMediaZipPath(mmsId: String, part: MmsPart): String {
        val safeMid = sanitizePathSegment(mmsId.ifBlank { "0" })
        val safePartId = sanitizePathSegment(part.partId.ifBlank { "0" })
        val rawName = part.name?.substringAfterLast('/')?.substringAfterLast('\\')
        val sanitizedBase = rawName?.let { sanitizePathSegment(it) }.orEmpty()
        val finalName = if (sanitizedBase.isNotBlank() && sanitizedBase.contains('.')) {
            sanitizedBase
        } else {
            val ext = extensionForMimeType(part.contentType)
            val stem = sanitizedBase.ifBlank { "part" }
            "$stem$ext"
        }
        return "media/mms_${safeMid}_${safePartId}_$finalName"
    }

    fun sanitizePathSegment(raw: String): String {
        val cleaned = raw
            .replace("..", "_")
            .replace('/', '_')
            .replace('\\', '_')
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .trim('_')
        return cleaned.take(96).ifBlank { "item" }
    }

    private fun extensionForMimeType(contentType: String): String {
        return when (contentType.lowercase().substringBefore(';').trim()) {
            "image/jpeg", "image/jpg" -> ".jpg"
            "image/png" -> ".png"
            "image/gif" -> ".gif"
            "image/webp" -> ".webp"
            "image/heic", "image/heif" -> ".heic"
            "video/mp4" -> ".mp4"
            "video/3gpp" -> ".3gp"
            "video/webm" -> ".webm"
            "audio/amr" -> ".amr"
            "audio/mpeg" -> ".mp3"
            "audio/mp4", "audio/m4a" -> ".m4a"
            "audio/ogg" -> ".ogg"
            "text/vcard", "text/x-vcard" -> ".vcf"
            "application/pdf" -> ".pdf"
            else -> ".bin"
        }
    }

    fun escapeXml(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                '\t', '\n', '\r' -> sb.append(ch)
                else -> {
                    // Strip invalid XML 1.0 control characters so Python ElementTree.iterparse never fails
                    if (ch.code >= 0x20) {
                        sb.append(ch)
                    }
                }
            }
        }
        return sb.toString()
    }
}
