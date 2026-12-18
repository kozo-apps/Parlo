package com.kozo.parlo.data.packs

import com.kozo.parlo.data.local.InstalledArtifactDao
import com.kozo.parlo.data.local.InstalledArtifactEntity
import com.kozo.parlo.domain.model.ArchiveFormat
import com.kozo.parlo.domain.model.ComponentInstallStatus
import com.kozo.parlo.domain.model.Language
import com.kozo.parlo.domain.model.LanguagePackSpec
import com.kozo.parlo.domain.model.LanguagePackStatus
import com.kozo.parlo.domain.model.ModelArtifactSpec
import com.kozo.parlo.domain.model.ModelComponentType
import com.kozo.parlo.domain.model.PackDownloadStage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class DownloadResult(
    val totalBytes: Long,
    val sha256: String? = null,
)

interface ArtifactDownloader {
    @Throws(IOException::class)
    suspend fun download(
        url: String,
        destinationFile: File,
        onProgress: (bytesRead: Long, contentLength: Long) -> Unit,
    ): DownloadResult
}

/**
 * Streaming HTTP downloader with Range-resume support and inline SHA-256 hashing so
 * large models never need an extra full-file disk read during verification and transient
 * network drops resume instead of starting over from 0%.
 */
class OkHttpArtifactDownloader(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .build(),
) : ArtifactDownloader {
    override suspend fun download(
        url: String,
        destinationFile: File,
        onProgress: (bytesRead: Long, contentLength: Long) -> Unit,
    ): DownloadResult = withContext(Dispatchers.IO) {
        destinationFile.parentFile?.mkdirs()
        val existingBytes = if (destinationFile.exists() && destinationFile.isFile) {
            destinationFile.length()
        } else {
            0L
        }

        val requestBuilder = Request.Builder().url(url)
        if (existingBytes > 0L) {
            requestBuilder.header("Range", "bytes=$existingBytes-")
        }
        val call = client.newCall(requestBuilder.build())
        try {
            call.execute().use { response ->
                // HTTP 416 Range Not Satisfiable -> existing partial file may already be complete or mismatched; restart cleanly
                if (response.code == 416 && existingBytes > 0L) {
                    destinationFile.delete()
                    return@withContext download(url, destinationFile, onProgress)
                }
                if (!response.isSuccessful) {
                    throw IOException("Download failed (HTTP ${response.code}) for $url")
                }
                val body = response.body ?: throw IOException("Empty response body for $url")

                val isResumed = response.code == 206 && existingBytes > 0L
                val startOffset = if (isResumed) existingBytes else 0L
                val remainingLength = body.contentLength()
                val totalLength = if (remainingLength > 0L) startOffset + remainingLength else -1L

                // Only compute inline SHA-256 on full fresh streams; resumed files skip double-pass unless expectedSha256 is set
                val digest = if (!isResumed) MessageDigest.getInstance("SHA-256") else null
                val buffer = ByteArray(128 * 1024)
                var totalRead = startOffset
                var lastProgressEmitMs = 0L

                body.byteStream().use { input ->
                    BufferedOutputStream(FileOutputStream(destinationFile, isResumed), 128 * 1024).use { output ->
                        while (true) {
                            ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            digest?.update(buffer, 0, read)
                            totalRead += read

                            val now = System.currentTimeMillis()
                            if (now - lastProgressEmitMs >= 120L || (totalLength > 0L && totalRead >= totalLength)) {
                                lastProgressEmitMs = now
                                onProgress(totalRead, totalLength)
                            }
                        }
                        output.flush()
                    }
                }
                onProgress(totalRead, if (totalLength > 0L) totalLength else totalRead)

                val sha256Hex = digest?.digest()?.joinToString("") { "%02x".format(it) }
                DownloadResult(totalBytes = totalRead, sha256 = sha256Hex)
            }
        } catch (c: CancellationException) {
            call.cancel()
            destinationFile.delete()
            throw c
        } catch (e: Exception) {
            // Keep partial .part file on transient IO failure so Retry can resume via HTTP Range
            throw e
        }
    }
}

