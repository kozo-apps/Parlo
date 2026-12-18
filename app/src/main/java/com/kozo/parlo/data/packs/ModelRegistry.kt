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
 *
 * Large models (SenseVoice-Small int8, Whisper Base int8, NLLB-200 quantized,
 * Supertonic-3 int8, and MMS VITS Thai) are downloaded as direct uncompressed ONNX/token
 * files from official open-source releases so Android devices never stall decompressing
 * 100-200+ MB .tar.bz2 archives. Only lightweight (14-21 MB) Piper VITS voice archives
 * containing espeak-ng-data use fast streaming .tar.bz2 extraction.
 */
object ModelRegistry {

    private const val SHERPA_ASR_BASE =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models"
    private const val SHERPA_TTS_BASE =
        "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models"
    private const val NLLB_HF_BASE =
        "https://huggingface.co/Xenova/nllb-200-distilled-600M/resolve/main"
    private const val SENSE_VOICE_HF_BASE =
        "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09/resolve/main"
    private const val WHISPER_BASE_HF_BASE =
        "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base/resolve/main"
    private const val SUPERTONIC3_HF_BASE =
        "https://huggingface.co/csukuangfj2/sherpa-onnx-supertonic-3-tts-int8-2026-05-11/resolve/main"
    private const val MMS_THA_HF_BASE =
        "https://huggingface.co/csukuangfj/vits-mms-tha/resolve/main"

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

    // Direct uncompressed SenseVoice-Small int8 files (zero tar.bz2 extraction overhead)
    val sttSenseVoiceModel = ModelArtifactSpec(
        id = "stt_sense_voice_int8_model",
        type = ModelComponentType.STT,
        displayName = "SenseVoice-Small int8 Model (ZH/EN/JA)",
        url = "$SENSE_VOICE_HF_BASE/model.int8.onnx",
        archiveFormat = ArchiveFormat.RAW_FILE,
        expectedSizeBytes = 237_115_547L,
        minValidBytes = 150_000_000L,
        targetSubdir = "stt/sense-voice-int8",
        fileName = "model.int8.onnx",
        requiredExtensions = listOf(".onnx"),
        isShared = true,
    )

    val sttSenseVoiceTokens = ModelArtifactSpec(
        id = "stt_sense_voice_int8_tokens",
        type = ModelComponentType.STT,
        displayName = "SenseVoice-Small Vocabulary",
        url = "$SENSE_VOICE_HF_BASE/tokens.txt",
        archiveFormat = ArchiveFormat.RAW_FILE,
        expectedSizeBytes = 315_894L,
        minValidBytes = 100_000L,
        targetSubdir = "stt/sense-voice-int8",
        fileName = "tokens.txt",
        requiredExtensions = listOf(".txt"),
        isShared = true,
    )

    val sttSenseVoiceArtifacts: List<ModelArtifactSpec> = listOf(
        sttSenseVoiceTokens,
        sttSenseVoiceModel,
    )

    // Direct uncompressed Whisper Base int8 files (saves ~290 MB vs fp32+int8 tarball & zero extraction!)
    val sttWhisperBaseEncoder = ModelArtifactSpec(
        id = "stt_whisper_base_int8_encoder",
        type = ModelComponentType.STT,
        displayName = "Whisper Base int8 Encoder",
        url = "$WHISPER_BASE_HF_BASE/base-encoder.int8.onnx",
        archiveFormat = ArchiveFormat.RAW_FILE,
        expectedSizeBytes = 29_120_534L,
        minValidBytes = 15_000_000L,
        targetSubdir = "stt/whisper-base",
        fileName = "base-encoder.int8.onnx",
        requiredExtensions = listOf(".onnx"),
        isShared = true,
    )

    val sttWhisperBaseDecoder = ModelArtifactSpec(
        id = "stt_whisper_base_int8_decoder",
        type = ModelComponentType.STT,
        displayName = "Whisper Base int8 Decoder",
        url = "$WHISPER_BASE_HF_BASE/base-decoder.int8.onnx",
        archiveFormat = ArchiveFormat.RAW_FILE,
        expectedSizeBytes = 130_672_026L,
        minValidBytes = 80_000_000L,
        targetSubdir = "stt/whisper-base",
        fileName = "base-decoder.int8.onnx",
        requiredExtensions = listOf(".onnx"),
        isShared = true,
    )

    val sttWhisperBaseTokens = ModelArtifactSpec(
        id = "stt_whisper_base_int8_tokens",
        type = ModelComponentType.STT,
        displayName = "Whisper Base Vocabulary",
        url = "$WHISPER_BASE_HF_BASE/base-tokens.txt",
        archiveFormat = ArchiveFormat.RAW_FILE,
        expectedSizeBytes = 816_730L,
        minValidBytes = 200_000L,
        targetSubdir = "stt/whisper-base",
        fileName = "base-tokens.txt",
        requiredExtensions = listOf(".txt"),
        isShared = true,
    )

