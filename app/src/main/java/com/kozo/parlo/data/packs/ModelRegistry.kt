package com.kozo.parlo.data.packs

import com.kozo.parlo.domain.model.ArchiveFormat
import com.kozo.parlo.domain.model.Language
import com.kozo.parlo.domain.model.LanguagePackSpec
import com.kozo.parlo.domain.model.ModelArtifactSpec
import com.kozo.parlo.domain.model.ModelComponentType
import com.kozo.parlo.domain.model.SttEngineKind
import com.kozo.parlo.domain.model.TtsEngineKind

/**
 * Verified catalog of offline on-device models for Parlo's 6 supported languages.
 * All artifacts are downloaded on demand strictly from official open-source model releases:
 * - Sherpa-ONNX ASR & VAD: github.com/k2-fsa/sherpa-onnx (asr-models release)
 * - Sherpa-ONNX TTS: github.com/k2-fsa/sherpa-onnx (tts-models release)
 * - NLLB-200 Quantized ONNX Translation: huggingface.co/Xenova/nllb-200-distilled-600M
 */
object ModelRegistry {

    private const val SHERPA_ASR_BASE =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models"
    private const val SHERPA_TTS_BASE =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models"
    private const val NLLB_HF_BASE =
        "https://huggingface.co/Xenova/nllb-200-distilled-600M/resolve/main"

    val sileroVad = ModelArtifactSpec(
        id = "vad_silero_int8",
        type = ModelComponentType.VAD,
        displayName = "Silero VAD (int8)",
        url = "$SHERPA_ASR_BASE/silero_vad.int8.onnx",
        archiveFormat = ArchiveFormat.RAW_FILE,
        expectedSizeBytes = 212_860L,
        minValidBytes = 100_000L,
        targetSubdir = "vad",
        fileName = "silero_vad.int8.onnx",
        requiredExtensions = listOf(".onnx"),
        isShared = true,
    )

    val sttSenseVoiceInt8 = ModelArtifactSpec(
        id = "stt_sense_voice_int8",
        type = ModelComponentType.STT,
        displayName = "SenseVoice-Small int8 (ZH/EN/JA)",
        url = "$SHERPA_ASR_BASE/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09.tar.bz2",
        archiveFormat = ArchiveFormat.TAR_BZ2,
        expectedSizeBytes = 165_783_878L,
        minValidBytes = 100_000_000L,
        targetSubdir = "stt/sense-voice-int8",
        requiredExtensions = listOf(".onnx", ".txt"),
        isShared = true,
    )

    val sttWhisperBase = ModelArtifactSpec(
        id = "stt_whisper_base_int8",
        type = ModelComponentType.STT,
        displayName = "Whisper Base Multilingual int8 (DE/TH/MS/EN)",
        url = "$SHERPA_ASR_BASE/sherpa-onnx-whisper-base.tar.bz2",
        archiveFormat = ArchiveFormat.TAR_BZ2,
        expectedSizeBytes = 207_557_382L,
        minValidBytes = 120_000_000L,
        targetSubdir = "stt/whisper-base",
        requiredExtensions = listOf(".onnx", ".txt"),
        isShared = true,
    )

    val translationEncoder = ModelArtifactSpec(
        id = "mt_nllb_encoder_q8",
        type = ModelComponentType.TRANSLATION,
        displayName = "NLLB-200 Quantized Encoder",
        url = "$NLLB_HF_BASE/onnx/encoder_model_quantized.onnx",
        archiveFormat = ArchiveFormat.RAW_FILE,
        expectedSizeBytes = 419_120_483L,
        minValidBytes = 200_000_000L,
        targetSubdir = "mt/nllb-200-q8",
        fileName = "encoder_model_quantized.onnx",
        requiredExtensions = listOf(".onnx"),
        isShared = true,
    )

    val translationDecoder = ModelArtifactSpec(
        id = "mt_nllb_decoder_q8",
        type = ModelComponentType.TRANSLATION,
        displayName = "NLLB-200 Quantized Decoder",
        url = "$NLLB_HF_BASE/onnx/decoder_model_merged_quantized.onnx",
        archiveFormat = ArchiveFormat.RAW_FILE,
        expectedSizeBytes = 475_505_771L,
        minValidBytes = 200_000_000L,
        targetSubdir = "mt/nllb-200-q8",
        fileName = "decoder_model_merged_quantized.onnx",
        requiredExtensions = listOf(".onnx"),
        isShared = true,
    )