interface InstalledArtifactStore {
    suspend fun getAll(): List<InstalledArtifactEntity>
    suspend fun upsert(entity: InstalledArtifactEntity)
    suspend fun deleteById(artifactId: String)
}

class RoomInstalledArtifactStore(
    private val dao: InstalledArtifactDao,
) : InstalledArtifactStore {
    override suspend fun getAll(): List<InstalledArtifactEntity> = dao.getAll()
    override suspend fun upsert(entity: InstalledArtifactEntity) = dao.upsert(entity)
    override suspend fun deleteById(artifactId: String) = dao.deleteById(artifactId)
}

/**
 * Bridge invoked when pack downloads start/stop so Android can promote the process
 * to a Foreground Service (allowing users to swipe up and use other apps while waiting).
 */
fun interface BackgroundDownloadServiceTrigger {
    fun onDownloadStarted(language: Language)
}

interface LanguagePackManager {
    val packStatuses: StateFlow<Map<Language, LanguagePackStatus>>
    val totalInstalledBytes: StateFlow<Long>

    fun refreshInstalledPacks()
    fun downloadPack(language: Language)
    fun retryPack(language: Language)
    fun cancelDownload(language: Language)
    fun cancelAllDownloads()
    fun deletePack(language: Language)

    fun isPackReady(language: Language): Boolean
    fun isPairReady(userLanguage: Language, localLanguage: Language): Boolean
    fun missingLanguagesFor(userLanguage: Language, localLanguage: Language): List<Language>
    fun artifactDirectory(spec: ModelArtifactSpec): File
}

