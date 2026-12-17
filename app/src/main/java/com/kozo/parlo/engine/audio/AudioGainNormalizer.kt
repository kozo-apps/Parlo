package com.kozo.parlo.engine.audio

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Software PCM audio preprocessor tailored for 16 kHz speech capture.
 * Performs DC offset removal, adaptive RMS gain normalization (helpful for soft or
 * accented/non-native English speakers), soft limiting to avoid clipping, and
 * normalized level metering.
 */
class AudioGainNormalizer(
    private val targetRms: Float = 0.14f,
    private val minSignalRms: Float = 0.004f,
    private val maxGain: Float = 6.0f,
    private val minGain: Float = 0.6f,
    private val smoothingAlpha: Float = 0.2f,
) {
    private var smoothedGain: Float = 1.0f

    fun reset() {
        smoothedGain = 1.0f
    }

    /**
     * Converts signed 16-bit PCM samples into normalized [-1.0, 1.0] float samples
     * suitable for Sherpa-ONNX (Silero VAD, SenseVoice, Whisper).
     */
    fun processPcm16(pcm: ShortArray, count: Int = pcm.size): ProcessedAudioFrame {
        if (count <= 0) {
            return ProcessedAudioFrame(FloatArray(0), rmsLevel = 0f, appliedGain = smoothedGain)
        }
        val raw = FloatArray(count)
        var sum = 0.0
        for (i in 0 until count) {
            val v = pcm[i] / 32768f
            raw[i] = v
            sum += v
        }
        val dcOffset = (sum / count).toFloat()

        var sumSquares = 0.0
        for (i in 0 until count) {
            val centered = raw[i] - dcOffset
            raw[i] = centered
            sumSquares += centered * centered
        }
        val rms = sqrt(sumSquares / count).toFloat()

        val desiredGain = if (rms >= minSignalRms) {
            (targetRms / rms).coerceIn(minGain, maxGain)
        } else {
            1.0f
        }
        smoothedGain = smoothedGain * (1f - smoothingAlpha) + desiredGain * smoothingAlpha

        val out = FloatArray(count)
        var peak = 0f
        for (i in 0 until count) {
            val boosted = raw[i] * smoothedGain
            // Soft knee limiter via tanh above 0.85 so transients never clip harshly
            val limited = if (abs(boosted) > 0.85f) {
                tanh(boosted.toDouble()).toFloat()
            } else {
                boosted
            }
            out[i] = limited.coerceIn(-0.98f, 0.98f)
            peak = max(peak, abs(out[i]))
        }

        val visualLevel = (rms * 4.5f).coerceIn(0f, 1f)
        return ProcessedAudioFrame(
            samples = out,
            rmsLevel = visualLevel,
            appliedGain = smoothedGain,
        )
    }

    /**
     * Normalizes an entire utterance buffer before final ASR decoding so quiet
     * utterances still reach optimal input energy for SenseVoice / Whisper.
     */
    fun normalizeUtterance(samples: FloatArray): FloatArray {
        if (samples.isEmpty()) return samples
        var sumSquares = 0.0
        var peak = 0f
        for (s in samples) {
            sumSquares += s * s
            val a = abs(s)
            if (a > peak) peak = a
        }
        val rms = sqrt(sumSquares / samples.size).toFloat()
        if (rms < minSignalRms || peak < 1e-4f) return samples

        val rmsGain = (targetRms / rms).coerceIn(0.8f, maxGain)
        val peakHeadroomGain = 0.92f / peak
        val gain = minOf(rmsGain, peakHeadroomGain)

        return FloatArray(samples.size) { i ->
            (samples[i] * gain).coerceIn(-0.98f, 0.98f)
        }
    }
}

data class ProcessedAudioFrame(
    val samples: FloatArray,
    val rmsLevel: Float,
    val appliedGain: Float,
)
