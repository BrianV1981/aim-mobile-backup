package com.example.smsbackuprestore.data.extraction

import java.io.File

data class AudioSourceProfile(
    val id: String,
    val displayName: String,
    val shortBadge: String,
    val formatHint: String,
    val relativeSubpaths: List<String>,
    val supportsInstantHandshake: Boolean = false
)

data class AudioSourceInspection(
    val profile: AudioSourceProfile,
    val detectedDirs: List<File>,
    val audioFileCount: Int,
    val isEnabled: Boolean
) {
    val isDetected: Boolean
        get() = detectedDirs.isNotEmpty()
}

/**
 * Pure-JVM Universal Audio Source Registry supporting A.I.M. Recorder and popular Android
 * call/voice recorders out of the box with per-source selection and seamless migration.
 */
object AudioSourceRegistry {
    const val ID_AIM_RECORDER = "aim_recorder"
    const val ID_TALKER_ACR = "talker_acr"
    const val ID_CUBE_ACR = "cube_acr"
    const val ID_SAMSUNG_CALL = "samsung_call"
    const val ID_ACR_PHONE = "acr_phone"
    const val ID_STOCK_RECORDER = "stock_recorder"

    val ALL_PROFILES: List<AudioSourceProfile> = listOf(
        AudioSourceProfile(
            id = ID_AIM_RECORDER,
            displayName = "A.I.M. Recorder",
            shortBadge = "A.I.M. RECORDER",
            formatHint = ".m4a/.ogg/.flac · INSTANT",
            relativeSubpaths = listOf("Documents/AIMRecorder/All"),
            supportsInstantHandshake = true
        ),
        AudioSourceProfile(
            id = ID_TALKER_ACR,
            displayName = "Talker ACR",
            shortBadge = "TALKER ACR",
            formatHint = ".amr · .props",
            relativeSubpaths = listOf("Documents/TalkerACR/All", "TalkerACR/All")
        ),
        AudioSourceProfile(
            id = ID_CUBE_ACR,
            displayName = "Cube ACR",
            shortBadge = "CUBE ACR",
            formatHint = ".amr/.m4a · .props",
            relativeSubpaths = listOf(
                "CubeCallRecorder/All",
                "Documents/CubeCallRecorder/All",
                "Recordings/CubeCallRecorder"
            )
        ),
        AudioSourceProfile(
            id = ID_SAMSUNG_CALL,
            displayName = "Samsung Call Recorder",
            shortBadge = "SAMSUNG CALL",
            formatHint = ".m4a · Built-in",
            relativeSubpaths = listOf("Recordings/Call", "Call")
        ),
        AudioSourceProfile(
            id = ID_ACR_PHONE,
            displayName = "ACR Phone (NLL)",
            shortBadge = "ACR PHONE",
            formatHint = ".m4a/.ogg · NLL",
            relativeSubpaths = listOf("Recordings/ACRPhone", "NLL/ACRPhone")
        ),
        AudioSourceProfile(
            id = ID_STOCK_RECORDER,
            displayName = "Stock / Voice Recorder",
            shortBadge = "VOICE RECORDER",
            formatHint = ".m4a/.wav/.ogg",
            relativeSubpaths = listOf(
                "Sounds/CallRecordings",
                "Recordings/Voice Recorder",
                "MIUI/sound_recorder/call_rec"
            )
        )
    )

    val DEFAULT_ENABLED_IDS: Set<String> = linkedSetOf(ID_AIM_RECORDER, ID_TALKER_ACR)

    private val profileById: Map<String, AudioSourceProfile> = ALL_PROFILES.associateBy { it.id }

    fun findById(id: String): AudioSourceProfile? = profileById[id]

    fun normalizeEnabledIds(rawIds: Set<String>?): Set<String> {
        if (rawIds == null) return DEFAULT_ENABLED_IDS
        val valid = linkedSetOf<String>()
        for (profile in ALL_PROFILES) {
            if (profile.id in rawIds) {
                valid.add(profile.id)
            }
        }
        return valid
    }

    fun encodeEnabledIdsCsv(enabledIds: Set<String>): String {
        return normalizeEnabledIds(enabledIds).joinToString(",")
    }

    fun decodeEnabledIdsCsv(csv: String?): Set<String> {
        if (csv == null) return DEFAULT_ENABLED_IDS
        if (csv.isBlank()) return emptySet()
        val parsed = csv.split(',')
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toSet()
        return normalizeEnabledIds(parsed)
    }

    fun resolveDirsForProfile(externalStorageRoot: File, profile: AudioSourceProfile): List<File> {
        return profile.relativeSubpaths
            .map { File(externalStorageRoot, it) }
            .filter { it.exists() && it.isDirectory }
    }

    fun resolveDirsForEnabledSources(externalStorageRoot: File, enabledIds: Set<String>): List<File> {
        val normalized = normalizeEnabledIds(enabledIds)
        val seenPaths = hashSetOf<String>()
        val dirs = mutableListOf<File>()
        for (profile in ALL_PROFILES) {
            if (profile.id !in normalized) continue
            for (dir in resolveDirsForProfile(externalStorageRoot, profile)) {
                val key = dir.absolutePath
                if (seenPaths.add(key)) {
                    dirs.add(dir)
                }
            }
        }
        return dirs
    }

    fun inspectAllSources(
        externalStorageRoot: File,
        enabledIds: Set<String>
    ): List<AudioSourceInspection> {
        val normalized = normalizeEnabledIds(enabledIds)
        return ALL_PROFILES.map { profile ->
            val dirs = resolveDirsForProfile(externalStorageRoot, profile)
            val uniqueNames = hashSetOf<String>()
            for (dir in dirs) {
                dir.listFiles()?.forEach { file ->
                    if (file.isFile && TalkerAcrDiffPlanner.isSupportedAudioFileName(file.name)) {
                        uniqueNames.add(file.name)
                    }
                }
            }
            AudioSourceInspection(
                profile = profile,
                detectedDirs = dirs,
                audioFileCount = uniqueNames.size,
                isEnabled = profile.id in normalized
            )
        }
    }

    fun formatDashboardTitle(
        enabledIds: Set<String>,
        hasSafOverride: Boolean,
        includeAudio: Boolean
    ): String {
        if (!includeAudio) return "AUDIO OFF"
        if (hasSafOverride) return "CUSTOM AUDIO"
        val activeProfiles = ALL_PROFILES.filter { it.id in normalizeEnabledIds(enabledIds) }
        return when (activeProfiles.size) {
            0 -> "NO RECORDER"
            1 -> activeProfiles.single().shortBadge
            else -> "${activeProfiles.size} RECORDERS"
        }
    }

    fun formatActiveSourcesLabel(
        enabledIds: Set<String>,
        hasSafOverride: Boolean
    ): String {
        if (hasSafOverride) return "Custom SAF Folder"
        val activeProfiles = ALL_PROFILES.filter { it.id in normalizeEnabledIds(enabledIds) }
        return if (activeProfiles.isEmpty()) {
            "No recorders selected"
        } else {
            activeProfiles.joinToString(" + ") { it.displayName }
        }
    }
}
