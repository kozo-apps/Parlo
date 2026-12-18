package com.kozo.parlo.engine.stt

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import com.kozo.parlo.data.packs.LanguagePackManager
import com.kozo.parlo.data.packs.ModelRegistry
import com.kozo.parlo.domain.model.Language
import com.kozo.parlo.domain.model.SttEngineKind
import com.kozo.parlo.engine.audio.AndroidAudioCaptureSource
import com.kozo.parlo.engine.audio.AudioGainNormalizer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File

data class SttTranscriptResult(
    val text: String,
    val detectedLanguage: String? = null,
    val usedEngine: String = "",
)

interface OfflineSttEngine {
    suspend fun transcribePartial(
        samples: FloatArray,
        language: Language,
        accentBoostEnabled: Boolean = true,
        timeoutMs: Long = 5_000L,
    ): SttTranscriptResult

    suspend fun transcribeFinal(
        samples: FloatArray,
        language: Language,
        accentBoostEnabled: Boolean = true,
        timeoutMs: Long = 12_000L,
    ): SttTranscriptResult

    fun release()
}

class SherpaOfflineSttEngine(
    private val packManager: LanguagePackManager,
    private val normalizer: AudioGainNormalizer = AudioGainNormalizer(),
    private val inferenceDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : OfflineSttEngine {

    private val mutex = Mutex()
    private var cachedKey: String? = null
    private var cachedRecognizer: OfflineRecognizer? = null
    private var cachedVad: Vad? = null

    override suspend fun transcribePartial(
        samples: FloatArray,
        language: Language,
        accentBoostEnabled: Boolean,
        timeoutMs: Long,
    ): SttTranscriptResult = transcribeInternal(
        samples = samples,
        language = language,
        accentBoostEnabled = accentBoostEnabled,
        useVadTrim = false,
        timeoutMs = timeoutMs,
    )

    override suspend fun transcribeFinal(
        samples: FloatArray,
        language: Language,
        accentBoostEnabled: Boolean,
        timeoutMs: Long,
    ): SttTranscriptResult = transcribeInternal(
        samples = samples,
        language = language,
        accentBoostEnabled = accentBoostEnabled,
        useVadTrim = true,
        timeoutMs = timeoutMs,
    )

    private suspend fun transcribeInternal(
        samples: FloatArray,
        language: Language,
        accentBoostEnabled: Boolean,
        useVadTrim: Boolean,
        timeoutMs: Long,
    ): SttTranscriptResult = withTimeout(timeoutMs) {
        withContext(inferenceDispatcher) {
            if (samples.size < AndroidAudioCaptureSource.SAMPLE_RATE_HZ / 10) {
                return@withContext SttTranscriptResult(text = "")
            }

            mutex.withLock {
                val spec = ModelRegistry.specFor(language)
                val normalized = normalizer.normalizeUtterance(samples)

                // For final decoding, run Silero VAD segmentation if available to strip leading/trailing noise
                val speechSamples = if (useVadTrim) {
                    extractSpeechWithVad(normalized)
                } else {
                    normalized
                }
                if (speechSamples.isEmpty()) {
                    return@withContext SttTranscriptResult(text = "")
                }

                // Prefer SenseVoice-small int8 for ZH/EN/JA (strong accent robustness + fast ITN);
                // if user enabled accent boost and also downloaded Whisper-base for English, allow Whisper fallback on empty result.
                val primaryKind = spec.sttEngineKind
                val recognizer = getOrCreateRecognizer(language, primaryKind)
                val primaryRaw = decodeWithRecognizer(recognizer, speechSamples)
                var cleaned = sanitizeTranscript(primaryRaw.text)

                if (cleaned.isBlank() && language == Language.ENGLISH && accentBoostEnabled) {
                    val whisperDir = packManager.artifactDirectory(ModelRegistry.sttWhisperBaseEncoder)
                    if (whisperDir.exists() && findOnnxFiles(whisperDir).isNotEmpty()) {
                        val fallbackRecognizer = getOrCreateRecognizer(language, SttEngineKind.WHISPER_BASE_INT8)
                        val fallbackRaw = decodeWithRecognizer(fallbackRecognizer, speechSamples)
                        cleaned = sanitizeTranscript(fallbackRaw.text)
                        return@withContext SttTranscriptResult(
                            text = cleaned,
                            detectedLanguage = fallbackRaw.lang.ifBlank { language.code },
                            usedEngine = "Whisper-Base-int8",
                        )
                    }
                }

                SttTranscriptResult(
                    text = cleaned,
                    detectedLanguage = primaryRaw.lang.ifBlank { language.code },
                    usedEngine = primaryKind.name,
                )
            }
        }
    }

    private fun decodeWithRecognizer(
        recognizer: OfflineRecognizer,
        samples: FloatArray,
    ): com.k2fsa.sherpa.onnx.OfflineRecognizerResult {
        val stream = recognizer.createStream()
        return try {
            stream.acceptWaveform(samples, AndroidAudioCaptureSource.SAMPLE_RATE_HZ)
            recognizer.decode(stream)
            recognizer.getResult(stream)
        } finally {
            stream.release()
        }
    }

    private fun extractSpeechWithVad(samples: FloatArray): FloatArray {
        val vad = getOrCreateVad() ?: return samples
        vad.reset()
        val window = 512
        val segments = mutableListOf<FloatArray>()
        var offset = 0
        while (offset < samples.size) {
            val end = minOf(offset + window, samples.size)
            val chunk = samples.copyOfRange(offset, end)
            val padded = if (chunk.size < window) {
                FloatArray(window).also { chunk.copyInto(it) }
            } else {
                chunk
            }
            vad.acceptWaveform(padded)
            while (!vad.empty()) {
                segments.add(vad.front().samples)
                vad.pop()
            }
            offset += window
        }
        vad.flush()
        while (!vad.empty()) {
            segments.add(vad.front().samples)
            vad.pop()
        }
        if (segments.isEmpty()) {
            // Fall back to full normalized audio so quiet speech isn't accidentally dropped
            return samples
        }
        val totalLen = segments.sumOf { it.size }
        val combined = FloatArray(totalLen)
        var pos = 0
        for (seg in segments) {
            seg.copyInto(combined, destinationOffset = pos)
            pos += seg.size
        }
        return combined
    }

    private fun getOrCreateVad(): Vad? {
        cachedVad?.let { return it }
        val vadDir = packManager.artifactDirectory(ModelRegistry.sileroVad)
        val vadFile = File(vadDir, ModelRegistry.sileroVad.fileName ?: "silero_vad.int8.onnx")
        if (!vadFile.exists()) return null
        val config = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = vadFile.absolutePath,
                threshold = 0.38f, // slightly more sensitive for soft/non-native speech
                minSilenceDuration = 0.35f,
                minSpeechDuration = 0.18f,
                windowSize = 512,
                maxSpeechDuration = 15.0f,
            ),
            sampleRate = AndroidAudioCaptureSource.SAMPLE_RATE_HZ,
            numThreads = 1,
            provider = "cpu",
        )
        return runCatching { Vad(assetManager = null, config = config) }
            .onSuccess { cachedVad = it }
            .getOrNull()
    }

    private fun getOrCreateRecognizer(
        language: Language,
        engineKind: SttEngineKind,
    ): OfflineRecognizer {
        val key = "${language.code}:${engineKind.name}"
        if (cachedKey == key && cachedRecognizer != null) {
            return cachedRecognizer!!
        }
        cachedRecognizer?.release()
        cachedRecognizer = null
        cachedKey = null

        val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
        val config = when (engineKind) {
            SttEngineKind.SENSE_VOICE_INT8 -> buildSenseVoiceConfig(language, threads)
            SttEngineKind.WHISPER_BASE_INT8 -> buildWhisperConfig(language, threads)
        }
        val recognizer = OfflineRecognizer(assetManager = null, config = config)
        cachedRecognizer = recognizer
        cachedKey = key
        return recognizer
    }

    private fun buildSenseVoiceConfig(language: Language, threads: Int): OfflineRecognizerConfig {
        val modelDir = packManager.artifactDirectory(ModelRegistry.sttSenseVoiceModel)
        val onnxFiles = findOnnxFiles(modelDir)
        val modelFile = onnxFiles.firstOrNull { it.name.contains("int8", ignoreCase = true) }
            ?: onnxFiles.firstOrNull()
            ?: throw IllegalStateException("SenseVoice model not installed. Open Language Manager to download ${language.englishName}.")
        val tokensFile = findFileByName(modelDir, "tokens.txt")
            ?: throw IllegalStateException("SenseVoice tokens.txt missing in ${modelDir.absolutePath}.")

        return OfflineRecognizerConfig(
            featConfig = FeatureConfig(
                sampleRate = AndroidAudioCaptureSource.SAMPLE_RATE_HZ,
                featureDim = 80,
            ),
            modelConfig = OfflineModelConfig(
                senseVoice = OfflineSenseVoiceModelConfig(
                    model = modelFile.absolutePath,
                    language = language.senseVoiceLangCode ?: "auto",
                    useInverseTextNormalization = true,
                ),
                tokens = tokensFile.absolutePath,
                numThreads = threads,
                provider = "cpu",
            ),
            decodingMethod = "greedy_search",
        )
    }

    private fun buildWhisperConfig(language: Language, threads: Int): OfflineRecognizerConfig {
        val modelDir = packManager.artifactDirectory(ModelRegistry.sttWhisperBaseEncoder)
        val onnxFiles = findOnnxFiles(modelDir)
        val encoder = onnxFiles.firstOrNull {
            it.name.contains("encoder", ignoreCase = true) && it.name.contains("int8", ignoreCase = true)
        } ?: onnxFiles.firstOrNull { it.name.contains("encoder", ignoreCase = true) }
            ?: throw IllegalStateException("Whisper encoder model not installed for ${language.englishName}.")
        val decoder = onnxFiles.firstOrNull {
            it.name.contains("decoder", ignoreCase = true) && it.name.contains("int8", ignoreCase = true)
        } ?: onnxFiles.firstOrNull { it.name.contains("decoder", ignoreCase = true) }
            ?: throw IllegalStateException("Whisper decoder model not installed for ${language.englishName}.")
        val tokensFile = modelDir.walkTopDown()
            .firstOrNull { it.isFile && it.name.endsWith("tokens.txt", ignoreCase = true) }
            ?: throw IllegalStateException("Whisper tokens file missing in ${modelDir.absolutePath}.")

        return OfflineRecognizerConfig(
            featConfig = FeatureConfig(
                sampleRate = AndroidAudioCaptureSource.SAMPLE_RATE_HZ,
                featureDim = 80,
            ),
            modelConfig = OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = encoder.absolutePath,
                    decoder = decoder.absolutePath,
                    language = language.whisperLangCode,
                    task = "transcribe",
                    tailPaddings = 800,
                ),
                tokens = tokensFile.absolutePath,
                numThreads = threads,
                provider = "cpu",
            ),
            decodingMethod = "greedy_search",
        )
    }

    override fun release() {
        cachedRecognizer?.release()
        cachedRecognizer = null
        cachedKey = null
        cachedVad?.release()
        cachedVad = null
    }

    companion object {
        private val CONTROL_TAG_REGEX = Regex("<\\|[^|]+\\|>")

        fun sanitizeTranscript(raw: String): String =
            raw.replace(CONTROL_TAG_REGEX, " ")
                .replace(Regex("\\s+"), " ")
                .trim()

        private fun findOnnxFiles(dir: File): List<File> =
            if (!dir.exists()) emptyList()
            else dir.walkTopDown().filter { it.isFile && it.name.endsWith(".onnx", ignoreCase = true) }.toList()

        private fun findFileByName(dir: File, exactName: String): File? =
            if (!dir.exists()) null
            else dir.walkTopDown().firstOrNull { it.isFile && it.name.equals(exactName, ignoreCase = true) }
    }
}