    val translationTokenizer = ModelArtifactSpec(
        id = "mt_nllb_tokenizer",
        type = ModelComponentType.TRANSLATION,
        displayName = "NLLB-200 Multilingual Tokenizer",
        url = "$NLLB_HF_BASE/tokenizer.json",
        archiveFormat = ArchiveFormat.RAW_FILE,
        expectedSizeBytes = 17_331_224L,
        minValidBytes = 5_000_000L,
        targetSubdir = "mt/nllb-200-q8",
        fileName = "tokenizer.json",
        requiredExtensions = listOf(".json"),
        isShared = true,
    )

    val sharedTranslationArtifacts: List<ModelArtifactSpec> = listOf(
        translationTokenizer,
        translationEncoder,
        translationDecoder,
    )

    private val ttsEnglish = ModelArtifactSpec(
        id = "tts_en_piper_amy_int8",
        type = ModelComponentType.TTS,
        displayName = "Piper VITS English (Amy int8)",
        url = "$SHERPA_TTS_BASE/vits-piper-en_US-amy-low-int8.tar.bz2",
        archiveFormat = ArchiveFormat.TAR_BZ2,
        expectedSizeBytes = 21_099_246L,
        minValidBytes = 10_000_000L,
        targetSubdir = "tts/en",
        requiredExtensions = listOf(".onnx", ".txt"),
        isShared = false,
    )

    private val ttsChinese = ModelArtifactSpec(
        id = "tts_zh_piper_xiaoya_int8",
        type = ModelComponentType.TTS,
        displayName = "Piper VITS Chinese (Xiao Ya int8)",
        url = "$SHERPA_TTS_BASE/vits-piper-zh_CN-xiao_ya-medium-int8.tar.bz2",
        archiveFormat = ArchiveFormat.TAR_BZ2,
        expectedSizeBytes = 14_016_124L,
        minValidBytes = 8_000_000L,
        targetSubdir = "tts/zh",
        requiredExtensions = listOf(".onnx", ".txt"),
        isShared = false,
    )

    private val ttsGerman = ModelArtifactSpec(
        id = "tts_de_piper_thorsten_int8",
        type = ModelComponentType.TTS,
        displayName = "Piper VITS German (Thorsten int8)",
        url = "$SHERPA_TTS_BASE/vits-piper-de_DE-thorsten-low-int8.tar.bz2",
        archiveFormat = ArchiveFormat.TAR_BZ2,
        expectedSizeBytes = 21_292_232L,
        minValidBytes = 10_000_000L,
        targetSubdir = "tts/de",
        requiredExtensions = listOf(".onnx", ".txt"),
        isShared = false,
    )

    private val ttsJapanese = ModelArtifactSpec(
        id = "tts_ja_supertonic3_int8",
        type = ModelComponentType.TTS,
        displayName = "Supertonic-3 int8 (Japanese)",
        url = "$SHERPA_TTS_BASE/sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2",
        archiveFormat = ArchiveFormat.TAR_BZ2,
        expectedSizeBytes = 128_774_318L,
        minValidBytes = 70_000_000L,
        targetSubdir = "tts/ja",
        requiredExtensions = listOf(".onnx", ".bin"),
        isShared = false,
    )

    private val ttsThai = ModelArtifactSpec(
        id = "tts_th_mms_vits",
        type = ModelComponentType.TTS,
        displayName = "MMS VITS Thai Voice",
        url = "$SHERPA_TTS_BASE/vits-mms-tha.tar.bz2",
        archiveFormat = ArchiveFormat.TAR_BZ2,
        expectedSizeBytes = 107_763_751L,
        minValidBytes = 50_000_000L,
        targetSubdir = "tts/th",
        requiredExtensions = listOf(".onnx", ".txt"),
        isShared = false,
    )

