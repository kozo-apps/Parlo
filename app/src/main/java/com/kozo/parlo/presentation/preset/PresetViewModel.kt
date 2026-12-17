package com.kozo.parlo.presentation.preset

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kozo.parlo.data.local.SettingsRepository
import com.kozo.parlo.data.packs.LanguagePackManager
import com.kozo.parlo.data.preset.PresetRepository
import com.kozo.parlo.domain.model.Language
import com.kozo.parlo.domain.model.PresetCategory
import com.kozo.parlo.domain.model.PresetPhrase
import com.kozo.parlo.engine.translation.OfflineTranslationEngine
import com.kozo.parlo.engine.tts.OfflineTtsEngine
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PresetUiState(
    val allPhrases: List<PresetPhrase> = emptyList(),
    val selectedCategory: PresetCategory? = null, // null = All
    val userLanguage: Language = Language.ENGLISH,
    val targetLanguage: Language = Language.CHINESE,
    val selectedPhrase: PresetPhrase? = null,
    val resolvedTargetText: String = "",
    val isTranslatingSelection: Boolean = false,
    val isDisplayRotated180: Boolean = false,
    val isTargetPackReady: Boolean = false,
    val isSpeaking: Boolean = false,
    val inlineMessage: String? = null,
) {
    val filteredPhrases: List<PresetPhrase>
        get() = if (selectedCategory == null) {
            allPhrases
        } else {
            allPhrases.filter { it.category == selectedCategory }
        }
}

