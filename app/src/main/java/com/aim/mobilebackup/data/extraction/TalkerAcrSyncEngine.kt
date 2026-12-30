package com.aim.mobilebackup.data.extraction

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import com.aim.mobilebackup.data.archiver.AudioAttachmentStream
import com.aim.mobilebackup.data.archiver.AudioPayloadItem
import com.aim.mobilebackup.data.archiver.DeltaXmlSerializer
import com.aim.mobilebackup.data.model.DeltaSyncConfig
import com.aim.mobilebackup.data.model.SyncedAudioManifest
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

enum class TalkerStorageMode {
    ALL_FILES_FAST_PATH,
    SAF_CUSTOM_FOLDER,
    NOT_GRANTED
}

data class TalkerStorageStatus(
    val mode: TalkerStorageMode,
    val resolvedPathLabel: String,
    val isAccessible: Boolean
)

/**
 * Dual-mode, strictly read-only Stream 4 audio scanner (A.I.M. Recorder + TalkerACR):
 * 1. Primary Fast Path: MANAGE_EXTERNAL_STORAGE scanning Documents/AIMRecorder/All,
 *    Documents/TalkerACR/All, and legacy TalkerACR/All via native java.io.File
 *    (< 50 ms across 15,000+ audio files and .props JSON sidecars).
 * 2. Optional Custom Override: SAF DocumentsContract cursor query (never DocumentFile.listFiles())
 *    for microSD or custom recorder directories.
 *
 * Delta ZIP v1 compatibility: ships discovered audio and .props JSON sidecars intact under
 * audio/TalkerACR/All so aim-calendar's ingest_receiver unpacks both A.I.M. Recorder v2 sidecars
 * and TalkerACR recordings seamlessly with zero wire-contract breakage.
 */
