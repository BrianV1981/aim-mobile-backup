package com.example.smsbackuprestore.data.state

import com.example.smsbackuprestore.data.model.SyncHistoryEntry
import com.example.smsbackuprestore.data.model.SyncHistoryLedger
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Atomic file-backed ring buffer (default 200 entries) persisting every manual and scheduled
 * delta sync outcome to sync_history.json for operator auditability.
 */
class SyncHistoryStore(
    private val stateDir: File,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val historyFile: File
        get() = File(stateDir, HISTORY_FILENAME)

    @Synchronized
    fun readEntries(): List<SyncHistoryEntry> {
        val file = historyFile
        if (!file.exists()) return emptyList()
        return try {
            json.decodeFromString<SyncHistoryLedger>(file.readText(StandardCharsets.UTF_8)).entries
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Synchronized
    fun append(entry: SyncHistoryEntry): List<SyncHistoryEntry> {
        val bound = maxEntries.coerceAtLeast(1)
        val current = readEntries()
        val updated = buildList(minOf(current.size + 1, bound)) {
            add(entry)
            for (existing in current) {
                if (size >= bound) break
                add(existing)
            }
        }
        writeAtomically(
            historyFile,
            json.encodeToString(SyncHistoryLedger(schemaVersion = "1.0", entries = updated))
        )
        return updated
    }

    @Synchronized
    fun clear() {
        if (historyFile.exists()) {
            historyFile.delete()
        }
    }

    private fun writeAtomically(target: File, content: String) {
        if (!stateDir.exists()) {
            stateDir.mkdirs()
        }
        val tmp = File(stateDir, "${target.name}.tmp")
        tmp.writeText(content, StandardCharsets.UTF_8)
        if (!tmp.renameTo(target)) {
            if (target.exists()) {
                target.delete()
            }
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    }

    companion object {
        const val HISTORY_FILENAME = "sync_history.json"
        const val DEFAULT_MAX_ENTRIES = 200
    }
}