    val sttWhisperBaseArtifacts: List<ModelArtifactSpec> = listOf(
        sttWhisperBaseTokens,
        sttWhisperBaseEncoder,
        sttWhisperBaseDecoder,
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

    private val ttsEnglish = listOf(
        ModelArtifactSpec(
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
        ),
    )

    private val ttsChinese = listOf(
        ModelArtifactSpec(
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
        ),
    )

    private val ttsGerman = listOf(
        ModelArtifactSpec(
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
        ),
    )

    // Direct uncompressed Supertonic-3 int8 files for Japanese TTS (zero tar.bz2 extraction)
    private val ttsJapanese = listOf(
        ModelArtifactSpec(
            id = "tts_ja_supertonic3_tts_json",
            type = ModelComponentType.TTS,
            displayName = "Supertonic-3 Config (JA)",
            url = "$SUPERTONIC3_HF_BASE/tts.json",
            archiveFormat = ArchiveFormat.RAW_FILE,
            expectedSizeBytes = 8_253L,
            minValidBytes = 1_000L,
            targetSubdir = "tts/ja",
            fileName = "tts.json",
            requiredExtensions = listOf(".json"),
            isShared = false,
        ),
        ModelArtifactSpec(
            id = "tts_ja_supertonic3_indexer",
            type = ModelComponentType.TTS,
            displayName = "Supertonic-3 Indexer (JA)",
            url = "$SUPERTONIC3_HF_BASE/unicode_indexer.bin",
            archiveFormat = ArchiveFormat.RAW_FILE,
            expectedSizeBytes = 262_144L,
            minValidBytes = 50_000L,
            targetSubdir = "tts/ja",
            fileName = "unicode_indexer.bin",
            requiredExtensions = listOf(".bin"),
            isShared = false,
        ),
        ModelArtifactSpec(
            id = "tts_ja_supertonic3_voice",
            type = ModelComponentType.TTS,
            displayName = "Supertonic-3 Voice Styles (JA)",
            url = "$SUPERTONIC3_HF_BASE/voice.bin",
            archiveFormat = ArchiveFormat.RAW_FILE,
            expectedSizeBytes = 517_168L,
            minValidBytes = 100_000L,
            targetSubdir = "tts/ja",
            fileName = "voice.bin",
            requiredExtensions = listOf(".bin"),
            isShared = false,
        ),
        ModelArtifactSpec(
            id = "tts_ja_supertonic3_dur",
            type = ModelComponentType.TTS,
            displayName = "Supertonic-3 Duration Predictor (JA)",
            url = "$SUPERTONIC3_HF_BASE/duration_predictor.int8.onnx",
            archiveFormat = ArchiveFormat.RAW_FILE,
            expectedSizeBytes = 3_700_147L,
            minValidBytes = 1_000_000L,
            targetSubdir = "tts/ja",
            fileName = "duration_predictor.int8.onnx",
            requiredExtensions = listOf(".onnx"),
            isShared = false,
        ),
        ModelArtifactSpec(
            id = "tts_ja_supertonic3_text_enc",
            type = ModelComponentType.TTS,
            displayName = "Supertonic-3 Text Encoder (JA)",
            url = "$SUPERTONIC3_HF_BASE/text_encoder.int8.onnx",
            archiveFormat = ArchiveFormat.RAW_FILE,
            expectedSizeBytes = 36_416_150L,
            minValidBytes = 15_000_000L,
            targetSubdir = "tts/ja",
            fileName = "text_encoder.int8.onnx",
            requiredExtensions = listOf(".onnx"),
            isShared = false,
        ),
        ModelArtifactSpec(
            id = "tts_ja_supertonic3_vec_est",
            type = ModelComponentType.TTS,
            displayName = "Supertonic-3 Acoustic Model (JA)",
            url = "$SUPERTONIC3_HF_BASE/vector_estimator.int8.onnx",
            archiveFormat = ArchiveFormat.RAW_FILE,
            expectedSizeBytes = 78_400_833L,
            minValidBytes = 40_000_000L,
            targetSubdir = "tts/ja",
            fileName = "vector_estimator.int8.onnx",
            requiredExtensions = listOf(".onnx"),
            isShared = false,
        ),
        ModelArtifactSpec(
            id = "tts_ja_supertonic3_vocoder",
            type = ModelComponentType.TTS,
            displayName = "Supertonic-3 Vocoder (JA)",
            url = "$SUPERTONIC3_HF_BASE/vocoder.int8.onnx",
            archiveFormat = ArchiveFormat.RAW_FILE,
            expectedSizeBytes = 25_991_073L,
            minValidBytes = 10_000_000L,
            targetSubdir = "tts/ja",
            fileName = "vocoder.int8.onnx",
            requiredExtensions = listOf(".onnx"),
            isShared = false,
        ),
    )

    // Direct uncompressed MMS VITS Thai files (zero tar.bz2 extraction)
    private val ttsThai = listOf(
        ModelArtifactSpec(
            id = "tts_th_mms_tokens",
            type = ModelComponentType.TTS,
            displayName = "MMS VITS Thai Vocabulary",
            url = "$MMS_THA_HF_BASE/tokens.txt",
            archiveFormat = ArchiveFormat.RAW_FILE,
            expectedSizeBytes = 473L,
            minValidBytes = 100L,
            targetSubdir = "tts/th",
            fileName = "tokens.txt",
            requiredExtensions = listOf(".txt"),
            isShared = false,
        ),
        ModelArtifactSpec(
            id = "tts_th_mms_model",
            type = ModelComponentType.TTS,
            displayName = "MMS VITS Thai Voice Model",
            url = "$MMS_THA_HF_BASE/model.onnx",
            archiveFormat = ArchiveFormat.RAW_FILE,
            expectedSizeBytes = 114_042_292L,
            minValidBytes = 60_000_000L,
            targetSubdir = "tts/th",
            fileName = "model.onnx",
            requiredExtensions = listOf(".onnx"),
            isShared = false,
        ),
    )

    private val ttsMalay = listOf(
        ModelArtifactSpec(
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
        ),
    )

    val packsByLanguage: Map<Language, LanguagePackSpec> = mapOf(
        Language.ENGLISH to LanguagePackSpec(
            language = Language.ENGLISH,
            sttEngineKind = SttEngineKind.SENSE_VOICE_INT8,
            ttsEngineKind = TtsEngineKind.VITS_PIPER_INT8,
            ttsLanguageTag = "en",
            vadArtifact = sileroVad,
            sttArtifacts = sttSenseVoiceArtifacts,
            translationArtifacts = sharedTranslationArtifacts,
            ttsArtifacts = ttsEnglish,
            notes = "SenseVoice-small int8 with Silero VAD + PCM gain normalization for accented & non-native English.",
        ),
        Language.CHINESE to LanguagePackSpec(
            language = Language.CHINESE,
            sttEngineKind = SttEngineKind.SENSE_VOICE_INT8,
            ttsEngineKind = TtsEngineKind.VITS_PIPER_INT8,
            ttsLanguageTag = "zh",
            vadArtifact = sileroVad,
            sttArtifacts = sttSenseVoiceArtifacts,
            translationArtifacts = sharedTranslationArtifacts,
            ttsArtifacts = ttsChinese,
            notes = "Shared SenseVoice-small int8 STT (Mandarin + punctuation) and Piper Xiao Ya voice.",
        ),
        Language.GERMAN to LanguagePackSpec(
            language = Language.GERMAN,
            sttEngineKind = SttEngineKind.WHISPER_BASE_INT8,
            ttsEngineKind = TtsEngineKind.VITS_PIPER_INT8,
            ttsLanguageTag = "de",
            vadArtifact = sileroVad,
            sttArtifacts = sttWhisperBaseArtifacts,
            translationArtifacts = sharedTranslationArtifacts,
            ttsArtifacts = ttsGerman,
            notes = "Whisper Base multilingual int8 STT with Silero VAD and Piper Thorsten voice.",
        ),
        Language.JAPANESE to LanguagePackSpec(
            language = Language.JAPANESE,
            sttEngineKind = SttEngineKind.SENSE_VOICE_INT8,
            ttsEngineKind = TtsEngineKind.SUPERTONIC_3_INT8,
            ttsLanguageTag = "ja",
            ttsSpeakerId = 0,
            vadArtifact = sileroVad,
            sttArtifacts = sttSenseVoiceArtifacts,
            translationArtifacts = sharedTranslationArtifacts,
            ttsArtifacts = ttsJapanese,
            notes = "SenseVoice-small int8 STT and Supertonic-3 int8 offline Japanese TTS.",
        ),
        Language.THAI to LanguagePackSpec(
            language = Language.THAI,
            sttEngineKind = SttEngineKind.WHISPER_BASE_INT8,
            ttsEngineKind = TtsEngineKind.VITS_MMS,
            ttsLanguageTag = "th",
            vadArtifact = sileroVad,
            sttArtifacts = sttWhisperBaseArtifacts,
            translationArtifacts = sharedTranslationArtifacts,
            ttsArtifacts = ttsThai,
            notes = "Whisper Base multilingual int8 STT with Silero VAD and MMS VITS Thai voice.",
        ),
        Language.MALAY to LanguagePackSpec(
            language = Language.MALAY,
            sttEngineKind = SttEngineKind.WHISPER_BASE_INT8,
            ttsEngineKind = TtsEngineKind.VITS_PIPER_INT8,
            ttsLanguageTag = "ms",
            vadArtifact = sileroVad,
            sttArtifacts = sttWhisperBaseArtifacts,
            translationArtifacts = sharedTranslationArtifacts,
            ttsArtifacts = ttsMalay,
            notes = "Whisper Base multilingual int8 STT (ms) and Piper Bahasa phonetic voice.",
        ),
    )

    val allPacks: List<LanguagePackSpec> = Language.entries.map { packsByLanguage.getValue(it) }

    fun specFor(language: Language): LanguagePackSpec = packsByLanguage.getValue(language)
}
