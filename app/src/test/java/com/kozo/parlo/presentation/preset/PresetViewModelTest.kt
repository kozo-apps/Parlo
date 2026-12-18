package com.kozo.parlo.presentation.preset

import com.kozo.parlo.data.local.SettingsRepository
import com.kozo.parlo.data.local.UserSettings
import com.kozo.parlo.data.packs.LanguagePackManager
import com.kozo.parlo.data.packs.ModelRegistry
import com.kozo.parlo.data.preset.BuiltInPresets
import com.kozo.parlo.data.preset.PresetRepository
import com.kozo.parlo.domain.model.Language
import com.kozo.parlo.domain.model.LanguagePackStatus
import com.kozo.parlo.domain.model.ModelArtifactSpec
import com.kozo.parlo.domain.model.PackDownloadStage
import com.kozo.parlo.domain.model.PresetCategory
import com.kozo.parlo.domain.model.PresetPhrase
import com.kozo.parlo.engine.translation.OfflineTranslationEngine
import com.kozo.parlo.engine.tts.OfflineTtsEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class PresetViewModelTest {

    @Test
    fun seedsAllFiveBuiltInCategories_andCustomCrudWorks() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = InMemoryPresetRepository()
        val tts = RecordingTtsEngine()
        val vm = PresetViewModel(
            presetRepository = repo,
            settingsRepository = FakeSettings(Language.ENGLISH, Language.MALAY),
            packManager = SimplePackManager(setOf(Language.ENGLISH, Language.MALAY)),
            translationEngine = SimpleMtEngine(),
            ttsEngine = tts,
            workerDispatcher = dispatcher,
            externalScope = backgroundScope,
        )
        runCurrent()

        val all = vm.uiState.value.allPhrases
        assertTrue(all.size >= 20)
        val categories = all.map { it.category }.toSet()
        assertTrue(PresetCategory.GREETINGS in categories)
        assertTrue(PresetCategory.DIRECTIONS in categories)
        assertTrue(PresetCategory.FOOD in categories)
        assertTrue(PresetCategory.SHOPPING in categories)
        assertTrue(PresetCategory.EMERGENCY in categories)

        // Add custom phrase
        vm.addCustomPhrase(PresetCategory.CUSTOM, "Do you have vegan options?", "Adakah pilihan vegan?")
        runCurrent()
        val added = vm.uiState.value.allPhrases.first { it.isCustom }
        assertEquals("Do you have vegan options?", added.sourceText)
        assertEquals("Adakah pilihan vegan?", added.textFor(Language.MALAY))

        // Edit custom phrase
        vm.updateCustomPhrase(added, PresetCategory.FOOD, "No peanuts please", "Tiada kacang, ya")
        runCurrent()
        val edited = vm.uiState.value.allPhrases.first { it.id == added.id }
        assertEquals(PresetCategory.FOOD, edited.category)
        assertEquals("No peanuts please", edited.sourceText)
        assertEquals("Tiada kacang, ya", edited.textFor(Language.MALAY))

        // Delete custom phrase
        vm.deletePhrase(added.id)
        runCurrent()
        assertTrue(vm.uiState.value.allPhrases.none { it.id == added.id })
    }

    @Test
    fun tappingPreset_displaysTranslation_supports180Rotation_andPlaysOfflineTts() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = InMemoryPresetRepository()
        val tts = RecordingTtsEngine()
        val vm = PresetViewModel(
            presetRepository = repo,
            settingsRepository = FakeSettings(Language.ENGLISH, Language.JAPANESE),
            packManager = SimplePackManager(setOf(Language.ENGLISH, Language.JAPANESE)),
            translationEngine = SimpleMtEngine(),
            ttsEngine = tts,
            workerDispatcher = dispatcher,
            externalScope = backgroundScope,
        )
        runCurrent()

        val greeting = vm.uiState.value.allPhrases.first { it.id == "greet_hello" }
        vm.onPhraseTapped(greeting)
        runCurrent()

        assertEquals("こんにちは！はじめまして。", vm.uiState.value.resolvedTargetText)
        assertEquals(1, tts.calls.size)
        assertEquals("こんにちは！はじめまして。" to Language.JAPANESE, tts.calls.first())

        // Toggle 180-degree display rotation for local speaker
        assertFalse(vm.uiState.value.isDisplayRotated180)
        vm.toggleRotate180()
        assertTrue(vm.uiState.value.isDisplayRotated180)
    }

    @Test
    fun tappingPresetWithMissingPack_stillShowsTranslationAndFlagsMissingAudio() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val repo = InMemoryPresetRepository()
        val tts = RecordingTtsEngine()
        val vm = PresetViewModel(
            presetRepository = repo,
            settingsRepository = FakeSettings(Language.ENGLISH, Language.THAI),
            packManager = SimplePackManager(emptySet()), // Thai not installed
            translationEngine = SimpleMtEngine(),
            ttsEngine = tts,
            workerDispatcher = dispatcher,
            externalScope = backgroundScope,
        )
        runCurrent()

        assertFalse(vm.uiState.value.isTargetPackReady)
        val food = vm.uiState.value.allPhrases.first { it.id == "food_no_spicy" }
        vm.onPhraseTapped(food)
        runCurrent()

        assertEquals("ไม่เผ็ดนะครับ", vm.uiState.value.resolvedTargetText)
        assertTrue(tts.calls.isEmpty())
        assertNotNull(vm.uiState.value.inlineMessage)
        assertTrue(vm.uiState.value.inlineMessage!!.contains("Thai", ignoreCase = true))
    }

    private class InMemoryPresetRepository : PresetRepository {
        private val list = MutableStateFlow<List<PresetPhrase>>(emptyList())
        override val phrases: Flow<List<PresetPhrase>> = list.asStateFlow()

        override suspend fun seedBuiltInIfNeeded() {
            if (list.value.isEmpty()) list.value = BuiltInPresets.phrases
        }

        override suspend fun addCustomPhrase(
            category: PresetCategory,
            sourceLanguage: Language,
            sourceText: String,
            translations: Map<Language, String>,
        ): PresetPhrase {
            val phrase = PresetPhrase(
                id = "custom_${list.value.size + 1}",
                category = category,
                sourceLanguage = sourceLanguage,
                sourceText = sourceText,
                translations = translations,
                isCustom = true,
                createdAtMs = System.currentTimeMillis(),
            )
            list.update { listOf(phrase) + it }
            return phrase
        }

        override suspend fun updatePhrase(phrase: PresetPhrase) {
            list.update { items -> items.map { if (it.id == phrase.id) phrase else it } }
        }

        override suspend fun deletePhrase(id: String) {
            list.update { items -> items.filterNot { it.id == id } }
        }
    }

    private class FakeSettings(user: Language, local: Language) : SettingsRepository {
        override val settings: Flow<UserSettings> =
            MutableStateFlow(UserSettings(userLanguage = user, localLanguage = local))
        override suspend fun setUserLanguage(language: Language) = Unit
        override suspend fun setLocalLanguage(language: Language) = Unit
        override suspend fun swapLanguages() = Unit
        override suspend fun setAutoSpeakEnabled(enabled: Boolean) = Unit
        override suspend fun setAccentBoostEnabled(enabled: Boolean) = Unit
        override suspend fun setFirstRunPromptDismissed(dismissed: Boolean) = Unit
    }

    private class SimplePackManager(private val installed: Set<Language>) : LanguagePackManager {
        override val packStatuses: StateFlow<Map<Language, LanguagePackStatus>> = MutableStateFlow(
            Language.entries.associateWith {
                LanguagePackStatus(
                    language = it,
                    spec = ModelRegistry.specFor(it),
                    stage = if (it in installed) PackDownloadStage.INSTALLED else PackDownloadStage.NOT_INSTALLED,
                )
            },
        )
        override val totalInstalledBytes: StateFlow<Long> = MutableStateFlow(0L)
        override fun refreshInstalledPacks() = Unit
        override fun downloadPack(language: Language) = Unit
        override fun retryPack(language: Language) = Unit
        override fun cancelDownload(language: Language) = Unit
        override fun cancelAllDownloads() = Unit
        override fun deletePack(language: Language) = Unit
        override fun isPackReady(language: Language): Boolean = language in installed
        override fun isPairReady(userLanguage: Language, localLanguage: Language): Boolean =
            userLanguage in installed && localLanguage in installed
        override fun missingLanguagesFor(userLanguage: Language, localLanguage: Language): List<Language> =
            listOf(userLanguage, localLanguage).filterNot { it in installed }
        override fun artifactDirectory(spec: ModelArtifactSpec): File = File("/tmp/${spec.targetSubdir}")
    }

    private class SimpleMtEngine : OfflineTranslationEngine {
        override suspend fun translate(
            text: String,
            sourceLanguage: Language,
            targetLanguage: Language,
            isPartial: Boolean,
            timeoutMs: Long,
        ): String = "translated:$text"

        override fun release() = Unit
    }

    private class RecordingTtsEngine : OfflineTtsEngine {
        override val isSpeaking: StateFlow<Boolean> = MutableStateFlow(false)
        override val activeMessageId: StateFlow<String?> = MutableStateFlow(null)
        val calls = mutableListOf<Pair<String, Language>>()
        override fun speak(text: String, language: Language, messageId: String?, onError: ((String) -> Unit)?) {
            calls.add(text to language)
        }
        override fun stop() = Unit
        override fun release() = Unit
    }
}