class DefaultLanguagePackManager(
    private val modelsRootDir: File,
    private val artifactStore: InstalledArtifactStore,
    private val downloader: ArtifactDownloader = OkHttpArtifactDownloader(),
    private val verifier: ArtifactVerifierAndExtractor = DefaultArtifactVerifierAndExtractor(),
    private val serviceTrigger: BackgroundDownloadServiceTrigger? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + ioDispatcher),
) : LanguagePackManager {

    private val activeJobs = mutableMapOf<Language, Job>()
    private val artifactMutexes = mutableMapOf<String, Mutex>()
    private val mutexGuard = Any()
    private val installedArtifacts = MutableStateFlow<Map<String, InstalledArtifactEntity>>(emptyMap())

    private val _packStatuses = MutableStateFlow(buildInitialStatuses(emptyMap()))
    override val packStatuses: StateFlow<Map<Language, LanguagePackStatus>> = _packStatuses.asStateFlow()

    private val _totalInstalledBytes = MutableStateFlow(0L)
    override val totalInstalledBytes: StateFlow<Long> = _totalInstalledBytes.asStateFlow()

    init {
        refreshInstalledPacks()
    }

    override fun artifactDirectory(spec: ModelArtifactSpec): File =
        File(modelsRootDir, spec.targetSubdir)

    private fun tempFileFor(artifact: ModelArtifactSpec): File =
        File(File(modelsRootDir, ".tmp"), "${artifact.id}.part")

    override fun refreshInstalledPacks() {
        scope.launch(ioDispatcher) {
            val stored = artifactStore.getAll()
            val validMap = mutableMapOf<String, InstalledArtifactEntity>()
            val allSpecs = ModelRegistry.allPacks.flatMap { it.allArtifacts }.associateBy { it.id }

            for (entity in stored) {
                val spec = allSpecs[entity.artifactId]
                if (spec != null && verifier.hasValidInstalledFiles(spec, artifactDirectory(spec))) {
                    validMap[entity.artifactId] = entity
                } else {
                    artifactStore.deleteById(entity.artifactId)
                }
            }
            installedArtifacts.value = validMap
            recomputeAllPackStatuses()
        }
    }

    override fun downloadPack(language: Language) {
        val current = _packStatuses.value[language]
        if (current?.isBusy == true) return

        val spec = ModelRegistry.specFor(language)

        // Immediately promote to busy state and start Foreground Service so swiping up never freezes downloads
        updatePackStatus(language) { status ->
            status.copy(
                stage = PackDownloadStage.DOWNLOADING,
                progress = 0f,
                downloadedBytes = 0L,
                totalBytes = spec.totalDownloadBytes,
                activeComponentLabel = "Starting ${language.englishName} pack…",
                errorMessage = null,
            )
        }
        serviceTrigger?.onDownloadStarted(language)

        val job = scope.launch(ioDispatcher) {
            val artifactsToInstall = spec.allArtifacts
            val alreadyInstalledIds = installedArtifacts.value.keys
            val pendingArtifacts = artifactsToInstall.filterNot { it.id in alreadyInstalledIds }

            if (pendingArtifacts.isEmpty()) {
                recomputeAllPackStatuses()
                return@launch
            }

            val totalPendingBytes = pendingArtifacts.sumOf { it.expectedSizeBytes }.coerceAtLeast(1L)
            var completedPendingBytes = 0L

            updatePackStatus(language) { status ->
                status.copy(
                    stage = PackDownloadStage.DOWNLOADING,
                    progress = 0f,
                    downloadedBytes = 0L,
                    totalBytes = totalPendingBytes,
                    activeComponentLabel = pendingArtifacts.first().displayName,
                    errorMessage = null,
                )
            }

            try {
                for (artifact in pendingArtifacts) {
                    ensureActive()
                    val mutex = mutexForArtifact(artifact.id)
                    mutex.withLock {
                        if (installedArtifacts.value.containsKey(artifact.id)) {
                            completedPendingBytes += artifact.expectedSizeBytes
                            return@withLock
                        }

                        val tempFile = tempFileFor(artifact)

                        updatePackStatus(language) { status ->
                            status.copy(
                                stage = PackDownloadStage.DOWNLOADING,
                                activeComponentLabel = artifact.displayName,
                                errorMessage = null,
                            )
                        }

                        val downloadResult = downloader.download(artifact.url, tempFile) { read, contentLength ->
                            val effectiveTotal = if (contentLength > 0L) contentLength else artifact.expectedSizeBytes
                            val clampedRead = read.coerceAtMost(effectiveTotal)
                            val overallRead = completedPendingBytes + clampedRead
                            val progress = (overallRead.toFloat() / totalPendingBytes.toFloat()).coerceIn(0f, 0.99f)
                            updatePackStatus(language) { status ->
                                status.copy(
                                    stage = PackDownloadStage.DOWNLOADING,
                                    progress = progress,
                                    downloadedBytes = overallRead,
                                    totalBytes = totalPendingBytes,
                                    activeComponentLabel = artifact.displayName,
                                )
                            }
                        }

                        ensureActive()
                        val isArchive = artifact.archiveFormat == ArchiveFormat.TAR_BZ2
                        updatePackStatus(language) { status ->
                            status.copy(
                                stage = if (isArchive) PackDownloadStage.EXTRACTING else PackDownloadStage.VERIFYING,
                                activeComponentLabel = if (isArchive) {
                                    "Extracting ${artifact.displayName} (0%)"
                                } else {
                                    "Installing ${artifact.displayName}"
                                },
                            )
                        }

                        val targetDir = artifactDirectory(artifact)
                        val verified = try {
                            verifier.verifyAndInstall(
                                downloadedFile = tempFile,
                                spec = artifact,
                                targetDir = targetDir,
                                precomputedSha256 = downloadResult.sha256,
                                isCancelled = { !isActive },
                                onProgress = { processed, total ->
                                    if (isArchive && total > 0L) {
                                        val extractPct = ((processed * 100L) / total).toInt().coerceIn(0, 100)
                                        val overallFraction = (completedPendingBytes.toFloat() + artifact.expectedSizeBytes.toFloat() * (extractPct / 100f)) / totalPendingBytes.toFloat()
                                        updatePackStatus(language) { status ->
                                            status.copy(
                                                stage = PackDownloadStage.EXTRACTING,
                                                progress = overallFraction.coerceIn(0f, 0.99f),
                                                activeComponentLabel = "Extracting ${artifact.displayName} ($extractPct%)",
                                            )
                                        }
                                    }
                                },
                            )
                        } catch (c: CancellationException) {
                            tempFile.delete()
                            throw c
                        } catch (e: ArchiveIntegrityException) {
                            // Corrupted or truncated file — delete so Retry downloads fresh
                            tempFile.delete()
                            throw e
                        }

                        val entity = InstalledArtifactEntity(
                            artifactId = artifact.id,
                            componentType = artifact.type.name,
                            localPath = verified.installedDirOrFile.absolutePath,
                            sizeBytes = verified.totalInstalledBytes,
                            sha256 = verified.sha256,
                            installedAtMs = System.currentTimeMillis(),
                        )
                        artifactStore.upsert(entity)
                        installedArtifacts.update { it + (artifact.id to entity) }
                        completedPendingBytes += artifact.expectedSizeBytes
                    }
                }

                recomputeAllPackStatuses()
            } catch (_: CancellationException) {
                updatePackStatus(language) { status ->
                    status.copy(
                        stage = PackDownloadStage.CANCELLED,
                        progress = 0f,
                        activeComponentLabel = null,
                        errorMessage = "Download cancelled",
                    )
                }
            } catch (e: Exception) {
                updatePackStatus(language) { status ->
                    status.copy(
                        stage = PackDownloadStage.FAILED,
                        activeComponentLabel = null,
                        errorMessage = e.message ?: "Download failed",
                    )
                }
            } finally {
                synchronized(activeJobs) {
                    activeJobs.remove(language)
                }
            }
        }

        synchronized(activeJobs) {
            activeJobs[language] = job
        }
    }

    override fun retryPack(language: Language) {
        cancelDownload(language)
        downloadPack(language)
    }

    override fun cancelDownload(language: Language) {
        val job = synchronized(activeJobs) { activeJobs.remove(language) }
        job?.cancel()
        val current = _packStatuses.value[language]
        if (current != null && current.isBusy) {
            updatePackStatus(language) {
                it.copy(
                    stage = PackDownloadStage.CANCELLED,
                    progress = 0f,
                    activeComponentLabel = null,
                    errorMessage = "Download cancelled",
                )
            }
        }
    }

    override fun cancelAllDownloads() {
        val activeLanguages = synchronized(activeJobs) { activeJobs.keys.toList() }
        activeLanguages.forEach { cancelDownload(it) }
    }

    override fun deletePack(language: Language) {
        cancelDownload(language)
        scope.launch(ioDispatcher) {
            val targetSpec = ModelRegistry.specFor(language)
            val otherInstalledLanguages = Language.entries.filter { other ->
                other != language && isPackReadyInternal(other, installedArtifacts.value)
            }
            val stillReferencedArtifactIds = otherInstalledLanguages
                .flatMap { ModelRegistry.specFor(it).allArtifacts }
                .map { it.id }
                .toSet()

            for (artifact in targetSpec.allArtifacts) {
                if (artifact.id !in stillReferencedArtifactIds) {
                    tempFileFor(artifact).delete()
                    val dir = artifactDirectory(artifact)
                    if (artifact.archiveFormat == ArchiveFormat.RAW_FILE) {
                        File(dir, artifact.fileName ?: artifact.id).delete()
                        if (dir.listFiles().isNullOrEmpty()) {
                            dir.deleteRecursively()
                        }
                    } else {
                        dir.deleteRecursively()
                    }
                    artifactStore.deleteById(artifact.id)
                    installedArtifacts.update { it - artifact.id }
                }
            }
            recomputeAllPackStatuses()
        }
    }

    override fun isPackReady(language: Language): Boolean =
        _packStatuses.value[language]?.isInstalled == true

    override fun isPairReady(userLanguage: Language, localLanguage: Language): Boolean =
        isPackReady(userLanguage) && isPackReady(localLanguage)

    override fun missingLanguagesFor(userLanguage: Language, localLanguage: Language): List<Language> =
        listOf(userLanguage, localLanguage).distinct().filterNot { isPackReady(it) }

    private fun mutexForArtifact(artifactId: String): Mutex =
        synchronized(mutexGuard) {
            artifactMutexes.getOrPut(artifactId) { Mutex() }
        }

    private fun isPackReadyInternal(
        language: Language,
        installed: Map<String, InstalledArtifactEntity>,
    ): Boolean = ModelRegistry.specFor(language).allArtifacts.all { it.id in installed }

    private fun recomputeAllPackStatuses() {
        val installed = installedArtifacts.value
        _totalInstalledBytes.value = installed.values.sumOf { it.sizeBytes }
        _packStatuses.update { currentMap ->
            Language.entries.associateWith { lang ->
                val existing = currentMap[lang]
                val spec = ModelRegistry.specFor(lang)
                val ready = isPackReadyInternal(lang, installed)
                val components = buildComponentStatuses(spec, installed)
                val installedSize = spec.allArtifacts.mapNotNull { installed[it.id]?.sizeBytes }.sum()
                if (existing != null && existing.isBusy && !ready) {
                    existing.copy(
                        installedSizeBytes = installedSize,
                        componentStatuses = components,
                    )
                } else {
                    LanguagePackStatus(
                        language = lang,
                        spec = spec,
                        stage = if (ready) PackDownloadStage.INSTALLED else PackDownloadStage.NOT_INSTALLED,
                        progress = if (ready) 1f else 0f,
                        downloadedBytes = if (ready) spec.totalDownloadBytes else 0L,
                        totalBytes = spec.totalDownloadBytes,
                        activeComponentLabel = null,
                        installedSizeBytes = installedSize,
                        componentStatuses = components,
                        errorMessage = null,
                    )
                }
            }
        }
    }

    private fun updatePackStatus(
        language: Language,
        transform: (LanguagePackStatus) -> LanguagePackStatus,
    ) {
        _packStatuses.update { current ->
            val existing = current[language] ?: return@update current
            current + (language to transform(existing))
        }
    }

    private fun buildInitialStatuses(
        installed: Map<String, InstalledArtifactEntity>,
    ): Map<Language, LanguagePackStatus> =
        Language.entries.associateWith { lang ->
            val spec = ModelRegistry.specFor(lang)
            val ready = isPackReadyInternal(lang, installed)
            LanguagePackStatus(
                language = lang,
                spec = spec,
                stage = if (ready) PackDownloadStage.INSTALLED else PackDownloadStage.NOT_INSTALLED,
                progress = if (ready) 1f else 0f,
                componentStatuses = buildComponentStatuses(spec, installed),
            )
        }

    private fun buildComponentStatuses(
        spec: LanguagePackSpec,
        installed: Map<String, InstalledArtifactEntity>,
    ): List<ComponentInstallStatus> {
        val sttInstalled = spec.vadArtifact.id in installed && spec.sttArtifacts.all { it.id in installed }
        val mtInstalled = spec.translationArtifacts.all { it.id in installed }
        val ttsInstalled = spec.ttsArtifacts.all { it.id in installed }
        return listOf(
            ComponentInstallStatus(
                type = ModelComponentType.STT,
                name = spec.sttArtifacts.lastOrNull()?.displayName ?: "Offline STT",
                isInstalled = sttInstalled,
                sizeBytes = spec.vadArtifact.expectedSizeBytes + spec.sttArtifacts.sumOf { it.expectedSizeBytes },
            ),
            ComponentInstallStatus(
                type = ModelComponentType.TRANSLATION,
                name = "NLLB-200 Bidirectional MT",
                isInstalled = mtInstalled,
                sizeBytes = spec.translationArtifacts.sumOf { it.expectedSizeBytes },
            ),
            ComponentInstallStatus(
                type = ModelComponentType.TTS,
                name = spec.ttsArtifacts.lastOrNull()?.displayName ?: "Offline TTS",
                isInstalled = ttsInstalled,
                sizeBytes = spec.ttsArtifacts.sumOf { it.expectedSizeBytes },
            ),
        )
    }
}
