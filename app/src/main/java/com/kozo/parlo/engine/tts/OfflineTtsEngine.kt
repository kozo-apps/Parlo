package com.kozo.parlo.engine.tts

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.kozo.parlo.data.packs.LanguagePackManager
import com.kozo.parlo.data.packs.ModelRegistry
import com.kozo.parlo.domain.model.Language
import com.kozo.parlo.domain.model.LanguagePackSpec
import com.kozo.parlo.domain.model.TtsEngineKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

interface OfflineTtsEngine {
    val isSpeaking: StateFlow<Boolean>
    val activeMessageId: StateFlow<String?>

    fun speak(
        text: String,
        language: Language,
        messageId: String? = null,
        onError: ((String) -> Unit)? = null,
    )

    fun stop()
    fun release()
}

/**
 * Offline neural TTS engine powered by Sherpa-ONNX (Piper VITS int8, MMS VITS, and
 * Supertonic-3 int8) with low-latency AudioTrack PCM playback and instant preemption.
 */
class SherpaOfflineTtsEngine(
    private val packManager: LanguagePackManager,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + dispatcher),
) : OfflineTtsEngine {

    private val ttsMutex = Mutex()
    private var loadedLanguage: Language? = null
    private var loadedTts: OfflineTts? = null

    private var activeJob: Job? = null
    @Volatile
    private var activeTrack: AudioTrack? = null
    private val cancelledFlag = AtomicBoolean(false)

    private val _isSpeaking = MutableStateFlow(false)
    override val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _activeMessageId = MutableStateFlow<String?>(null)
    override val activeMessageId: StateFlow<String?> = _activeMessageId.asStateFlow()

    override fun speak(
        text: String,
        language: Language,
        messageId: String?,
        onError: ((String) -> Unit)?,
    ) {
        val cleanText = text.trim()
        if (cleanText.isEmpty()) return

        stop()
        cancelledFlag.set(false)

        val job = scope.launch(dispatcher) {
            _isSpeaking.value = true
            _activeMessageId.value = messageId
            try {
                val spec = ModelRegistry.specFor(language)
                val (samples, sampleRate) = ttsMutex.withLock {
                    ensureActive()
                    val tts = getOrCreateTts(spec)
                    val audio = when (spec.ttsEngineKind) {
                        TtsEngineKind.SUPERTONIC_3_INT8 -> {
                            tts.generateWithConfig(
                                text = cleanText,
                                config = GenerationConfig(
                                    sid = spec.ttsSpeakerId,
                                    speed = 1.0f,
                                    numSteps = 5,
                                    extra = mapOf("lang" to spec.ttsLanguageTag),
                                ),
                            )
                        }
                        TtsEngineKind.VITS_PIPER_INT8, TtsEngineKind.VITS_MMS -> {
                            tts.generate(
                                text = cleanText,
                                sid = spec.ttsSpeakerId,
                                speed = 1.0f,
                            )
                        }
                    }
                    audio.samples to audio.sampleRate
                }

                ensureActive()
                if (!cancelledFlag.get() && samples.isNotEmpty() && sampleRate > 0) {
                    playPcmFloatAudio(samples, sampleRate)
                }
            } catch (_: CancellationException) {
                // Expected when user presses a speak button or replays another turn
            } catch (e: Exception) {
                onError?.invoke(e.message ?: "Offline speech playback failed for ${language.englishName}.")
            } finally {
                _isSpeaking.value = false
                if (_activeMessageId.value == messageId) {
                    _activeMessageId.value = null
                }
            }
        }
        activeJob = job
    }

    override fun stop() {
        cancelledFlag.set(true)
        activeJob?.cancel()
        activeJob = null
        val track = activeTrack
        activeTrack = null
        if (track != null) {
            runCatching {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.pause()
                    track.flush()
                    track.stop()
                }
            }
            runCatching { track.release() }
        }
        _isSpeaking.value = false
        _activeMessageId.value = null
    }

    override fun release() {
        stop()
        runCatching { loadedTts?.release() }
        loadedTts = null
        loadedLanguage = null
    }

    private fun getOrCreateTts(spec: LanguagePackSpec): OfflineTts {
        if (loadedLanguage == spec.language && loadedTts != null) {
            return loadedTts!!
        }
        runCatching { loadedTts?.release() }
        loadedTts = null
        loadedLanguage = null

        val ttsDir = packManager.artifactDirectory(spec.ttsArtifacts.first())
        if (!ttsDir.exists()) {
            throw IllegalStateException(
                "Offline voice for ${spec.language.englishName} is not downloaded. Open Language Manager to install it.",
            )
        }

        val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
        val modelConfig = when (spec.ttsEngineKind) {
            TtsEngineKind.SUPERTONIC_3_INT8 -> buildSupertonicModelConfig(ttsDir, threads)
            TtsEngineKind.VITS_PIPER_INT8, TtsEngineKind.VITS_MMS -> buildVitsModelConfig(ttsDir, threads)
        }

        val tts = OfflineTts(
            assetManager = null,
            config = OfflineTtsConfig(
                model = modelConfig,
                maxNumSentences = 2,
            ),
        )
        loadedTts = tts
        loadedLanguage = spec.language
        return tts
    }

    private fun buildVitsModelConfig(dir: File, threads: Int): OfflineTtsModelConfig {
        val allFiles = dir.walkTopDown().filter { it.isFile }.toList()
        val onnxModel = allFiles.firstOrNull {
            it.name.endsWith(".onnx", ignoreCase = true) && it.name.contains("int8", ignoreCase = true)
        } ?: allFiles.firstOrNull { it.name.endsWith(".onnx", ignoreCase = true) }
            ?: throw IllegalStateException("TTS .onnx model missing in ${dir.absolutePath}")

        val tokens = allFiles.firstOrNull { it.name.equals("tokens.txt", ignoreCase = true) }
            ?: throw IllegalStateException("TTS tokens.txt missing in ${dir.absolutePath}")

        val lexicon = allFiles.firstOrNull { it.name.equals("lexicon.txt", ignoreCase = true) }
        val espeakDir = dir.walkTopDown().firstOrNull { it.isDirectory && it.name == "espeak-ng-data" }

        return OfflineTtsModelConfig(
            vits = OfflineTtsVitsModelConfig(
                model = onnxModel.absolutePath,
                tokens = tokens.absolutePath,
                lexicon = lexicon?.absolutePath ?: "",
                dataDir = espeakDir?.absolutePath ?: "",
            ),
            numThreads = threads,
            provider = "cpu",
        )
    }

    private fun buildSupertonicModelConfig(dir: File, threads: Int): OfflineTtsModelConfig {
        val allFiles = dir.walkTopDown().filter { it.isFile }.toList()
        fun requireFile(nameContains: String): String =
            allFiles.firstOrNull { it.name.contains(nameContains, ignoreCase = true) }?.absolutePath
                ?: throw IllegalStateException("Supertonic TTS file '$nameContains' missing in ${dir.absolutePath}")

        return OfflineTtsModelConfig(
            supertonic = OfflineTtsSupertonicModelConfig(
                durationPredictor = requireFile("duration_predictor"),
                textEncoder = requireFile("text_encoder"),
                vectorEstimator = requireFile("vector_estimator"),
                vocoder = requireFile("vocoder"),
                ttsJson = requireFile("tts.json"),
                unicodeIndexer = requireFile("unicode_indexer"),
                voiceStyle = requireFile("voice.bin"),
            ),
            numThreads = threads,
            provider = "cpu",
        )
    }

    private fun playPcmFloatAudio(samples: FloatArray, sampleRate: Int) {
        val pcm16 = ShortArray(samples.size) { i ->
            val clamped = samples[i].coerceIn(-1f, 1f)
            (clamped * Short.MAX_VALUE).toInt().toShort()
        }
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(minBuf * 2)
            .build()

        activeTrack = track
        try {
            track.play()
            val chunkSize = 2048
            var offset = 0
            while (offset < pcm16.size && !cancelledFlag.get()) {
                val count = minOf(chunkSize, pcm16.size - offset)
                val written = track.write(pcm16, offset, count)
                if (written <= 0) break
                offset += written
            }
            if (!cancelledFlag.get()) {
                // Drain playback buffer gently
                track.stop()
            }
        } finally {
            if (activeTrack === track) {
                activeTrack = null
            }
            runCatching { track.release() }
        }
    }
}
