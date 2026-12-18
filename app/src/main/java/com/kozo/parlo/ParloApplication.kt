package com.kozo.parlo

import android.app.Application
import com.kozo.parlo.data.local.DataStoreSettingsRepository
import com.kozo.parlo.data.local.ParloDatabase
import com.kozo.parlo.data.local.SettingsRepository
import com.kozo.parlo.data.packs.DefaultLanguagePackManager
import com.kozo.parlo.data.packs.LanguagePackManager
import com.kozo.parlo.data.packs.RoomInstalledArtifactStore
import com.kozo.parlo.data.preset.PresetRepository
import com.kozo.parlo.data.preset.RoomPresetRepository
import com.kozo.parlo.engine.audio.AndroidAudioCaptureSource
import com.kozo.parlo.engine.audio.AudioCaptureSource
import com.kozo.parlo.engine.stt.OfflineSttEngine
import com.kozo.parlo.engine.stt.SherpaOfflineSttEngine
import com.kozo.parlo.engine.translation.OfflineTranslationEngine
import com.kozo.parlo.engine.translation.OnnxNllbTranslationEngine
import com.kozo.parlo.engine.tts.OfflineTtsEngine
import com.kozo.parlo.engine.tts.SherpaOfflineTtsEngine
import java.io.File

class AppContainer(application: Application) {
    val database: ParloDatabase = ParloDatabase.build(application)
    val settingsRepository: SettingsRepository = DataStoreSettingsRepository(application)
    val presetRepository: PresetRepository = RoomPresetRepository(database.presetPhraseDao())

    private val modelsRootDir: File = File(application.filesDir, "parlo_models")

    val packManager: LanguagePackManager = DefaultLanguagePackManager(
        modelsRootDir = modelsRootDir,
        artifactStore = RoomInstalledArtifactStore(database.installedArtifactDao()),
        serviceTrigger = { com.kozo.parlo.data.packs.PackDownloadForegroundService.start(application) },
    )

    val audioCaptureSource: AudioCaptureSource = AndroidAudioCaptureSource()
    val sttEngine: OfflineSttEngine = SherpaOfflineSttEngine(packManager)
    val translationEngine: OfflineTranslationEngine = OnnxNllbTranslationEngine(packManager)
    val ttsEngine: OfflineTtsEngine = SherpaOfflineTtsEngine(packManager)
}

class ParloApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
