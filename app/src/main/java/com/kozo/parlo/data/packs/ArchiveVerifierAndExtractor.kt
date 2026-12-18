package com.kozo.parlo.data.packs

import com.kozo.parlo.domain.model.ArchiveFormat
import com.kozo.parlo.domain.model.ModelArtifactSpec
import kotlinx.coroutines.CancellationException
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

data class VerifiedArtifactResult(
    val installedDirOrFile: File,
    val totalInstalledBytes: Long,
    val sha256: String,
)

class ArchiveIntegrityException(message: String, cause: Throwable? = null) : IOException(message, cause)

interface ArtifactVerifierAndExtractor {
    @Throws(ArchiveIntegrityException::class, IOException::class)
    fun verifyAndInstall(
        downloadedFile: File,
        spec: ModelArtifactSpec,
        targetDir: File,
        precomputedSha256: String? = null,
        isCancelled: () -> Boolean = { false },
        onProgress: (processedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): VerifiedArtifactResult

    fun hasValidInstalledFiles(spec: ModelArtifactSpec, targetDir: File): Boolean
}

class DefaultArtifactVerifierAndExtractor : ArtifactVerifierAndExtractor {

    override fun verifyAndInstall(
        downloadedFile: File,
        spec: ModelArtifactSpec,
        targetDir: File,
        precomputedSha256: String?,
        isCancelled: () -> Boolean,
        onProgress: (processedBytes: Long, totalBytes: Long) -> Unit,
    ): VerifiedArtifactResult {
        if (isCancelled()) throw CancellationException("Cancelled before verification")
        if (!downloadedFile.exists() || !downloadedFile.isFile) {
            throw ArchiveIntegrityException("Downloaded file is missing for ${spec.displayName}.")
        }
        val fileSize = downloadedFile.length()
        if (fileSize < spec.minValidBytes) {
            throw ArchiveIntegrityException(
                "Downloaded file for ${spec.displayName} is truncated ($fileSize bytes < ${spec.minValidBytes} bytes).",
            )
        }

        val expectedHash = spec.expectedSha256
        val actualSha256 = when {
            !precomputedSha256.isNullOrBlank() -> precomputedSha256
            !expectedHash.isNullOrBlank() -> computeSha256(downloadedFile, isCancelled)
            else -> "size:$fileSize"
        }

        if (!expectedHash.isNullOrBlank() && !expectedHash.equals(actualSha256, ignoreCase = true)) {
            throw ArchiveIntegrityException(
                "Checksum mismatch for ${spec.displayName}. Expected $expectedHash, got $actualSha256.",
            )
        }

        return when (spec.archiveFormat) {
            ArchiveFormat.RAW_FILE -> installRawFile(downloadedFile, spec, targetDir, actualSha256, onProgress)
            ArchiveFormat.TAR_BZ2 -> extractTarBz2(
                downloadedFile = downloadedFile,
                spec = spec,
                targetDir = targetDir,
                sha256 = actualSha256,
                isCancelled = isCancelled,
                onProgress = onProgress,
            )
        }
    }

    override fun hasValidInstalledFiles(spec: ModelArtifactSpec, targetDir: File): Boolean {
        if (!targetDir.exists()) return false
        return when (spec.archiveFormat) {
            ArchiveFormat.RAW_FILE -> {
                val expectedFile = File(targetDir, spec.fileName ?: spec.id)
                expectedFile.exists() && expectedFile.isFile && expectedFile.length() >= spec.minValidBytes
            }
            ArchiveFormat.TAR_BZ2 -> {
                val files = targetDir.walkTopDown().filter { it.isFile }.toList()
                if (files.isEmpty()) return false
                spec.requiredExtensions.all { ext ->
                    files.any { it.name.endsWith(ext, ignoreCase = true) && it.length() > 0L }
                }
            }
        }
    }

    private fun installRawFile(
        downloadedFile: File,
        spec: ModelArtifactSpec,
        targetDir: File,
        sha256: String,
        onProgress: (Long, Long) -> Unit,
    ): VerifiedArtifactResult {
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw IOException("Failed to create model directory: ${targetDir.absolutePath}")
        }
        val destFile = File(targetDir, spec.fileName ?: spec.id)
        if (destFile.exists()) {
            destFile.delete()
        }
        if (!downloadedFile.renameTo(destFile)) {
            downloadedFile.copyTo(destFile, overwrite = true)
            downloadedFile.delete()
        }
        if (spec.requiredExtensions.any { it.equals(".json", ignoreCase = true) }) {
            val firstNonWhitespace = destFile.inputStream().bufferedReader().use { reader ->
                var ch = reader.read()
                while (ch != -1 && ch.toChar().isWhitespace()) {
                    ch = reader.read()
                }
                ch.toChar()
            }
            if (firstNonWhitespace != '{' && firstNonWhitespace != '[') {
                destFile.delete()
                throw ArchiveIntegrityException("Invalid JSON payload for ${spec.displayName}.")
            }
        }
        val size = destFile.length()
        onProgress(size, size.coerceAtLeast(1L))
        return VerifiedArtifactResult(
            installedDirOrFile = destFile,
            totalInstalledBytes = size,
            sha256 = sha256,
        )
    }

