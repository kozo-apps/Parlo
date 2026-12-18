package com.kozo.parlo.domain.model

enum class ModelComponentType {
    VAD,
    STT,
    TRANSLATION,
    TTS,
}

enum class ArchiveFormat {
    RAW_FILE,
    TAR_BZ2,
}

enum class SttEngineKind {
    SENSE_VOICE_INT8,
    WHISPER_BASE_INT8,
}

enum class TtsEngineKind {
    VITS_PIPER_INT8,
    VITS_MMS,
    SUPERTONIC_3_INT8,
}

data class ModelArtifactSpec(
    val id: String,
    val type: ModelComponentType,
    val displayName: String,
    val url: String,
    val archiveFormat: ArchiveFormat,
    val expectedSizeBytes: Long,
    val minValidBytes: Long,
    val targetSubdir: String,
    val fileName: String? = null,
    val requiredExtensions: List<String> = listOf(".onnx"),
    val expectedSha256: String? = null,
    val isShared: Boolean = false,
)

data class LanguagePackSpec(
    val language: Language,
    val sttEngineKind: SttEngineKind,
    val ttsEngineKind: TtsEngineKind,
    val ttsLanguageTag: String,
    val ttsSpeakerId: Int = 0,
    val vadArtifact: ModelArtifactSpec,
    val sttArtifacts: List<ModelArtifactSpec>,
    val translationArtifacts: List<ModelArtifactSpec>,
    val ttsArtifacts: List<ModelArtifactSpec>,
    val notes: String = "",
) {
    val allArtifacts: List<ModelArtifactSpec>
        get() = listOf(vadArtifact) + sttArtifacts + translationArtifacts + ttsArtifacts

    val totalDownloadBytes: Long
        get() = allArtifacts.sumOf { it.expectedSizeBytes }

    val uniqueLanguageOnlyBytes: Long
        get() = allArtifacts.filterNot { it.isShared }.sumOf { it.expectedSizeBytes }
}

enum class PackDownloadStage {
    NOT_INSTALLED,
    DOWNLOADING,
    VERIFYING,
    EXTRACTING,
    INSTALLED,
    CANCELLED,
    FAILED,
}

data class ComponentInstallStatus(
    val type: ModelComponentType,
    val name: String,
    val isInstalled: Boolean,
    val sizeBytes: Long,
)

data class LanguagePackStatus(
    val language: Language,
    val spec: LanguagePackSpec,
    val stage: PackDownloadStage,
    val progress: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = spec.totalDownloadBytes,
    val activeComponentLabel: String? = null,
    val installedSizeBytes: Long = 0L,
    val componentStatuses: List<ComponentInstallStatus> = emptyList(),
    val errorMessage: String? = null,
) {
    val isInstalled: Boolean
        get() = stage == PackDownloadStage.INSTALLED

    val isBusy: Boolean
        get() = stage == PackDownloadStage.DOWNLOADING ||
            stage == PackDownloadStage.VERIFYING ||
            stage == PackDownloadStage.EXTRACTING
}
