package com.kozo.parlo.engine.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import java.io.IOException

interface AudioCaptureSource {
    fun captureStream(): Flow<ProcessedAudioFrame>
}

/**
 * 16 kHz mono PCM microphone recorder using VOICE_RECOGNITION source,
 * enabling hardware NoiseSuppressor, AutomaticGainControl, and AcousticEchoCanceler
 * when available on the device, followed by software PCM gain normalization.
 */
class AndroidAudioCaptureSource(
    private val normalizer: AudioGainNormalizer = AudioGainNormalizer(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AudioCaptureSource {

    companion object {
        const val SAMPLE_RATE_HZ = 16_000
        const val CHUNK_SAMPLES = 512 // 32 ms @ 16 kHz — matches Silero VAD window size
    }

    @SuppressLint("MissingPermission")
    override fun captureStream(): Flow<ProcessedAudioFrame> = flow {
        val minBufBytes = AudioRecord.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBufBytes <= 0) {
            throw IOException("AudioRecord failed to query minimum buffer size ($minBufBytes).")
        }
        val bufferBytes = maxOf(minBufBytes * 2, CHUNK_SAMPLES * 2 * 4)

        val audioRecord = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferBytes,
        )
        if (audioRecord.state != AudioRecord.STATE_INITIALIZED) {
            audioRecord.release()
            throw IOException("Failed to initialize microphone AudioRecord at 16 kHz.")
        }

        val sessionId = audioRecord.audioSessionId
        val noiseSuppressor = runCatching {
            if (NoiseSuppressor.isAvailable()) {
                NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            } else null
        }.getOrNull()

        val agc = runCatching {
            if (AutomaticGainControl.isAvailable()) {
                AutomaticGainControl.create(sessionId)?.apply { enabled = true }
            } else null
        }.getOrNull()

        val aec = runCatching {
            if (AcousticEchoCanceler.isAvailable()) {
                AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
            } else null
        }.getOrNull()

        normalizer.reset()
        val readBuffer = ShortArray(CHUNK_SAMPLES)
        try {
            audioRecord.startRecording()
            while (currentCoroutineContext().isActive) {
                val read = audioRecord.read(readBuffer, 0, readBuffer.size)
                if (read > 0) {
                    emit(normalizer.processPcm16(readBuffer, read))
                } else if (read < 0) {
                    throw IOException("AudioRecord read error: $read")
                }
            }
        } finally {
            runCatching {
                if (audioRecord.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    audioRecord.stop()
                }
            }
            runCatching { noiseSuppressor?.release() }
            runCatching { agc?.release() }
            runCatching { aec?.release() }
            runCatching { audioRecord.release() }
        }
    }.flowOn(ioDispatcher)
}
