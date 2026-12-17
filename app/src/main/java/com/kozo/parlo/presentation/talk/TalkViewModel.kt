package com.kozo.parlo.presentation.talk

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kozo.parlo.data.local.SettingsRepository
import com.kozo.parlo.data.packs.LanguagePackManager
import com.kozo.parlo.domain.model.ActiveCaptureUi
import com.kozo.parlo.domain.model.ConversationTurn
import com.kozo.parlo.domain.model.Language
import com.kozo.parlo.domain.model.PaneFocus
import com.kozo.parlo.domain.model.RecordingMode
import com.kozo.parlo.domain.model.SpeakerSide
import com.kozo.parlo.engine.audio.AndroidAudioCaptureSource
import com.kozo.parlo.engine.audio.AudioCaptureSource
import com.kozo.parlo.engine.stt.OfflineSttEngine
import com.kozo.parlo.engine.translation.OfflineTranslationEngine
import com.kozo.parlo.engine.tts.OfflineTtsEngine
import com.kozo.parlo.presentation.gesture.SpeakGestureStateMachine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.util.UUID

data class TalkUiState(
    val userLanguage: Language = Language.ENGLISH,
    val localLanguage: Language = Language.CHINESE,
    val autoSpeakEnabled: Boolean = true,
    val accentBoostEnabled: Boolean = true,
    val firstRunPromptDismissed: Boolean = false,
    val paneFocus: PaneFocus = PaneFocus.USER_DOMINANT,
    val turns: List<ConversationTurn> = emptyList(),
    val activeCapture: ActiveCaptureUi = ActiveCaptureUi(),
    val missingLanguages: List<Language> = emptyList(),
    val isTtsSpeaking: Boolean = false,
    val speakingTurnId: String? = null,
    val inlineError: String? = null,
    val needsMicPermission: Boolean = false,
) {
    val isLanguagePairReady: Boolean
        get() = missingLanguages.isEmpty()

    val showFirstRunLanguagePrompt: Boolean
        get() = !firstRunPromptDismissed && missingLanguages.isNotEmpty()

    fun buttonLabelFor(side: SpeakerSide): String {
        val lang = if (side == SpeakerSide.USER) userLanguage else localLanguage
        if (activeCapture.activeSpeaker == side) {
            return when (activeCapture.mode) {
                RecordingMode.HOLD_TO_TALK -> lang.listeningLabel
                RecordingMode.HANDS_FREE_LOCKED -> lang.tapToStopLabel
                RecordingMode.PROCESSING -> lang.translatingLabel
                RecordingMode.IDLE -> lang.pushToSpeakLabel
            }
        }
        return lang.pushToSpeakLabel
    }
}

