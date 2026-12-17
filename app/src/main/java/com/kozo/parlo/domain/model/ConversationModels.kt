package com.kozo.parlo.domain.model

enum class SpeakerSide {
    USER,
    LOCAL,
}

enum class PaneFocus(val userWeight: Float, val localWeight: Float) {
    USER_DOMINANT(userWeight = 0.75f, localWeight = 0.25f),
    LOCAL_DOMINANT(userWeight = 0.25f, localWeight = 0.75f),
}

enum class RecordingMode {
    IDLE,
    HOLD_TO_TALK,
    HANDS_FREE_LOCKED,
    PROCESSING,
}

data class ConversationTurn(
    val id: String,
    val speaker: SpeakerSide,
    val sourceLanguage: Language,
    val targetLanguage: Language,
    val sourceText: String,
    val translatedText: String,
    val timestampMs: Long,
    val isPartial: Boolean = false,
    val errorMessage: String? = null,
)

data class ActiveCaptureUi(
    val activeSpeaker: SpeakerSide? = null,
    val mode: RecordingMode = RecordingMode.IDLE,
    val partialSourceText: String = "",
    val partialTranslatedText: String = "",
    val audioLevel: Float = 0f,
)
