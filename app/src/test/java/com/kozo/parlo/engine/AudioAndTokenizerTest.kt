package com.kozo.parlo.engine

import com.kozo.parlo.domain.model.Language
import com.kozo.parlo.engine.audio.AudioGainNormalizer
import com.kozo.parlo.engine.stt.SherpaOfflineSttEngine
import com.kozo.parlo.engine.translation.NllbTokenizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class AudioAndTokenizerTest {

    @Test
    fun gainNormalizer_boostsQuietSpeechWithoutClipping() {
        val normalizer = AudioGainNormalizer()
        // Quiet 440 Hz sine wave with DC offset
        val quietPcm = ShortArray(1024) { i ->
            val wave = (sin(2.0 * Math.PI * 440.0 * i / 16000.0) * 900.0 + 300.0)
            wave.toInt().toShort()
        }
        val frame = normalizer.processPcm16(quietPcm)
        val normalized = normalizer.normalizeUtterance(frame.samples)

        val rms = sqrt(normalized.map { it * it }.average()).toFloat()
        val maxPeak = normalized.maxOf { abs(it) }
        assertTrue("Expected boosted RMS > 0.08, got $rms", rms > 0.08f)
        assertTrue("Expected peak <= 0.98 without clipping, got $maxPeak", maxPeak <= 0.98f)
    }

    @Test
    fun sttSanitizeTranscript_stripsSenseVoiceSpecialControlTags() {
        val raw = "<|en|><|NEUTRAL|><|Speech|><|withitn|>  Hello   from   Malaysia! "
        assertEquals("Hello from Malaysia!", SherpaOfflineSttEngine.sanitizeTranscript(raw))
    }

    @Test
    fun nllbTokenizer_parsesAllSixFloresCodes_andRoundTripsEncodingDecoding() {
        val sampleJson = """
            {
              "model": {
                "vocab": [
                  ["<s>", 0.0],
                  ["<pad>", 0.0],
                  ["</s>", 0.0],
                  ["<unk>", 0.0],
                  ["\u2581Hello", -1.0],
                  ["\u2581world", -1.0],
                  ["!", -1.0]
                ]
              },
              "added_tokens": [
                {"id": 0, "content": "<s>", "special": true},
                {"id": 1, "content": "<pad>", "special": true},
                {"id": 2, "content": "</s>", "special": true},
                {"id": 3, "content": "<unk>", "special": true},
                {"id": 256047, "content": "eng_Latn", "special": true},
                {"id": 256200, "content": "zho_Hans", "special": true},
                {"id": 256042, "content": "deu_Latn", "special": true},
                {"id": 256079, "content": "jpn_Jpan", "special": true},
                {"id": 256175, "content": "tha_Thai", "special": true},
                {"id": 256125, "content": "zsm_Latn", "special": true}
              ]
            }
        """.trimIndent()

        val tokenizer = NllbTokenizer.fromJsonString(sampleJson)
        for (lang in Language.entries) {
            assertTrue(tokenizer.languageTokenId(lang) > 256_000)
        }

        val encoded = tokenizer.encode("Hello world!", Language.ENGLISH)
        assertEquals(256047L, encoded.first())
        assertEquals(2L, encoded.last())
        assertEquals(listOf(256047L, 4L, 5L, 6L, 2L), encoded.toList())

        val decoded = tokenizer.decode(listOf(2, 256047, 4, 5, 6, 2))
        assertEquals("Hello world!", decoded)
    }
}