class TalkViewModel(
    private val settingsRepository: SettingsRepository,
    private val packManager: LanguagePackManager,
    private val audioCaptureSource: AudioCaptureSource,
    private val sttEngine: OfflineSttEngine,
    private val translationEngine: OfflineTranslationEngine,
    private val ttsEngine: OfflineTtsEngine,
    private val gestureStateMachine: SpeakGestureStateMachine = SpeakGestureStateMachine(),
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val partialDecodeIntervalSamples: Int = AndroidAudioCaptureSource.SAMPLE_RATE_HZ / 2, // ~500 ms
    private val finalInferenceTimeoutMs: Long = 15_000L,
    private val workerDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val externalScope: CoroutineScope? = null,
) : ViewModel() {

    private val scope: CoroutineScope
        get() = externalScope ?: viewModelScope

    private val _uiState = MutableStateFlow(TalkUiState())
    val uiState: StateFlow<TalkUiState> = _uiState.asStateFlow()

    private val audioLock = Any()
    private val bufferedChunks = ArrayList<FloatArray>()
    private var bufferedSampleCount = 0
    private var lastPartialDecodedSampleCount = 0

    private var captureJob: Job? = null
    private var partialInferenceJob: Job? = null
    private var finalInferenceJob: Job? = null
    private var activeSessionToken: Long = 0L

    init {
        scope.launch {
            settingsRepository.settings.collect { settings ->
                _uiState.update { current ->
                    val missing = packManager.missingLanguagesFor(
                        settings.userLanguage,
                        settings.localLanguage,
                    )
                    current.copy(
                        userLanguage = settings.userLanguage,
                        localLanguage = settings.localLanguage,
                        autoSpeakEnabled = settings.autoSpeakEnabled,
                        accentBoostEnabled = settings.accentBoostEnabled,
                        firstRunPromptDismissed = settings.firstRunPromptDismissed,
                        missingLanguages = missing,
                    )
                }
            }
        }

        scope.launch {
            packManager.packStatuses.collect {
                _uiState.update { current ->
                    val missing = packManager.missingLanguagesFor(
                        current.userLanguage,
                        current.localLanguage,
                    )
                    current.copy(missingLanguages = missing)
                }
            }
        }

        scope.launch {
            ttsEngine.isSpeaking.collect { speaking ->
                _uiState.update { it.copy(isTtsSpeaking = speaking) }
            }
        }

        scope.launch {
            ttsEngine.activeMessageId.collect { msgId ->
                _uiState.update { it.copy(speakingTurnId = msgId) }
            }
        }
    }

    fun selectUserLanguage(language: Language) {
        scope.launch { settingsRepository.setUserLanguage(language) }
    }

    fun selectLocalLanguage(language: Language) {
        scope.launch { settingsRepository.setLocalLanguage(language) }
    }

    fun swapLanguages() {
        scope.launch { settingsRepository.swapLanguages() }
    }

    fun toggleAutoSpeak() {
        val next = !_uiState.value.autoSpeakEnabled
        scope.launch { settingsRepository.setAutoSpeakEnabled(next) }
    }

    fun toggleAccentBoost() {
        val next = !_uiState.value.accentBoostEnabled
        scope.launch { settingsRepository.setAccentBoostEnabled(next) }
    }

    fun dismissFirstRunPrompt() {
        scope.launch { settingsRepository.setFirstRunPromptDismissed(true) }
    }

    fun clearInlineError() {
        _uiState.update { it.copy(inlineError = null) }
    }

    fun clearHistory() {
        ttsEngine.stop()
        _uiState.update { it.copy(turns = emptyList(), paneFocus = PaneFocus.USER_DOMINANT) }
    }

    fun replayTurn(turn: ConversationTurn) {
        if (turn.translatedText.isBlank()) return
        if (!packManager.isPackReady(turn.targetLanguage)) {
            _uiState.update {
                it.copy(
                    inlineError = "${turn.targetLanguage.englishName} pack is required for offline speech playback.",
                )
            }
            return
        }
        ttsEngine.speak(
            text = turn.translatedText,
            language = turn.targetLanguage,
            messageId = turn.id,
            onError = { err -> _uiState.update { it.copy(inlineError = err) } },
        )
    }

    fun stopSpeaking() {
        ttsEngine.stop()
    }

    /**
     * Unified pointer-down entry point for both fixed User-side speak buttons.
     */
    fun onSpeakButtonDown(
        speaker: SpeakerSide,
        hasMicPermission: Boolean,
        nowMs: Long = clockMs(),
    ) {
        // Pressing either speak button stops active TTS immediately.
        ttsEngine.stop()

        if (!hasMicPermission) {
            cancelAllActiveJobs()
            gestureStateMachine.onCaptureAborted()
            _uiState.update {
                it.copy(
                    needsMicPermission = true,
                    activeCapture = ActiveCaptureUi(),
                    inlineError = "Microphone permission is required to speak.",
                )
            }
            return
        }

        val state = _uiState.value
        val missing = packManager.missingLanguagesFor(state.userLanguage, state.localLanguage)
        if (missing.isNotEmpty()) {
            cancelAllActiveJobs()
            gestureStateMachine.onCaptureAborted()
            val names = missing.joinToString(" & ") { it.englishName }
            _uiState.update {
                it.copy(
                    missingLanguages = missing,
                    activeCapture = ActiveCaptureUi(),
                    inlineError = "Download $names in Language Manager before translating offline.",
                )
            }
            return
        }

        _uiState.update { it.copy(needsMicPermission = false, inlineError = null) }
        val action = gestureStateMachine.onPointerDown(speaker, nowMs)
        handleGestureAction(action)
    }

    /**
     * Unified pointer-up entry point for both fixed User-side speak buttons.
     */
    fun onSpeakButtonUp(speaker: SpeakerSide, nowMs: Long = clockMs()) {
        val action = gestureStateMachine.onPointerUp(speaker, nowMs)
        handleGestureAction(action)
    }

    /**
     * Unified pointer-cancel entry point for both fixed User-side speak buttons.
     */
    fun onSpeakButtonCancel(speaker: SpeakerSide, nowMs: Long = clockMs()) {
        val action = gestureStateMachine.onPointerCancel(speaker, nowMs)
        handleGestureAction(action)
    }

    private fun handleGestureAction(action: SpeakGestureStateMachine.Action) {
        when (action) {
            SpeakGestureStateMachine.Action.None -> Unit

            is SpeakGestureStateMachine.Action.StartCapture -> {
                startAudioCapture(action.speaker)
            }

            is SpeakGestureStateMachine.Action.LockHandsFree -> {
                _uiState.update { current ->
                    current.copy(
                        activeCapture = current.activeCapture.copy(
                            activeSpeaker = action.speaker,
                            mode = RecordingMode.HANDS_FREE_LOCKED,
                        ),
                    )
                }
            }

            is SpeakGestureStateMachine.Action.StopAndFinalize -> {
                stopAndRunFinalInference(action.speaker)
            }

            is SpeakGestureStateMachine.Action.CancelCapture -> {
                cancelAllActiveJobs()
                clearAudioBuffer()
                _uiState.update { it.copy(activeCapture = ActiveCaptureUi()) }
            }
        }
    }

    private fun startAudioCapture(speaker: SpeakerSide) {
        cancelAllActiveJobs()
        clearAudioBuffer()
        ttsEngine.stop()

        val sessionToken = ++activeSessionToken
        val current = _uiState.value
        val sourceLang = if (speaker == SpeakerSide.USER) current.userLanguage else current.localLanguage
        val targetLang = if (speaker == SpeakerSide.USER) current.localLanguage else current.userLanguage

        // Focus rules:
        // - Local speak immediately focuses the 180°-rotated Local pane (3/4 Local, 1/4 User).
        // - User speak focuses the User pane (3/4 User, 1/4 Local) while speaking.
        val listeningFocus = if (speaker == SpeakerSide.LOCAL) {
            PaneFocus.LOCAL_DOMINANT
        } else {
            PaneFocus.USER_DOMINANT
        }

        _uiState.update {
            it.copy(
                paneFocus = listeningFocus,
                inlineError = null,
                activeCapture = ActiveCaptureUi(
                    activeSpeaker = speaker,
                    mode = RecordingMode.HOLD_TO_TALK,
                    partialSourceText = "",
                    partialTranslatedText = "",
                    audioLevel = 0f,
                ),
            )
        }

        captureJob = scope.launch(workerDispatcher) {
            try {
                audioCaptureSource.captureStream().collect { frame ->
                    if (sessionToken != activeSessionToken) return@collect
                    val snapshotForPartial: FloatArray? = synchronized(audioLock) {
                        if (frame.samples.isNotEmpty()) {
                            bufferedChunks.add(frame.samples)
                            bufferedSampleCount += frame.samples.size
                        }
                        val delta = bufferedSampleCount - lastPartialDecodedSampleCount
                        if (delta >= partialDecodeIntervalSamples &&
                            bufferedSampleCount >= AndroidAudioCaptureSource.SAMPLE_RATE_HZ / 4
                        ) {
                            lastPartialDecodedSampleCount = bufferedSampleCount
                            combineChunksLocked()
                        } else {
                            null
                        }
                    }

                    _uiState.update { st ->
                        if (st.activeCapture.activeSpeaker == speaker &&
                            st.activeCapture.mode != RecordingMode.PROCESSING
                        ) {
                            st.copy(
                                activeCapture = st.activeCapture.copy(audioLevel = frame.rmsLevel),
                            )
                        } else {
                            st
                        }
                    }

                    if (snapshotForPartial != null && partialInferenceJob?.isActive != true) {
                        launchPartialInference(
                            sessionToken = sessionToken,
                            speaker = speaker,
                            samples = snapshotForPartial,
                            sourceLang = sourceLang,
                            targetLang = targetLang,
                            accentBoost = _uiState.value.accentBoostEnabled,
                        )
                    }
                }
            } catch (_: CancellationException) {
                // Expected on normal stop or button switch
            } catch (e: Exception) {
                if (sessionToken == activeSessionToken) {
                    gestureStateMachine.onCaptureAborted()
                    _uiState.update {
                        it.copy(
                            activeCapture = ActiveCaptureUi(),
                            inlineError = e.message ?: "Audio capture error.",
                            paneFocus = PaneFocus.USER_DOMINANT,
                        )
                    }
                }
            }
        }
    }

    private fun launchPartialInference(
        sessionToken: Long,
        speaker: SpeakerSide,
        samples: FloatArray,
        sourceLang: Language,
        targetLang: Language,
        accentBoost: Boolean,
    ) {
        partialInferenceJob = scope.launch(workerDispatcher) {
            try {
                val sttResult = sttEngine.transcribePartial(
                    samples = samples,
                    language = sourceLang,
                    accentBoostEnabled = accentBoost,
                )
                if (sessionToken != activeSessionToken || sttResult.text.isBlank()) return@launch

                _uiState.update { st ->
                    if (st.activeCapture.activeSpeaker == speaker) {
                        st.copy(
                            activeCapture = st.activeCapture.copy(
                                partialSourceText = sttResult.text,
                            ),
                        )
                    } else {
                        st
                    }
                }

                // Stream real-time translation while User is speaking
                if (speaker == SpeakerSide.USER) {
                    val partialTranslation = translationEngine.translate(
                        text = sttResult.text,
                        sourceLanguage = sourceLang,
                        targetLanguage = targetLang,
                        isPartial = true,
                    )
                    if (sessionToken != activeSessionToken) return@launch
                    _uiState.update { st ->
                        if (st.activeCapture.activeSpeaker == speaker) {
                            st.copy(
                                activeCapture = st.activeCapture.copy(
                                    partialTranslatedText = partialTranslation,
                                ),
                            )
                        } else {
                            st
                        }
                    }
                }
            } catch (_: CancellationException) {
                // Cancelled cleanly when capture stops or switches
            } catch (_: Exception) {
                // Partial decoding errors are non-fatal; final inference will flush the full buffer
            }
        }
    }

    private fun stopAndRunFinalInference(speaker: SpeakerSide) {
        val sessionToken = activeSessionToken
        captureJob?.cancel()
        captureJob = null
        partialInferenceJob?.cancel()
        partialInferenceJob = null

        // Flush all remaining buffered audio captured up to release/stop
        val fullAudio = synchronized(audioLock) {
            combineChunksLocked().also {
                bufferedChunks.clear()
                bufferedSampleCount = 0
                lastPartialDecodedSampleCount = 0
            }
        }

        val snapshotState = _uiState.value
        val sourceLang = if (speaker == SpeakerSide.USER) snapshotState.userLanguage else snapshotState.localLanguage
        val targetLang = if (speaker == SpeakerSide.USER) snapshotState.localLanguage else snapshotState.userLanguage
        val fallbackPartialSource = snapshotState.activeCapture.partialSourceText

        _uiState.update {
            it.copy(
                activeCapture = it.activeCapture.copy(
                    activeSpeaker = speaker,
                    mode = RecordingMode.PROCESSING,
                    audioLevel = 0f,
                ),
            )
        }

        finalInferenceJob = scope.launch(workerDispatcher) {
            try {
                val (finalSource, finalTranslated) = withTimeout(finalInferenceTimeoutMs) {
                    val sttText = if (fullAudio.isNotEmpty()) {
                        sttEngine.transcribeFinal(
                            samples = fullAudio,
                            language = sourceLang,
                            accentBoostEnabled = snapshotState.accentBoostEnabled,
                            timeoutMs = finalInferenceTimeoutMs,
                        ).text.trim()
                    } else {
                        ""
                    }

                    val resolvedSource = sttText.ifBlank { fallbackPartialSource.trim() }
                    if (resolvedSource.isBlank()) {
                        "" to ""
                    } else {
                        val translated = translationEngine.translate(
                            text = resolvedSource,
                            sourceLanguage = sourceLang,
                            targetLanguage = targetLang,
                            isPartial = false,
                            timeoutMs = finalInferenceTimeoutMs,
                        ).trim()
                        resolvedSource to translated
                    }
                }

                if (sessionToken != activeSessionToken) return@launch

                if (finalSource.isBlank()) {
                    gestureStateMachine.onProcessingComplete()
                    _uiState.update {
                        it.copy(
                            activeCapture = ActiveCaptureUi(),
                            inlineError = "No speech detected. Hold longer or speak closer to the mic.",
                            // Avoid stalling on Local pane when Local speak captured nothing
                            paneFocus = if (speaker == SpeakerSide.LOCAL) PaneFocus.USER_DOMINANT else it.paneFocus,
                        )
                    }
                    return@launch
                }

                val newTurn = ConversationTurn(
                    id = UUID.randomUUID().toString(),
                    speaker = speaker,
                    sourceLanguage = sourceLang,
                    targetLanguage = targetLang,
                    sourceText = finalSource,
                    translatedText = finalTranslated,
                    timestampMs = clockMs(),
                    isPartial = false,
                )

                // Focus transition upon completion:
                // - User spoke -> flip focus to Local pane (3/4 Local, 1/4 User) so local speaker reads the translation
                // - Local spoke -> flip focus to User pane (3/4 User, 1/4 Local) so user reads the translation
                val resultFocus = if (speaker == SpeakerSide.USER) {
                    PaneFocus.LOCAL_DOMINANT
                } else {
                    PaneFocus.USER_DOMINANT
                }

                gestureStateMachine.onProcessingComplete()
                _uiState.update { st ->
                    st.copy(
                        turns = st.turns + newTurn,
                        paneFocus = resultFocus,
                        activeCapture = ActiveCaptureUi(),
                        inlineError = null,
                    )
                }

                if (_uiState.value.autoSpeakEnabled && finalTranslated.isNotBlank()) {
                    ttsEngine.speak(
                        text = finalTranslated,
                        language = targetLang,
                        messageId = newTurn.id,
                        onError = { err -> _uiState.update { it.copy(inlineError = err) } },
                    )
                }
            } catch (_: TimeoutCancellationException) {
                if (sessionToken != activeSessionToken) return@launch
                gestureStateMachine.onProcessingComplete()
                _uiState.update { st ->
                    st.copy(
                        activeCapture = ActiveCaptureUi(),
                        inlineError = "Translation timed out. Please try a shorter phrase.",
                        // Recover cleanly to User pane if Local capture timed out
                        paneFocus = if (speaker == SpeakerSide.LOCAL) PaneFocus.USER_DOMINANT else st.paneFocus,
                    )
                }
            } catch (_: CancellationException) {
                // Deliberate cancellation when user switches buttons or cancels capture
            } catch (e: Exception) {
                if (sessionToken != activeSessionToken) return@launch
                gestureStateMachine.onProcessingComplete()
                _uiState.update { st ->
                    st.copy(
                        activeCapture = ActiveCaptureUi(),
                        inlineError = e.message ?: "Offline recognition or translation failed.",
                        // Recover cleanly to User pane if Local capture errored
                        paneFocus = if (speaker == SpeakerSide.LOCAL) PaneFocus.USER_DOMINANT else st.paneFocus,
                    )
                }
            }
        }
    }

    private fun cancelAllActiveJobs() {
        activeSessionToken++
        captureJob?.cancel()
        captureJob = null
        partialInferenceJob?.cancel()
        partialInferenceJob = null
        finalInferenceJob?.cancel()
        finalInferenceJob = null
    }

    private fun clearAudioBuffer() {
        synchronized(audioLock) {
            bufferedChunks.clear()
            bufferedSampleCount = 0
            lastPartialDecodedSampleCount = 0
        }
    }

    private fun combineChunksLocked(): FloatArray {
        if (bufferedSampleCount == 0) return FloatArray(0)
        val combined = FloatArray(bufferedSampleCount)
        var offset = 0
        for (chunk in bufferedChunks) {
            chunk.copyInto(combined, destinationOffset = offset)
            offset += chunk.size
        }
        return combined
    }

    override fun onCleared() {
        super.onCleared()
        cancelAllActiveJobs()
        ttsEngine.stop()
    }
}
