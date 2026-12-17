package com.kozo.parlo.engine.translation

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.kozo.parlo.data.packs.LanguagePackManager
import com.kozo.parlo.data.packs.ModelRegistry
import com.kozo.parlo.domain.model.Language
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import kotlin.coroutines.coroutineContext

interface OfflineTranslationEngine {
    suspend fun translate(
        text: String,
        sourceLanguage: Language,
        targetLanguage: Language,
        isPartial: Boolean = false,
        timeoutMs: Long = 12_000L,
    ): String

    fun release()
}

/**
 * Offline bidirectional neural machine translation engine powered by ONNX Runtime Mobile
 * running Meta's quantized NLLB-200-distilled-600M (supporting all 6 Parlo languages:
 * ZH, EN, DE, JA, TH, MS in all 30 directed pairs).
 */
class OnnxNllbTranslationEngine(
    private val packManager: LanguagePackManager,
    private val inferenceDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : OfflineTranslationEngine {

    private val mutex = Mutex()
    private var ortEnv: OrtEnvironment? = null
    private var encoderSession: OrtSession? = null
    private var decoderSession: OrtSession? = null
    private var tokenizer: NllbTokenizer? = null

    override suspend fun translate(
        text: String,
        sourceLanguage: Language,
        targetLanguage: Language,
        isPartial: Boolean,
        timeoutMs: Long,
    ): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ""
        if (sourceLanguage == targetLanguage) return trimmed

        return withTimeout(timeoutMs) {
            withContext(inferenceDispatcher) {
                mutex.withLock {
                    ensureLoaded()
                    val env = ortEnv!!
                    val encoder = encoderSession!!
                    val decoder = decoderSession!!
                    val tok = tokenizer!!

                    val inputIds = tok.encode(
                        text = trimmed,
                        sourceLanguage = sourceLanguage,
                        maxTokens = if (isPartial) 96 else 192,
                    )
                    val seqLen = inputIds.size.toLong()
                    val attentionMask = LongArray(inputIds.size) { 1L }

                    val encInputIdsTensor = OnnxTensor.createTensor(
                        env,
                        LongBuffer.wrap(inputIds),
                        longArrayOf(1L, seqLen),
                    )
                    val encMaskTensor = OnnxTensor.createTensor(
                        env,
                        LongBuffer.wrap(attentionMask),
                        longArrayOf(1L, seqLen),
                    )

                    val encoderOutputs = try {
                        encoder.run(
                            mapOf(
                                "input_ids" to encInputIdsTensor,
                                "attention_mask" to encMaskTensor,
                            ),
                        )
                    } finally {
                        encInputIdsTensor.close()
                    }

                    try {
                        val hiddenStatesTensor = encoderOutputs[0] as OnnxTensor
                        val targetLangId = tok.languageTokenId(targetLanguage)
                        val generated = mutableListOf(tok.eosTokenId, targetLangId)
                        val maxNewTokens = if (isPartial) 48 else 128

                        val decoderInputNames = decoder.inputNames
                        val requiresCacheBranch = "use_cache_branch" in decoderInputNames
                        val pastInputNames = decoderInputNames.filter { it.startsWith("past_key_values.") }

                        for (step in 0 until maxNewTokens) {
                            coroutineContext.ensureActive()
                            val nextTokenId = runDecoderStep(
                                env = env,
                                decoder = decoder,
                                decoderIds = generated,
                                encoderHiddenStates = hiddenStatesTensor,
                                encoderAttentionMask = encMaskTensor,
                                requiresCacheBranch = requiresCacheBranch,
                                pastInputNames = pastInputNames,
                            )
                            if (nextTokenId == tok.eosTokenId || nextTokenId == tok.padTokenId) {
                                break
                            }
                            generated.add(nextTokenId)
                        }

                        // Drop prefix [eos, targetLangId] before decoding
                        tok.decode(generated.drop(2))
                    } finally {
                        encoderOutputs.close()
                        encMaskTensor.close()
                    }
                }
            }
        }
    }

    private fun runDecoderStep(
        env: OrtEnvironment,
        decoder: OrtSession,
        decoderIds: List<Int>,
        encoderHiddenStates: OnnxTensor,
        encoderAttentionMask: OnnxTensor,
        requiresCacheBranch: Boolean,
        pastInputNames: List<String>,
    ): Int {
        val inputs = HashMap<String, OnnxTensor>(pastInputNames.size + 4)
        val ownedTensors = ArrayList<OnnxTensor>(pastInputNames.size + 2)
        try {
            val idsLong = LongArray(decoderIds.size) { decoderIds[it].toLong() }
            val decoderIdsTensor = OnnxTensor.createTensor(
                env,
                LongBuffer.wrap(idsLong),
                longArrayOf(1L, idsLong.size.toLong()),
            )
            ownedTensors.add(decoderIdsTensor)

            inputs["input_ids"] = decoderIdsTensor
            inputs["encoder_hidden_states"] = encoderHiddenStates
            if ("encoder_attention_mask" in decoder.inputNames) {
                inputs["encoder_attention_mask"] = encoderAttentionMask
            }
            if (requiresCacheBranch) {
                val useCacheTensor = OnnxTensor.createTensor(env, booleanArrayOf(false))
                ownedTensors.add(useCacheTensor)
                inputs["use_cache_branch"] = useCacheTensor
            }
            // Supply empty zero-length past KV tensors when using merged decoder without cache branch
            for (pastName in pastInputNames) {
                val emptyKv = OnnxTensor.createTensor(
                    env,
                    FloatBuffer.allocate(0),
                    longArrayOf(1L, 16L, 0L, 64L),
                )
                ownedTensors.add(emptyKv)
                inputs[pastName] = emptyKv
            }

            decoder.run(inputs).use { result ->
                val logitsTensor = result[0] as OnnxTensor
                val shape = logitsTensor.info.shape
                val vocabSize = shape.last().toInt()
                val seqLen = shape[1].toInt()
                val floatBuf = logitsTensor.floatBuffer
                val lastTokenOffset = (seqLen - 1) * vocabSize

                var bestId = 2
                var bestScore = Float.NEGATIVE_INFINITY
                for (i in 0 until vocabSize) {
                    val score = floatBuf.get(lastTokenOffset + i)
                    if (score > bestScore) {
                        bestScore = score
                        bestId = i
                    }
                }
                return bestId
            }
        } finally {
            ownedTensors.forEach { runCatching { it.close() } }
        }
    }

    private fun ensureLoaded() {
        if (encoderSession != null && decoderSession != null && tokenizer != null) return

        val mtDir = packManager.artifactDirectory(ModelRegistry.translationEncoder)
        val encoderFile = File(mtDir, ModelRegistry.translationEncoder.fileName!!)
        val decoderFile = File(mtDir, ModelRegistry.translationDecoder.fileName!!)
        val tokenizerFile = File(mtDir, ModelRegistry.translationTokenizer.fileName!!)

        if (!encoderFile.exists() || !decoderFile.exists() || !tokenizerFile.exists()) {
            throw IllegalStateException(
                "Offline translation model not installed. Open Language Manager to download language packs.",
            )
        }

        val env = OrtEnvironment.getEnvironment()
        val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }
        try {
            tokenizer = NllbTokenizer.fromFile(tokenizerFile)
            encoderSession = env.createSession(encoderFile.absolutePath, opts)
            decoderSession = env.createSession(decoderFile.absolutePath, opts)
            ortEnv = env
        } finally {
            opts.close()
        }
    }

    override fun release() {
        runCatching { encoderSession?.close() }
        runCatching { decoderSession?.close() }
        encoderSession = null
        decoderSession = null
        tokenizer = null
    }
}