    private val ttsMalay = ModelArtifactSpec(
        id = "tts_ms_piper_bahasa_int8",
        type = ModelComponentType.TTS,
        displayName = "Piper VITS Bahasa (Malay/ID int8)",
        url = "$SHERPA_TTS_BASE/vits-piper-id_ID-news_tts-medium-int8.tar.bz2",
        archiveFormat = ArchiveFormat.TAR_BZ2,
        expectedSizeBytes = 21_046_435L,
        minValidBytes = 10_000_000L,
        targetSubdir = "tts/ms",
        requiredExtensions = listOf(".onnx", ".txt"),
        isShared = false,
    )

    val packsByLanguage: Map<Language, LanguagePackSpec> = mapOf(
        Language.ENGLISH to LanguagePackSpec(
            language = Language.ENGLISH,
            sttEngineKind = SttEngineKind.SENSE_VOICE_INT8,
            ttsEngineKind = TtsEngineKind.VITS_PIPER_INT8,
            ttsLanguageTag = "en",
            vadArtifact = sileroVad,
            sttArtifact = sttSenseVoiceInt8,
            translationArtifacts = sharedTranslationArtifacts,
            ttsArtifact = ttsEnglish,
            notes = "SenseVoice-small int8 with Silero VAD + PCM gain normalization for accented & non-native English.",
        ),
        Language.CHINESE to LanguagePackSpec(
            language = Language.CHINESE,
            sttEngineKind = SttEngineKind.SENSE_VOICE_INT8,
            ttsEngineKind = TtsEngineKind.VITS_PIPER_INT8,
            ttsLanguageTag = "zh",
            vadArtifact = sileroVad,
            sttArtifact = sttSenseVoiceInt8,
            translationArtifacts = sharedTranslationArtifacts,
            ttsArtifact = ttsChinese,
            notes = "Shared SenseVoice-small int8 STT (Mandarin + punctuation) and Piper Xiao Ya voice.",
        ),
        Language.GERMAN to LanguagePackSpec(
            language = Language.GERMAN,
            sttEngineKind = SttEngineKind.WHISPER_BASE_INT8,
            ttsEngineKind = TtsEngineKind.VITS_PIPER_INT8,
            ttsLanguageTag = "de",
            vadArtifact = sileroVad,
            sttArtifact = sttWhisperBase,
            translationArtifacts = sharedTranslationArtifacts,
            ttsArtifact = ttsGerman,
            notes = "Whisper Base multilingual int8 STT with Silero VAD and Piper Thorsten voice.",
        ),
        Language.JAPANESE to LanguagePackSpec(
            language = Language.JAPANESE,
            sttEngineKind = SttEngineKind.SENSE_VOICE_INT8,
            ttsEngineKind = TtsEngineKind.SUPERTONIC_3_INT8,
            ttsLanguageTag = "ja",
            ttsSpeakerId = 0,
            vadArtifact = sileroVad,
            sttArtifact = sttSenseVoiceInt8,
            translationArtifacts = sharedTranslationArtifacts,
            ttsArtifact = ttsJapanese,
            notes = "SenseVoice-small int8 STT and Supertonic-3 int8 offline Japanese TTS.",
        ),
        Language.THAI to LanguagePackSpec(
            language = Language.THAI,
            sttEngineKind = SttEngineKind.WHISPER_BASE_INT8,
            ttsEngineKind = TtsEngineKind.VITS_MMS,
            ttsLanguageTag = "th",
            vadArtifact = sileroVad,
            sttArtifact = sttWhisperBase,
            translationArtifacts = sharedTranslationArtifacts,
            ttsArtifact = ttsThai,
            notes = "Whisper Base multilingual int8 STT with Silero VAD and MMS VITS Thai voice.",
        ),
        Language.MALAY to LanguagePackSpec(
            language = Language.MALAY,
            sttEngineKind = SttEngineKind.WHISPER_BASE_INT8,
            ttsEngineKind = TtsEngineKind.VITS_PIPER_INT8,
            ttsLanguageTag = "ms",
            vadArtifact = sileroVad,
            sttArtifact = sttWhisperBase,
            translationArtifacts = sharedTranslationArtifacts,
            ttsArtifact = ttsMalay,
            notes = "Whisper Base multilingual int8 STT (ms) and Piper Bahasa phonetic voice.",
        ),
    )

    val allPacks: List<LanguagePackSpec> = Language.entries.map { packsByLanguage.getValue(it) }

    fun specFor(language: Language): LanguagePackSpec = packsByLanguage.getValue(language)
}