    private fun extractTarBz2(
        downloadedFile: File,
        spec: ModelArtifactSpec,
        targetDir: File,
        sha256: String,
        isCancelled: () -> Boolean,
        onProgress: (processedBytes: Long, totalBytes: Long) -> Unit,
    ): VerifiedArtifactResult {
        verifyBzip2Header(downloadedFile, spec.displayName)

        val totalArchiveBytes = downloadedFile.length().coerceAtLeast(1L)
        val stagingDir = File(targetDir.parentFile ?: targetDir, "${targetDir.name}_staging_${System.nanoTime()}")
        if (stagingDir.exists()) {
            stagingDir.deleteRecursively()
        }
        if (!stagingDir.mkdirs()) {
            throw IOException("Failed to create staging directory: ${stagingDir.absolutePath}")
        }

        var extractedBytes = 0L
        var extractedFileCount = 0
        var lastReportedBytes = -1L
        val reportThresholdBytes = (totalArchiveBytes / 100L).coerceAtLeast(64 * 1024L)

        try {
            val canonicalStaging = stagingDir.canonicalPath
            FileInputStream(downloadedFile).use { fis ->
                val countingInput = CountingInputStream(fis)
                BufferedInputStream(countingInput, INPUT_BUFFER_BYTES).use { bis ->
                    // decompressConcatenated = true handles multi-stream pbzip2/lbzip2 archives cleanly
                    BZip2CompressorInputStream(bis, true).use { bzis ->
                        TarArchiveInputStream(bzis, TAR_BUFFER_BYTES).use { tais ->
                            val buffer = ByteArray(COPY_BUFFER_BYTES)
                            var entry = tais.nextEntry
                            while (entry != null) {
                                if (isCancelled()) {
                                    throw CancellationException("Extraction cancelled by user")
                                }
                                if (entry.isSymbolicLink || entry.isLink) {
                                    entry = tais.nextEntry
                                    continue
                                }
                                val outFile = File(stagingDir, entry.name)
                                val canonicalOut = outFile.canonicalPath
                                if (!canonicalOut.startsWith(canonicalStaging + File.separator) &&
                                    canonicalOut != canonicalStaging
                                ) {
                                    throw ArchiveIntegrityException("Blocked unsafe archive entry: ${entry.name}")
                                }
                                if (entry.isDirectory) {
                                    outFile.mkdirs()
                                } else {
                                    outFile.parentFile?.mkdirs()
                                    BufferedOutputStream(FileOutputStream(outFile), OUTPUT_BUFFER_BYTES).use { bos ->
                                        while (true) {
                                            if (isCancelled()) {
                                                throw CancellationException("Extraction cancelled by user")
                                            }
                                            val read = tais.read(buffer)
                                            if (read <= 0) break
                                            bos.write(buffer, 0, read)
                                            extractedBytes += read

                                            val compressedRead = countingInput.bytesRead
                                            if (compressedRead - lastReportedBytes >= reportThresholdBytes) {
                                                lastReportedBytes = compressedRead
                                                onProgress(
                                                    compressedRead.coerceAtMost(totalArchiveBytes),
                                                    totalArchiveBytes,
                                                )
                                            }
                                        }
                                    }
                                    extractedFileCount++
                                }
                                entry = tais.nextEntry
                            }
                        }
                    }
                }
            }

            onProgress(totalArchiveBytes, totalArchiveBytes)

            if (extractedFileCount == 0 || !hasValidInstalledFiles(spec, stagingDir)) {
                throw ArchiveIntegrityException(
                    "Extracted archive for ${spec.displayName} is missing required model files (${spec.requiredExtensions.joinToString()}).",
                )
            }

            if (targetDir.exists()) {
                targetDir.deleteRecursively()
            }
            targetDir.parentFile?.mkdirs()
            if (!stagingDir.renameTo(targetDir)) {
                stagingDir.copyRecursively(targetDir, overwrite = true)
                stagingDir.deleteRecursively()
            }
            downloadedFile.delete()
            return VerifiedArtifactResult(
                installedDirOrFile = targetDir,
                totalInstalledBytes = extractedBytes,
                sha256 = sha256,
            )
        } catch (c: CancellationException) {
            stagingDir.deleteRecursively()
            throw c
        } catch (e: ArchiveIntegrityException) {
            stagingDir.deleteRecursively()
            throw e
        } catch (e: Exception) {
            stagingDir.deleteRecursively()
            throw ArchiveIntegrityException("Corrupted archive for ${spec.displayName}: ${e.message}", e)
        }
    }

    private fun verifyBzip2Header(file: File, displayName: String) {
        val header = ByteArray(3)
        val bytesRead = FileInputStream(file).use { it.read(header) }
        if (bytesRead < 3 || header[0] != 'B'.code.toByte() || header[1] != 'Z'.code.toByte() || header[2] != 'h'.code.toByte()) {
            throw ArchiveIntegrityException("Archive header check failed for $displayName (expected BZip2 stream).")
        }
    }

    private fun computeSha256(file: File, isCancelled: () -> Boolean): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(128 * 1024)
        FileInputStream(file).use { fis ->
            while (true) {
                if (isCancelled()) throw CancellationException("Verification cancelled")
                val read = fis.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
        @Volatile
        var bytesRead: Long = 0L
            private set

        override fun read(): Int {
            val b = super.read()
            if (b != -1) bytesRead++
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = super.read(b, off, len)
            if (n > 0) bytesRead += n
            return n
        }
    }

    companion object {
        private const val INPUT_BUFFER_BYTES = 256 * 1024
        private const val OUTPUT_BUFFER_BYTES = 128 * 1024
        private const val COPY_BUFFER_BYTES = 64 * 1024
        private const val TAR_BUFFER_BYTES = 32 * 1024
    }
}
