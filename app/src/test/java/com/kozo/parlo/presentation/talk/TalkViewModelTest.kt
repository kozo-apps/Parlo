package com.kozo.parlo.presentation.talk

import com.kozo.parlo.data.local.SettingsRepository
import com.kozo.parlo.data.local.UserSettings
import com.kozo.parlo.data.packs.LanguagePackManager
import com.kozo.parlo.data.packs.ModelRegistry
import com.kozo.parlo.domain.model.Language
import com.kozo.parlo.domain.model.LanguagePackStatus
import com.kozo.parlo.domain.model.ModelArtifactSpec
import com.kozo.parlo.domain.model.PackDownloadStage
import com.kozo.parlo.domain.model.PaneFocus
import com.kozo.parlo.domain.model.RecordingMode
import com.kozo.parlo.domain.model.SpeakerSide
import com.kozo.parlo.engine.audio.AudioCaptureSource
import com.kozo.parlo.engine.audio.ProcessedAudioFrame
import com.kozo.parlo.engine.stt.OfflineSttEngine
import com.kozo.parlo.engine.stt.SttTranscriptResult
import com.kozo.parlo.engine.translation.OfflineTranslationEngine
import com.kozo.parlo.engine.tts.OfflineTtsEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class TalkViewModelTest {

    @Test
    fun initialFocusIsUserDominant_andButtonLabelsAreLocalizedForAllSixLanguages() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val env = createTestEnv(backgroundScope, dispatcher, installed = Language.entries.toSet())
        runCurrent()

        assertEquals(PaneFocus.USER_DOMINANT, env.vm.uiState.value.paneFocus)
        assertEquals(0.75f, env.vm.uiState.value.paneFocus.userWeight, 0.001f)
        assertEquals(0.25f, env.vm.uiState.value.paneFocus.localWeight, 0.001f)

        val expectedLabels = mapOf(
            Language.ENGLISH to "Push to speak",
            Language.CHINESE to "按住说话",
            Language.GERMAN to "Zum Sprechen drücken",
            Language.JAPANESE to "押して話す",
            Language.THAI to "กดเพื่อพูด",
            Language.MALAY to "Tekan untuk bercakap",
        )
        for ((lang, label) in expectedLabels) {
            env.vm.selectUserLanguage(lang)
            runCurrent()
            assertEquals(label, env.vm.uiState.value.buttonLabelFor(SpeakerSide.USER))
        }
    }

    @Test
    fun userHoldSpeak_streamsRealtimeTranslation_flipsToLocalPane_andAutoSpeaks() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val env = createTestEnv(backgroundScope, dispatcher, installed = setOf(Language.ENGLISH, Language.CHINESE))
        env.stt.partialResponses[Language.ENGLISH] = "Hello how are"
        env.stt.finalResponses[Language.ENGLISH] = "Hello, how are you?"
        env.mt.responses["Hello how are"] = "你好你"
        env.mt.responses["Hello, how are you?"] = "你好，你好吗？"
        runCurrent()

        // Press and hold User speak button
        env.vm.onSpeakButtonDown(SpeakerSide.USER, hasMicPermission = true, nowMs = 1_000L)
        runCurrent()
        assertEquals(PaneFocus.USER_DOMINANT, env.vm.uiState.value.paneFocus)
        assertEquals(RecordingMode.HOLD_TO_TALK, env.vm.uiState.value.activeCapture.mode)

        // Emit >= 0.5s of audio to trigger streaming partial STT + real-time partial translation
        env.audio.emitFrame(FloatArray(8_500) { 0.1f }, rms = 0.6f)
        runCurrent()
        assertEquals("Hello how are", env.vm.uiState.value.activeCapture.partialSourceText)
        assertEquals("你好你", env.vm.uiState.value.activeCapture.partialTranslatedText)

        // Release after 400 ms (>= 250 ms threshold) -> stops immediately & runs final translation
        env.vm.onSpeakButtonUp(SpeakerSide.USER, nowMs = 1_400L)
        runCurrent()

        val state = env.vm.uiState.value
        assertEquals(RecordingMode.IDLE, state.activeCapture.mode)
        assertEquals(PaneFocus.LOCAL_DOMINANT, state.paneFocus)
        assertEquals(1, state.turns.size)
        assertEquals("Hello, how are you?", state.turns[0].sourceText)
        assertEquals("你好，你好吗？", state.turns[0].translatedText)
        assertEquals(SpeakerSide.USER, state.turns[0].speaker)
        assertEquals(1, env.tts.spokenCalls.size)
        assertEquals("你好，你好吗？" to Language.CHINESE, env.tts.spokenCalls.first())
    }

    @Test
    fun localTapToToggle_focusesLocalImmediately_andMultiTurnPreservesHistory() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val env = createTestEnv(backgroundScope, dispatcher, installed = setOf(Language.ENGLISH, Language.JAPANESE))
        env.vm.selectUserLanguage(Language.ENGLISH)
        env.vm.selectLocalLanguage(Language.JAPANESE)
        env.stt.finalResponses[Language.ENGLISH] = "Where is the station?"
        env.mt.responses["Where is the station?"] = "駅はどこですか？"
        env.stt.partialResponses[Language.JAPANESE] = "まっすぐ"
        env.stt.finalResponses[Language.JAPANESE] = "まっすぐ行って右です。"
        env.mt.responses["まっすぐ行って右です。"] = "Go straight and turn right."
        runCurrent()

        // Turn 1: User speaks (hold)
        env.vm.onSpeakButtonDown(SpeakerSide.USER, hasMicPermission = true, nowMs = 1_000L)
        runCurrent()
        env.audio.emitFrame(FloatArray(4_000) { 0.15f })
        runCurrent()
        env.vm.onSpeakButtonUp(SpeakerSide.USER, nowMs = 1_350L)
        runCurrent()
        assertEquals(PaneFocus.LOCAL_DOMINANT, env.vm.uiState.value.paneFocus)
        assertEquals(1, env.vm.uiState.value.turns.size)

        // Turn 2: Local speaks via quick tap (< 250 ms) hands-free
        env.vm.onSpeakButtonDown(SpeakerSide.LOCAL, hasMicPermission = true, nowMs = 2_000L)
        runCurrent()
        // Pressing speak immediately stops previous TTS and focuses Local pane
        assertTrue(env.tts.stopCount >= 2)
        assertEquals(PaneFocus.LOCAL_DOMINANT, env.vm.uiState.value.paneFocus)

        // Quick release locks hands-free
        env.vm.onSpeakButtonUp(SpeakerSide.LOCAL, nowMs = 2_100L)
        runCurrent()
        assertEquals(RecordingMode.HANDS_FREE_LOCKED, env.vm.uiState.value.activeCapture.mode)
        assertEquals(Language.JAPANESE.tapToStopLabel, env.vm.uiState.value.buttonLabelFor(SpeakerSide.LOCAL))

        // Emit audio -> live Local recognition appears
        env.audio.emitFrame(FloatArray(8_500) { 0.2f })
        runCurrent()
        assertEquals("まっすぐ", env.vm.uiState.value.activeCapture.partialSourceText)

        // Single subsequent tap stops recording and translates to User pane
        env.vm.onSpeakButtonDown(SpeakerSide.LOCAL, hasMicPermission = true, nowMs = 4_000L)
        env.vm.onSpeakButtonUp(SpeakerSide.LOCAL, nowMs = 4_080L)
        runCurrent()

        val state = env.vm.uiState.value
        assertEquals(PaneFocus.USER_DOMINANT, state.paneFocus)
        assertEquals(2, state.turns.size)
        // Previous turn is preserved, NOT overwritten!
        assertEquals("Where is the station?", state.turns[0].sourceText)
        assertEquals("駅はどこですか？", state.turns[0].translatedText)
        assertEquals("まっすぐ行って右です。", state.turns[1].sourceText)
        assertEquals("Go straight and turn right.", state.turns[1].translatedText)
    }

    @Test
    fun localSpeakTimeout_recoversCleanlyWithInlineErrorInsteadOfStalling() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val env = createTestEnv(
            scope = backgroundScope,
            dispatcher = dispatcher,
            installed = setOf(Language.ENGLISH, Language.CHINESE),
            finalTimeoutMs = 500L,
        )
        env.stt.finalDelayMs = 2_000L // Exceeds 500 ms timeout
        runCurrent()

        env.vm.onSpeakButtonDown(SpeakerSide.LOCAL, hasMicPermission = true, nowMs = 1_000L)
        runCurrent()
        assertEquals(PaneFocus.LOCAL_DOMINANT, env.vm.uiState.value.paneFocus)
        env.audio.emitFrame(FloatArray(4_000) { 0.2f })
        runCurrent()

        env.vm.onSpeakButtonUp(SpeakerSide.LOCAL, nowMs = 1_350L)
        runCurrent()
        advanceTimeBy(1_000L)
        runCurrent()

        val state = env.vm.uiState.value
        assertEquals(RecordingMode.IDLE, state.activeCapture.mode)
        // Recovers from Local pane back to User pane with a clear inline error
        assertEquals(PaneFocus.USER_DOMINANT, state.paneFocus)
        assertNotNull(state.inlineError)
        assertTrue(state.inlineError!!.contains("timed out", ignoreCase = true))
    }

    @Test
    fun missingPack_showsClearErrorAndDoesNotStall() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val env = createTestEnv(backgroundScope, dispatcher, installed = setOf(Language.ENGLISH))
        runCurrent()

        env.vm.onSpeakButtonDown(SpeakerSide.USER, hasMicPermission = true, nowMs = 1_000L)
        runCurrent()

        val state = env.vm.uiState.value
        assertEquals(RecordingMode.IDLE, state.activeCapture.mode)
        assertNotNull(state.inlineError)
        assertTrue(state.inlineError!!.contains("Chinese", ignoreCase = true))
        assertNull(state.activeCapture.activeSpeaker)
    }

    // ---- Test doubles ----

    private data class TestEnv(
        val vm: TalkViewModel,
        val settings: FakeSettingsRepository,
        val packs: FakePackManager,
        val audio: FakeAudioCaptureSource,
        val stt: FakeSttEngine,
        val mt: FakeTranslationEngine,
        val tts: FakeTtsEngine,
    )

    private fun createTestEnv(
        scope: kotlinx.coroutines.CoroutineScope,
        dispatcher: kotlinx.coroutines.test.TestDispatcher,
        installed: Set<Language>,
        finalTimeoutMs: Long = 10_000L,
    ): TestEnv {
        val settings = FakeSettingsRepository()
        val packs = FakePackManager(installed)
        val audio = FakeAudioCaptureSource()
        val stt = FakeSttEngine()
        val mt = FakeTranslationEngine()
        val tts = FakeTtsEngine()
        val vm = TalkViewModel(
            settingsRepository = settings,
            packManager = packs,
            audioCaptureSource = audio,
            sttEngine = stt,
            translationEngine = mt,
            ttsEngine = tts,
            finalInferenceTimeoutMs = finalTimeoutMs,
            workerDispatcher = dispatcher,
            externalScope = scope,
        )
        return TestEnv(vm, settings, packs, audio, stt, mt, tts)
    }

    private class FakeSettingsRepository : SettingsRepository {
        private val _settings = MutableStateFlow(UserSettings())
        override val settings: Flow<UserSettings> = _settings.asStateFlow()

        override suspend fun setUserLanguage(language: Language) {
            _settings.update { cur ->
                cur.copy(
                    userLanguage = language,
                    localLanguage = if (cur.localLanguage == language) cur.userLanguage else cur.localLanguage,
                )
            }
        }

        override suspend fun setLocalLanguage(language: Language) {
            _settings.update { cur ->
                cur.copy(
                    localLanguage = language,
                    userLanguage = if (cur.userLanguage == language) cur.localLanguage else cur.userLanguage,
                )
            }
        }

        override suspend fun swapLanguages() {
            _settings.update { it.copy(userLanguage = it.localLanguage, localLanguage = it.userLanguage) }
        }

        override suspend fun setAutoSpeakEnabled(enabled: Boolean) {
            _settings.update { it.copy(autoSpeakEnabled = enabled) }
        }

        override suspend fun setAccentBoostEnabled(enabled: Boolean) {
            _settings.update { it.copy(accentBoostEnabled = enabled) }
        }

        override suspend fun setFirstRunPromptDismissed(dismissed: Boolean) {
            _settings.update { it.copy(firstRunPromptDismissed = dismissed) }
        }
    }

    private class FakePackManager(initialInstalled: Set<Language>) : LanguagePackManager {
        private val installed = initialInstalled.toMutableSet()
        private val _statuses = MutableStateFlow(buildMap())
        override val packStatuses: StateFlow<Map<Language, LanguagePackStatus>> = _statuses.asStateFlow()
        override val totalInstalledBytes: StateFlow<Long> = MutableStateFlow(0L).asStateFlow()

        private fun buildMap(): Map<Language, LanguagePackStatus> =
            Language.entries.associateWith { lang ->
                val spec = ModelRegistry.specFor(lang)
                LanguagePackStatus(
                    language = lang,
                    spec = spec,
                    stage = if (lang in installed) PackDownloadStage.INSTALLED else PackDownloadStage.NOT_INSTALLED,
                    progress = if (lang in installed) 1f else 0f,
                )
            }

        override fun refreshInstalledPacks() { _statuses.value = buildMap() }
        override fun downloadPack(language: Language) { installed.add(language); _statuses.value = buildMap() }
        override fun retryPack(language: Language) = downloadPack(language)
        override fun cancelDownload(language: Language) = Unit
        override fun cancelAllDownloads() = Unit
        override fun deletePack(language: Language) { installed.remove(language); _statuses.value = buildMap() }
        override fun isPackReady(language: Language): Boolean = language in installed
        override fun isPairReady(userLanguage: Language, localLanguage: Language): Boolean =
            isPackReady(userLanguage) && isPackReady(localLanguage)
        override fun missingLanguagesFor(userLanguage: Language, localLanguage: Language): List<Language> =
            listOf(userLanguage, localLanguage).distinct().filterNot { isPackReady(it) }
        override fun artifactDirectory(spec: ModelArtifactSpec): File = File("/tmp/${spec.targetSubdir}")
    }

    private class FakeAudioCaptureSource : AudioCaptureSource {
        private val frames = MutableSharedFlow<ProcessedAudioFrame>(extraBufferCapacity = 32)
        override fun captureStream(): Flow<ProcessedAudioFrame> = frames
        suspend fun emitFrame(samples: FloatArray, rms: Float = 0.4f) {
            frames.emit(ProcessedAudioFrame(samples, rmsLevel = rms, appliedGain = 1.0f))
        }
    }

    private class FakeSttEngine : OfflineSttEngine {
        val partialResponses = mutableMapOf<Language, String>()
        val finalResponses = mutableMapOf<Language, String>()
        var finalDelayMs: Long = 0L

        override suspend fun transcribePartial(
            samples: FloatArray,
            language: Language,
            accentBoostEnabled: Boolean,
            timeoutMs: Long,
        ): SttTranscriptResult = SttTranscriptResult(partialResponses[language].orEmpty())

        override suspend fun transcribeFinal(
            samples: FloatArray,
            language: Language,
            accentBoostEnabled: Boolean,
            timeoutMs: Long,
        ): SttTranscriptResult {
            if (finalDelayMs > 0L) delay(finalDelayMs)
            return SttTranscriptResult(finalResponses[language].orEmpty())
        }

        override fun release() = Unit
    }

    private class FakeTranslationEngine : OfflineTranslationEngine {
        val responses = mutableMapOf<String, String>()
        override suspend fun translate(
            text: String,
            sourceLanguage: Language,
            targetLanguage: Language,
            isPartial: Boolean,
            timeoutMs: Long,
        ): String = responses[text] ?: "[$targetLanguage:$text]"

        override fun release() = Unit
    }

    private class FakeTtsEngine : OfflineTtsEngine {
        private val _isSpeaking = MutableStateFlow(false)
        override val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()
        private val _activeId = MutableStateFlow<String?>(null)
        override val activeMessageId: StateFlow<String?> = _activeId.asStateFlow()

        val spokenCalls = mutableListOf<Pair<String, Language>>()
        var stopCount = 0

        override fun speak(
            text: String,
            language: Language,
            messageId: String?,
            onError: ((String) -> Unit)?,
        ) {
            spokenCalls.add(text to language)
            _isSpeaking.value = true
            _activeId.value = messageId
        }

        override fun stop() {
            stopCount++
            _isSpeaking.value = false
            _activeId.value = null
        }

        override fun release() = stop()
    }
}