class TalkerAcrSyncEngine(private val context: Context) {

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Environment.isExternalStorageManager()
            } catch (_: Exception) {
                false
            }
        } else {
            true
        }
    }

    fun getDefaultTalkerDirs(
        enabledAudioSources: Set<String> = AudioSourceRegistry.DEFAULT_ENABLED_IDS
    ): List<File> {
        return AudioSourceRegistry.resolveDirsForEnabledSources(
            Environment.getExternalStorageDirectory(),
            enabledAudioSources
        )
    }

    fun inspectAudioSources(enabledAudioSources: Set<String>): List<AudioSourceInspection> {
        val normalized = AudioSourceRegistry.normalizeEnabledIds(enabledAudioSources)
        if (!hasAllFilesAccess()) {
            return AudioSourceRegistry.ALL_PROFILES.map { profile ->
                AudioSourceInspection(
                    profile = profile,
                    detectedDirs = emptyList(),
                    audioFileCount = 0,
                    isEnabled = profile.id in normalized
                )
            }
        }
        return AudioSourceRegistry.inspectAllSources(
            Environment.getExternalStorageDirectory(),
            normalized
        )
    }

    fun inspectStorageStatus(
        safTreeUriString: String?,
        enabledAudioSources: Set<String> = AudioSourceRegistry.DEFAULT_ENABLED_IDS
    ): TalkerStorageStatus {
        if (!safTreeUriString.isNullOrBlank()) {
            val uri = Uri.parse(safTreeUriString)
            val persisted = context.contentResolver.persistedUriPermissions.any {
                it.uri == uri && it.isReadPermission
            }
            return TalkerStorageStatus(
                mode = if (persisted) TalkerStorageMode.SAF_CUSTOM_FOLDER else TalkerStorageMode.NOT_GRANTED,
                resolvedPathLabel = if (persisted) "Custom SAF Folder" else "SAF Permission Lost — Re-select Folder",
                isAccessible = persisted
            )
        }

        if (hasAllFilesAccess()) {
            val storageRoot = Environment.getExternalStorageDirectory()
            val normalized = AudioSourceRegistry.normalizeEnabledIds(enabledAudioSources)
            val existingDirs = AudioSourceRegistry.resolveDirsForEnabledSources(storageRoot, normalized)
            val label = when {
                normalized.isEmpty() -> "No recorders enabled in Streams settings"
                existingDirs.isNotEmpty() -> AudioSourceRegistry.formatActiveSourcesLabel(normalized, hasSafOverride = false)
                else -> "Waiting for recordings in enabled sources"
            }
            return TalkerStorageStatus(
                mode = TalkerStorageMode.ALL_FILES_FAST_PATH,
                resolvedPathLabel = label,
                isAccessible = existingDirs.isNotEmpty()
            )
        }

        return TalkerStorageStatus(
            mode = TalkerStorageMode.NOT_GRANTED,
            resolvedPathLabel = "Grant All Files Access or choose a SAF folder",
            isAccessible = false
        )
    }

    fun discoverAudioFiles(
        safTreeUriString: String?,
        enabledAudioSources: Set<String> = AudioSourceRegistry.DEFAULT_ENABLED_IDS
    ): List<DiscoveredAudioFile> {
        return if (!safTreeUriString.isNullOrBlank()) {
            discoverViaSafDocumentsContract(Uri.parse(safTreeUriString))
        } else if (hasAllFilesAccess()) {
            discoverAcrossNativeDirs(getDefaultTalkerDirs(enabledAudioSources))
        } else {
            emptyList()
        }
    }

    fun planAudioBatch(
        config: DeltaSyncConfig,
        syncedManifest: SyncedAudioManifest
    ): Pair<AudioBatchPlan, List<AudioPayloadItem>> {
        if (!config.includeTalkerAudio) {
            val emptyPlan = AudioBatchPlan(
                selected = emptyList(),
                totalDiscoveredCount = 0,
                totalPendingCount = 0,
                remainingAfterBatchCount = 0,
                skippedByCutoffCount = 0,
                skippedAlreadySyncedCount = 0,
                skippedOversizeCount = 0,
                batchBytes = 0L
            )
            return emptyPlan to emptyList()
        }

        val discovered = discoverAudioFiles(config.talkerSafTreeUri, config.enabledAudioSources)
        val plan = TalkerAcrDiffPlanner.planNextBatch(
            discoveredFiles = discovered,
            syncedManifest = syncedManifest,
            baselineCutoffDate = config.audioBaselineCutoffDate,
            maxBatchBytes = config.maxAudioBatchBytes,
            maxBatchCount = config.maxAudioBatchCount
        )

        val isSaf = !config.talkerSafTreeUri.isNullOrBlank()
        val payloadItems = plan.selected.map { item ->
            AudioPayloadItem(
                relativePath = item.relativePath,
                sizeBytes = item.sizeBytes,
                lastModifiedMs = item.lastModifiedMs,
                openAudioStream = { openReadOnlyStream(item.sourceRef, isSaf) },
                sidecarRelativePath = item.sidecarRelativePath,
                openSidecarStream = item.sidecarSourceRef?.let { ref ->
                    { openReadOnlyStream(ref, isSaf) }
                },
                attachmentStreams = item.attachments.map { att ->
                    AudioAttachmentStream(
                        relativePath = att.relativePath,
                        openStream = { openReadOnlyStream(att.sourceRef, isSaf) }
                    )
                }
            )
        }

        return plan to payloadItems
    }

    /**
     * Primary Fast Path: scans Documents/AIMRecorder/All, Documents/TalkerACR/All,
     * and TalkerACR/All (plus .props) via native java.io.File.
     */
    internal fun discoverViaNativeFileApi(talkerDir: File): List<DiscoveredAudioFile> =
        discoverNativeDirStatic(talkerDir)

    /**
     * Optional Custom Override: direct DocumentsContract cursor queries (fast over 15k+ files;
     * avoids DocumentFile.listFiles() IPC bottleneck).
     */
    private fun discoverViaSafDocumentsContract(treeUri: Uri): List<DiscoveredAudioFile> {
        val resolver = context.contentResolver
        val rootDocId = try {
            DocumentsContract.getTreeDocumentId(treeUri)
        } catch (_: Exception) {
            return emptyList()
        }

        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, rootDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )

        var propsDocId: String? = null
        val rawAudioRows = mutableListOf<SafRow>()

        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)

            while (cursor.moveToNext()) {
                val docId = if (idIdx != -1) cursor.getString(idIdx) else continue
                val name = if (nameIdx != -1) cursor.getString(nameIdx) else continue
                val mime = if (mimeIdx != -1) cursor.getString(mimeIdx) else ""
                val size = if (sizeIdx != -1 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                val lastMod = if (modIdx != -1 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L

                if (mime == DocumentsContract.Document.MIME_TYPE_DIR && name == ".props") {
                    propsDocId = docId
                } else if (TalkerAcrDiffPlanner.isSupportedAudioFileName(name)) {
                    rawAudioRows.add(SafRow(docId, name, size, lastMod))
                }
            }
        }

        val sidecarByName = hashMapOf<String, SafRow>()
        val mediaRows = mutableListOf<SafRow>()
        val resolvedPropsDocId = propsDocId
        if (resolvedPropsDocId != null) {
            var mediaDocId: String? = null
            val propsChildrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, resolvedPropsDocId)
            resolver.query(propsChildrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                while (cursor.moveToNext()) {
                    val docId = if (idIdx != -1) cursor.getString(idIdx) else continue
                    val name = if (nameIdx != -1) cursor.getString(nameIdx) else continue
                    val mime = if (mimeIdx != -1) cursor.getString(mimeIdx) else ""
                    val size = if (sizeIdx != -1 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val lastMod = if (modIdx != -1 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR && name == "media") {
                        mediaDocId = docId
                    } else if (name.endsWith(".json", ignoreCase = true)) {
                        sidecarByName[name] = SafRow(docId, name, size, lastMod)
                    }
                }
            }
            val resolvedMediaDocId = mediaDocId
            if (resolvedMediaDocId != null) {
                val mediaChildrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, resolvedMediaDocId)
                resolver.query(mediaChildrenUri, projection, null, null, null)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                    while (cursor.moveToNext()) {
                        val docId = if (idIdx != -1) cursor.getString(idIdx) else continue
                        val name = if (nameIdx != -1) cursor.getString(nameIdx) else continue
                        val size = if (sizeIdx != -1 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                        val lastMod = if (modIdx != -1 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                        if (TalkerAcrDiffPlanner.isSupportedBookmarkAttachmentName(name)) {
                            mediaRows.add(SafRow(docId, name, size, lastMod))
                        }
                    }
                }
            }
        }

        return rawAudioRows.map { row ->
            val safeName = DeltaXmlSerializer.sanitizePathSegment(row.name)
            val stem = row.name.substringBeforeLast('.')
            val sidecar = sidecarByName["${row.name}.json"] ?: sidecarByName["$stem.json"]
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, row.docId).toString()
            val sidecarUri = sidecar?.let {
                DocumentsContract.buildDocumentUriUsingTree(treeUri, it.docId).toString()
            }
            val safeSidecarName = sidecar?.let { DeltaXmlSerializer.sanitizePathSegment(it.name) }
            val matchedAttachments = mediaRows
                .filter { it.name.startsWith("${stem}_") || it.name.startsWith("${row.name}_") }
                .sortedBy { it.name }
                .map { att ->
                    val safeAttName = DeltaXmlSerializer.sanitizePathSegment(att.name)
                    AudioAttachmentRef(
                        relativePath = "$ZIP_AUDIO_PREFIX/.props/media/$safeAttName",
                        sizeBytes = att.sizeBytes,
                        sourceRef = DocumentsContract.buildDocumentUriUsingTree(treeUri, att.docId).toString()
                    )
                }

            DiscoveredAudioFile(
                fileName = row.name,
                relativePath = "$ZIP_AUDIO_PREFIX/$safeName",
                sizeBytes = row.sizeBytes,
                lastModifiedMs = row.lastModifiedMs,
                sourceRef = docUri,
                sidecarRelativePath = safeSidecarName?.let { "$ZIP_AUDIO_PREFIX/.props/$it" },
                sidecarSizeBytes = sidecar?.sizeBytes ?: 0L,
                sidecarSourceRef = sidecarUri,
                attachments = matchedAttachments
            )
        }
    }

    private fun openReadOnlyStream(sourceRef: String, isSaf: Boolean): InputStream? {
        return try {
            if (isSaf) {
                context.contentResolver.openInputStream(Uri.parse(sourceRef))
            } else {
                FileInputStream(File(sourceRef))
            }
        } catch (_: Exception) {
            null
        }
    }

    private data class SafRow(
        val docId: String,
        val name: String,
        val sizeBytes: Long,
        val lastModifiedMs: Long
    )

    companion object {
        const val AIM_RECORDER_SUBPATH = "Documents/AIMRecorder/All"
        const val DOCUMENTS_TALKER_SUBPATH = "Documents/TalkerACR/All"
        const val DEFAULT_TALKER_SUBPATH = "TalkerACR/All"
        val DEFAULT_AUDIO_SUBPATHS = listOf(
            AIM_RECORDER_SUBPATH,
            DOCUMENTS_TALKER_SUBPATH,
            DEFAULT_TALKER_SUBPATH
        )
        val DEFAULT_TALKER_SUBPATHS = DEFAULT_AUDIO_SUBPATHS
        const val ZIP_AUDIO_PREFIX = "audio/TalkerACR/All"

        fun resolveDefaultTalkerDirs(externalStorageRoot: File): List<File> {
            return DEFAULT_AUDIO_SUBPATHS
                .map { File(externalStorageRoot, it) }
                .filter { it.exists() && it.isDirectory }
        }

        fun formatResolvedPathLabel(externalStorageRoot: File, existingDirs: List<File>): String {
            if (existingDirs.isEmpty()) {
                return "Documents/AIMRecorder/All or TalkerACR/All (not found yet)"
            }
            val rootPrefix = externalStorageRoot.absolutePath.trimEnd('/', '\\')
            return existingDirs.joinToString(" + ") { dir ->
                val abs = dir.absolutePath
                if (abs.startsWith(rootPrefix) && abs.length > rootPrefix.length + 1) {
                    abs.substring(rootPrefix.length + 1).replace('\\', '/')
                } else {
                    abs
                }
            }
        }

        fun discoverAcrossNativeDirs(dirs: List<File>): List<DiscoveredAudioFile> {
            val byRelativePath = LinkedHashMap<String, DiscoveredAudioFile>()
            for (dir in dirs) {
                for (item in discoverNativeDirStatic(dir)) {
                    val existing = byRelativePath[item.relativePath]
                    if (existing == null || item.lastModifiedMs > existing.lastModifiedMs) {
                        byRelativePath[item.relativePath] = item
                    }
                }
            }
            return byRelativePath.values.toList()
        }

        internal fun discoverNativeDirStatic(talkerDir: File): List<DiscoveredAudioFile> {
            if (!talkerDir.exists() || !talkerDir.isDirectory) return emptyList()

            val propsDir = File(talkerDir, ".props")
            val sidecarMap = hashMapOf<String, File>()
            val mediaFiles = mutableListOf<File>()
            if (propsDir.exists() && propsDir.isDirectory) {
                propsDir.listFiles()?.forEach { propFile ->
                    if (propFile.isFile && propFile.name.endsWith(".json", ignoreCase = true)) {
                        sidecarMap[propFile.name] = propFile
                    }
                }
                val mediaDir = File(propsDir, "media")
                if (mediaDir.exists() && mediaDir.isDirectory) {
                    mediaDir.listFiles()?.forEach { mediaFile ->
                        if (mediaFile.isFile && TalkerAcrDiffPlanner.isSupportedBookmarkAttachmentName(mediaFile.name)) {
                            mediaFiles.add(mediaFile)
                        }
                    }
                }
            }

            val results = mutableListOf<DiscoveredAudioFile>()
            talkerDir.listFiles()?.forEach { file ->
                if (!file.isFile) return@forEach
                val fileName = file.name
                if (!TalkerAcrDiffPlanner.isSupportedAudioFileName(fileName)) return@forEach

                val safeName = DeltaXmlSerializer.sanitizePathSegment(fileName)
                val stem = fileName.substringBeforeLast('.')
                val matchedSidecar = sidecarMap["$fileName.json"] ?: sidecarMap["$stem.json"]
                val safeSidecarName = matchedSidecar?.let { DeltaXmlSerializer.sanitizePathSegment(it.name) }
                val matchedAttachments = mediaFiles
                    .filter { it.name.startsWith("${stem}_") || it.name.startsWith("${fileName}_") }
                    .sortedBy { it.name }
                    .map { attFile ->
                        val safeAttName = DeltaXmlSerializer.sanitizePathSegment(attFile.name)
                        AudioAttachmentRef(
                            relativePath = "$ZIP_AUDIO_PREFIX/.props/media/$safeAttName",
                            sizeBytes = attFile.length(),
                            sourceRef = attFile.absolutePath
                        )
                    }

                results.add(
                    DiscoveredAudioFile(
                        fileName = fileName,
                        relativePath = "$ZIP_AUDIO_PREFIX/$safeName",
                        sizeBytes = file.length(),
                        lastModifiedMs = file.lastModified(),
                        sourceRef = file.absolutePath,
                        sidecarRelativePath = safeSidecarName?.let { "$ZIP_AUDIO_PREFIX/.props/$it" },
                        sidecarSizeBytes = matchedSidecar?.length() ?: 0L,
                        sidecarSourceRef = matchedSidecar?.absolutePath,
                        attachments = matchedAttachments
                    )
                )
            }
            return results
        }
    }
}