class PresetViewModel(
    private val presetRepository: PresetRepository,
    private val settingsRepository: SettingsRepository,
    private val packManager: LanguagePackManager,
    private val translationEngine: OfflineTranslationEngine,
    private val ttsEngine: OfflineTtsEngine,
    private val workerDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val externalScope: CoroutineScope? = null,
) : ViewModel() {

    private val scope: CoroutineScope
        get() = externalScope ?: viewModelScope

    private val _uiState = MutableStateFlow(PresetUiState())
    val uiState: StateFlow<PresetUiState> = _uiState.asStateFlow()

    init {
        scope.launch(workerDispatcher) {
            presetRepository.seedBuiltInIfNeeded()
        }

        scope.launch {
            presetRepository.phrases.collect { list ->
                _uiState.update { st ->
                    val refreshedSelected = st.selectedPhrase?.let { sel ->
                        list.firstOrNull { it.id == sel.id }
                    }
                    st.copy(
                        allPhrases = list,
                        selectedPhrase = refreshedSelected,
                    )
                }
            }
        }

        scope.launch {
            settingsRepository.settings.collect { settings ->
                _uiState.update { st ->
                    val ready = packManager.isPackReady(settings.localLanguage)
                    val refreshedText = st.selectedPhrase?.textFor(settings.localLanguage)
                        ?: st.resolvedTargetText
                    st.copy(
                        userLanguage = settings.userLanguage,
                        targetLanguage = settings.localLanguage,
                        isTargetPackReady = ready,
                        resolvedTargetText = refreshedText,
                    )
                }
            }
        }

        scope.launch {
            packManager.packStatuses.collect {
                _uiState.update { st ->
                    st.copy(isTargetPackReady = packManager.isPackReady(st.targetLanguage))
                }
            }
        }

        scope.launch {
            ttsEngine.isSpeaking.collect { speaking ->
                _uiState.update { it.copy(isSpeaking = speaking) }
            }
        }
    }

    fun selectCategory(category: PresetCategory?) {
        _uiState.update { it.copy(selectedCategory = category) }
    }

    fun toggleRotate180() {
        _uiState.update { it.copy(isDisplayRotated180 = !it.isDisplayRotated180) }
    }

    fun dismissSelectedCard() {
        ttsEngine.stop()
        _uiState.update {
            it.copy(
                selectedPhrase = null,
                resolvedTargetText = "",
                isTranslatingSelection = false,
            )
        }
    }

    fun clearMessage() {
        _uiState.update { it.copy(inlineMessage = null) }
    }

    /**
     * Tapping a preset displays its translation in the active target language
     * and plays it via offline TTS when the target language pack is installed.
     */
    fun onPhraseTapped(phrase: PresetPhrase) {
        val state = _uiState.value
        val targetLang = state.targetLanguage
        val existingTranslation = phrase.textFor(targetLang)

        _uiState.update {
            it.copy(
                selectedPhrase = phrase,
                resolvedTargetText = existingTranslation ?: "",
                isTranslatingSelection = existingTranslation == null,
                inlineMessage = null,
            )
        }

        if (existingTranslation != null) {
            playTargetText(existingTranslation, targetLang, phrase.id)
        } else {
            if (!packManager.isPackReady(targetLang)) {
                _uiState.update {
                    it.copy(
                        isTranslatingSelection = false,
                        resolvedTargetText = phrase.sourceText,
                        inlineMessage = "Download ${targetLang.englishName} in Language Manager to translate and speak this custom phrase offline.",
                    )
                }
                return
            }

            scope.launch(workerDispatcher) {
                try {
                    val translated = translationEngine.translate(
                        text = phrase.sourceText,
                        sourceLanguage = phrase.sourceLanguage,
                        targetLanguage = targetLang,
                    )
                    val updated = phrase.copy(
                        translations = phrase.translations + (targetLang to translated),
                    )
                    presetRepository.updatePhrase(updated)
                    _uiState.update {
                        it.copy(
                            selectedPhrase = updated,
                            resolvedTargetText = translated,
                            isTranslatingSelection = false,
                        )
                    }
                    playTargetText(translated, targetLang, updated.id)
                } catch (e: Exception) {
                    _uiState.update {
                        it.copy(
                            isTranslatingSelection = false,
                            inlineMessage = e.message ?: "Offline translation failed.",
                        )
                    }
                }
            }
        }
    }

    fun replaySelected() {
        val state = _uiState.value
        val phrase = state.selectedPhrase ?: return
        val text = state.resolvedTargetText.ifBlank { phrase.textFor(state.targetLanguage).orEmpty() }
        if (text.isBlank()) return
        playTargetText(text, state.targetLanguage, phrase.id)
    }

    fun stopSpeaking() {
        ttsEngine.stop()
    }

    fun addCustomPhrase(
        category: PresetCategory,
        sourceText: String,
        optionalTargetTranslation: String = "",
    ) {
        val cleanedSource = sourceText.trim()
        if (cleanedSource.isEmpty()) return
        val state = _uiState.value
        val translations = mutableMapOf(state.userLanguage to cleanedSource)
        if (optionalTargetTranslation.isNotBlank()) {
            translations[state.targetLanguage] = optionalTargetTranslation.trim()
        }
        scope.launch(workerDispatcher) {
            presetRepository.addCustomPhrase(
                category = category,
                sourceLanguage = state.userLanguage,
                sourceText = cleanedSource,
                translations = translations,
            )
        }
    }

    fun updateCustomPhrase(
        existing: PresetPhrase,
        category: PresetCategory,
        sourceText: String,
        optionalTargetTranslation: String = "",
    ) {
        val cleanedSource = sourceText.trim()
        if (cleanedSource.isEmpty()) return
        val state = _uiState.value
        val updatedTranslations = existing.translations.toMutableMap().apply {
            put(existing.sourceLanguage, cleanedSource)
            if (optionalTargetTranslation.isNotBlank()) {
                put(state.targetLanguage, optionalTargetTranslation.trim())
            } else if (existing.sourceLanguage != state.targetLanguage) {
                remove(state.targetLanguage)
            }
        }
        scope.launch(workerDispatcher) {
            presetRepository.updatePhrase(
                existing.copy(
                    category = category,
                    sourceText = cleanedSource,
                    translations = updatedTranslations,
                ),
            )
        }
    }

    fun deletePhrase(id: String) {
        if (_uiState.value.selectedPhrase?.id == id) {
            dismissSelectedCard()
        }
        scope.launch(workerDispatcher) {
            presetRepository.deletePhrase(id)
        }
    }

    private fun playTargetText(text: String, language: Language, messageId: String) {
        if (!packManager.isPackReady(language)) {
            _uiState.update {
                it.copy(
                    inlineMessage = "${language.englishName} pack is not downloaded. Showing text only — open Language Manager for offline audio.",
                )
            }
            return
        }
        ttsEngine.speak(
            text = text,
            language = language,
            messageId = messageId,
            onError = { err -> _uiState.update { it.copy(inlineMessage = err) } },
        )
    }
}
