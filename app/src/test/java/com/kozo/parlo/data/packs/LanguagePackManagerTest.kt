package com.kozo.parlo.data.packs

import com.kozo.parlo.data.local.InstalledArtifactEntity
import com.kozo.parlo.domain.model.Language
import com.kozo.parlo.domain.model.ModelArtifactSpec
import com.kozo.parlo.domain.model.PackDownloadStage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class LanguagePackManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun allSixLanguagesPresentInRegistry_andStartNotInstalled() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryArtifactStore()
        val manager = DefaultLanguagePackManager(
            modelsRootDir = tempFolder.newFolder("models"),
            artifactStore = store,
            downloader = FakeDownloader(),
            verifier = FakeVerifier(),
            ioDispatcher = dispatcher,
            scope = backgroundScope,
        )
        runCurrent()

        assertEquals(6, manager.packStatuses.value.size)
        for (lang in Language.entries) {
            val status = manager.packStatuses.value[lang]
            assertNotNull(status)
            assertEquals(PackDownloadStage.NOT_INSTALLED, status!!.stage)
            assertFalse(manager.isPackReady(lang))
        }
    }

    @Test
    fun downloadInstallAndSharedSafeDelete_preservesSharedModelsForOtherInstalledLanguage() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryArtifactStore()
        val rootDir = tempFolder.newFolder("models_shared")
        val manager = DefaultLanguagePackManager(
            modelsRootDir = rootDir,
            artifactStore = store,
            downloader = FakeDownloader(),
            verifier = FakeVerifier(),
            ioDispatcher = dispatcher,
            scope = backgroundScope,
        )
        runCurrent()

        // Download English and Chinese (they share Silero VAD, SenseVoice-small, and NLLB-200)
        manager.downloadPack(Language.ENGLISH)
        runCurrent()
        assertTrue(manager.isPackReady(Language.ENGLISH))
        assertEquals(PackDownloadStage.INSTALLED, manager.packStatuses.value[Language.ENGLISH]?.stage)

        manager.downloadPack(Language.CHINESE)
        runCurrent()
        assertTrue(manager.isPackReady(Language.CHINESE))
        assertTrue(manager.isPairReady(Language.ENGLISH, Language.CHINESE))

        // Delete Chinese -> Chinese TTS is removed, but shared SenseVoice/NLLB/VAD stay so English remains INSTALLED!
        manager.deletePack(Language.CHINESE)
        runCurrent()
        assertFalse(manager.isPackReady(Language.CHINESE))
        assertTrue(manager.isPackReady(Language.ENGLISH))
        assertEquals(listOf(Language.CHINESE), manager.missingLanguagesFor(Language.ENGLISH, Language.CHINESE))

        // Delete English (last installed language) -> shared artifacts are now cleaned up too
        manager.deletePack(Language.ENGLISH)
        runCurrent()
        assertFalse(manager.isPackReady(Language.ENGLISH))
        assertEquals(0L, manager.totalInstalledBytes.value)
        assertTrue(store.getAll().isEmpty())
    }

    @Test
    fun archiveIntegrityFailure_transitionsToFailed_andRetryInstallsCleanly() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryArtifactStore()
        val verifier = FakeVerifier(failOnce = true)
        val manager = DefaultLanguagePackManager(
            modelsRootDir = tempFolder.newFolder("models_retry"),
            artifactStore = store,
            downloader = FakeDownloader(),
            verifier = verifier,
            ioDispatcher = dispatcher,
            scope = backgroundScope,
        )
        runCurrent()

        manager.downloadPack(Language.GERMAN)
        runCurrent()

        val failedStatus = manager.packStatuses.value[Language.GERMAN]!!
        assertEquals(
            "Expected FAILED but was ${failedStatus.stage}, err=${failedStatus.errorMessage}, installed=${store.getAll().map { it.artifactId }}",
            PackDownloadStage.FAILED,
            failedStatus.stage,
        )
        assertNotNull(failedStatus.errorMessage)
        assertTrue(failedStatus.errorMessage!!.contains("Corrupted", ignoreCase = true))

        // Retry succeeds
        manager.retryPack(Language.GERMAN)
        runCurrent()
        assertEquals(PackDownloadStage.INSTALLED, manager.packStatuses.value[Language.GERMAN]?.stage)
        assertTrue(manager.isPackReady(Language.GERMAN))
    }

    @Test
    fun cancelDownload_transitionsToCancelledState() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val gate = CompletableDeferred<Unit>()
        val blockingDownloader = object : ArtifactDownloader {
            override suspend fun download(
                url: String,
                destinationFile: File,
                onProgress: (Long, Long) -> Unit,
            ) {
                onProgress(500L, 1_000L)
                gate.await()
            }
        }
        val manager = DefaultLanguagePackManager(
            modelsRootDir = tempFolder.newFolder("models_cancel"),
            artifactStore = InMemoryArtifactStore(),
            downloader = blockingDownloader,
            verifier = FakeVerifier(),
            ioDispatcher = dispatcher,
            scope = backgroundScope,
        )
        runCurrent()

        manager.downloadPack(Language.THAI)
        runCurrent()
        assertEquals(PackDownloadStage.DOWNLOADING, manager.packStatuses.value[Language.THAI]?.stage)

        manager.cancelDownload(Language.THAI)
        runCurrent()
        assertEquals(PackDownloadStage.CANCELLED, manager.packStatuses.value[Language.THAI]?.stage)
        assertFalse(manager.isPackReady(Language.THAI))
    }

    private class InMemoryArtifactStore : InstalledArtifactStore {
        private val map = linkedMapOf<String, InstalledArtifactEntity>()
        override suspend fun getAll(): List<InstalledArtifactEntity> = map.values.toList()
        override suspend fun upsert(entity: InstalledArtifactEntity) { map[entity.artifactId] = entity }
        override suspend fun deleteById(artifactId: String) { map.remove(artifactId) }
    }

    private class FakeDownloader : ArtifactDownloader {
        override suspend fun download(
            url: String,
            destinationFile: File,
            onProgress: (Long, Long) -> Unit,
        ) {
            destinationFile.parentFile?.mkdirs()
            destinationFile.writeBytes(ByteArray(128) { 1 })
            onProgress(128L, 128L)
        }
    }

    private class FakeVerifier(private var failOnce: Boolean = false) : ArtifactVerifierAndExtractor {
        override fun verifyAndInstall(
            downloadedFile: File,
            spec: ModelArtifactSpec,
            targetDir: File,
        ): VerifiedArtifactResult {
            if (failOnce) {
                failOnce = false
                throw ArchiveIntegrityException("Corrupted archive detected")
            }
            targetDir.mkdirs()
            val out = File(targetDir, spec.fileName ?: "${spec.id}.onnx")
            out.writeBytes(ByteArray(64) { 2 })
            return VerifiedArtifactResult(
                installedDirOrFile = out,
                totalInstalledBytes = 64L,
                sha256 = "fakehash_${spec.id}",
            )
        }

        override fun hasValidInstalledFiles(spec: ModelArtifactSpec, targetDir: File): Boolean =
            targetDir.exists() && targetDir.walkTopDown().any { it.isFile }
    }
}
