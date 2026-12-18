package com.kozo.parlo.data.packs

import com.kozo.parlo.data.local.InstalledArtifactEntity
import com.kozo.parlo.domain.model.ArchiveFormat
import com.kozo.parlo.domain.model.Language
import com.kozo.parlo.domain.model.ModelArtifactSpec
import com.kozo.parlo.domain.model.ModelComponentType
import com.kozo.parlo.domain.model.PackDownloadStage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
class LanguagePackManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun allSixLanguagesPresentInRegistry_andLargeModelsAvoidTarBz2Extraction() = runTest {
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
            // Ensure no archive > 30 MB uses slow tar.bz2 extraction on mobile
            for (artifact in status.spec.allArtifacts) {
                if (artifact.archiveFormat == ArchiveFormat.TAR_BZ2) {
                    assertTrue(
                        "Large artifact ${artifact.id} (${artifact.expectedSizeBytes}) should not require tar.bz2 extraction",
                        artifact.expectedSizeBytes < 30_000_000L,
                    )
                }
            }
        }
    }

    @Test
    fun downloadInstallAndSharedSafeDelete_preservesSharedModelsForOtherInstalledLanguage() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val store = InMemoryArtifactStore()
        val rootDir = tempFolder.newFolder("models_shared")
        val triggeredLanguages = mutableListOf<Language>()
        val manager = DefaultLanguagePackManager(
            modelsRootDir = rootDir,
            artifactStore = store,
            downloader = FakeDownloader(),
            verifier = FakeVerifier(),
            serviceTrigger = { triggeredLanguages.add(it) },
            ioDispatcher = dispatcher,
            scope = backgroundScope,
        )
        runCurrent()

        // Download English and Chinese (they share Silero VAD, SenseVoice-small, and NLLB-200)
        manager.downloadPack(Language.ENGLISH)
        assertEquals(listOf(Language.ENGLISH), triggeredLanguages)
        runCurrent()
        assertTrue(manager.isPackReady(Language.ENGLISH))
        assertEquals(PackDownloadStage.INSTALLED, manager.packStatuses.value[Language.ENGLISH]?.stage)

        manager.downloadPack(Language.CHINESE)
        assertEquals(listOf(Language.ENGLISH, Language.CHINESE), triggeredLanguages)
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
        assertEquals(PackDownloadStage.FAILED, failedStatus.stage)
        assertNotNull(failedStatus.errorMessage)
        assertTrue(failedStatus.errorMessage!!.contains("Corrupted", ignoreCase = true))

        // Retry succeeds
        manager.retryPack(Language.GERMAN)
        runCurrent()
        assertEquals(PackDownloadStage.INSTALLED, manager.packStatuses.value[Language.GERMAN]?.stage)
        assertTrue(manager.isPackReady(Language.GERMAN))
    }

    @Test
    fun cancelAllDownloads_cancelsAllActiveBackgroundDownloadsCleanly() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val gate = CompletableDeferred<Unit>()
        val blockingDownloader = object : ArtifactDownloader {
            override suspend fun download(
                url: String,
                destinationFile: File,
                onProgress: (Long, Long) -> Unit,
            ): DownloadResult {
                onProgress(500L, 1_000L)
                gate.await()
                return DownloadResult(totalBytes = 1_000L)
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
        manager.downloadPack(Language.MALAY)
        runCurrent()
        assertEquals(PackDownloadStage.DOWNLOADING, manager.packStatuses.value[Language.THAI]?.stage)
        assertEquals(PackDownloadStage.DOWNLOADING, manager.packStatuses.value[Language.MALAY]?.stage)

        manager.cancelAllDownloads()
        runCurrent()
        assertEquals(PackDownloadStage.CANCELLED, manager.packStatuses.value[Language.THAI]?.stage)
        assertEquals(PackDownloadStage.CANCELLED, manager.packStatuses.value[Language.MALAY]?.stage)
        assertFalse(manager.isPackReady(Language.THAI))
        assertFalse(manager.isPackReady(Language.MALAY))
    }

    @Test
    fun tarBz2Extractor_reportsLiveProgressAndRespectsCancellation() {
        val verifier = DefaultArtifactVerifierAndExtractor()
        val archiveFile = File(tempFolder.root, "sample_voice.tar.bz2")
        createSampleTarBz2(archiveFile, payloadSizeBytes = 256 * 1024)

        val spec = ModelArtifactSpec(
            id = "test_voice_archive",
            type = ModelComponentType.TTS,
            displayName = "Test Voice",
            url = "https://example.invalid/test.tar.bz2",
            archiveFormat = ArchiveFormat.TAR_BZ2,
            expectedSizeBytes = archiveFile.length(),
            minValidBytes = 100L,
            targetSubdir = "tts/test",
            requiredExtensions = listOf(".onnx", ".txt"),
        )

        val targetDir = File(tempFolder.root, "extracted_ok")
        val progressEvents = mutableListOf<Pair<Long, Long>>()
        val result = verifier.verifyAndInstall(
            downloadedFile = archiveFile,
            spec = spec,
            targetDir = targetDir,
            precomputedSha256 = "abc123",
            onProgress = { done, total -> progressEvents.add(done to total) },
        )

        assertTrue(verifier.hasValidInstalledFiles(spec, targetDir))
        assertEquals("abc123", result.sha256)
        assertTrue("Expected extraction progress callbacks", progressEvents.isNotEmpty())
        assertEquals(progressEvents.last().second, progressEvents.last().first)

        // Verify mid-extraction cancellation aborts immediately and leaves no staging residue
        val archiveFile2 = File(tempFolder.root, "sample_voice_cancel.tar.bz2")
        createSampleTarBz2(archiveFile2, payloadSizeBytes = 128 * 1024)
        val cancelTarget = File(tempFolder.root, "extracted_cancel")
        var cancelled = false
        try {
            verifier.verifyAndInstall(
                downloadedFile = archiveFile2,
                spec = spec,
                targetDir = cancelTarget,
                isCancelled = { true },
            )
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue("Expected CancellationException when isCancelled returns true", cancelled)
        assertFalse(cancelTarget.exists())
    }

    private fun createSampleTarBz2(outputFile: File, payloadSizeBytes: Int) {
        BufferedOutputStream(FileOutputStream(outputFile)).use { bos ->
            BZip2CompressorOutputStream(bos).use { bzos ->
                TarArchiveOutputStream(bzos).use { taos ->
                    val modelBytes = ByteArray(payloadSizeBytes) { (it % 251).toByte() }
                    val modelEntry = TarArchiveEntry("voice/model.onnx").apply {
                        size = modelBytes.size.toLong()
                    }
                    taos.putArchiveEntry(modelEntry)
                    taos.write(modelBytes)
                    taos.closeArchiveEntry()

                    val tokensBytes = "a 0\nb 1\n".toByteArray()
                    val tokensEntry = TarArchiveEntry("voice/tokens.txt").apply {
                        size = tokensBytes.size.toLong()
                    }
                    taos.putArchiveEntry(tokensEntry)
                    taos.write(tokensBytes)
                    taos.closeArchiveEntry()
                }
            }
        }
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
        ): DownloadResult {
            destinationFile.parentFile?.mkdirs()
            destinationFile.writeBytes(ByteArray(128) { 1 })
            onProgress(128L, 128L)
            return DownloadResult(totalBytes = 128L, sha256 = "fake_dl_sha")
        }
    }

    private class FakeVerifier(private var failOnce: Boolean = false) : ArtifactVerifierAndExtractor {
        override fun verifyAndInstall(
            downloadedFile: File,
            spec: ModelArtifactSpec,
            targetDir: File,
            precomputedSha256: String?,
            isCancelled: () -> Boolean,
            onProgress: (Long, Long) -> Unit,
        ): VerifiedArtifactResult {
            if (failOnce) {
                failOnce = false
                throw ArchiveIntegrityException("Corrupted archive detected")
            }
            targetDir.mkdirs()
            val out = File(targetDir, spec.fileName ?: "${spec.id}.onnx")
            out.writeBytes(ByteArray(64) { 2 })
            onProgress(64L, 64L)
            return VerifiedArtifactResult(
                installedDirOrFile = out,
                totalInstalledBytes = 64L,
                sha256 = precomputedSha256 ?: "fakehash_${spec.id}",
            )
        }

        override fun hasValidInstalledFiles(spec: ModelArtifactSpec, targetDir: File): Boolean =
            targetDir.exists() && targetDir.walkTopDown().any { it.isFile }
    }
}
