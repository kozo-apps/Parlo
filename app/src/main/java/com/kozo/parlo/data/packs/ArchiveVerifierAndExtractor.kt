package com.kozo.parlo.data.packs

import com.kozo.parlo.domain.model.ArchiveFormat
import com.kozo.parlo.domain.model.ModelArtifactSpec
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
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
    ): VerifiedArtifactResult

    fun hasValidInstalledFiles(spec: ModelArtifactSpec, targetDir: File): Boolean
}

class DefaultArtifactVerifierAndExtractor : ArtifactVerifierAndExtractor {

    override fun verifyAndInstall(
        downloadedFile: File,
        spec: ModelArtifactSpec,
        targetDir: File,
    ): VerifiedArtifactResult {
        if (!downloadedFile.exists() || !downloadedFile.isFile) {
            throw ArchiveIntegrityException("Downloaded file is missing for ${spec.displayName}.")
        }
        val fileSize = downloadedFile.length()
        if (fileSize < spec.minValidBytes) {
            throw ArchiveIntegrityException(
                "Downloaded file for ${spec.displayName} is truncated ($fileSize bytes < ${spec.minValidBytes} bytes).",
            )
        }

        val actualSha256 = computeSha256(downloadedFile)
        val expectedHash = spec.expectedSha256
        if (!expectedHash.isNullOrBlank() && !expectedHash.equals(actualSha256, ignoreCase = true)) {
            throw ArchiveIntegrityException(
                "Checksum mismatch for ${spec.displayName}. Expected $expectedHash, got $actualSha256.",
            )
        }

        return when (spec.archiveFormat) {
            ArchiveFormat.RAW_FILE -> installRawFile(downloadedFile, spec, targetDir, actualSha256)
            ArchiveFormat.TAR_BZ2 -> extractTarBz2(downloadedFile, spec, targetDir, actualSha256)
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
        return VerifiedArtifactResult(
            installedDirOrFile = destFile,
            totalInstalledBytes = destFile.length(),
            sha256 = sha256,
        )
    }

    private fun extractTarBz2(
        downloadedFile: File,
        spec: ModelArtifactSpec,
        targetDir: File,
        sha256: String,
    ): VerifiedArtifactResult {
        verifyBzip2Header(downloadedFile, spec.displayName)

        val stagingDir = File(targetDir.parentFile ?: targetDir, "${targetDir.name}_staging_${System.nanoTime()}")
        if (stagingDir.exists()) {
            stagingDir.deleteRecursively()
        }
        if (!stagingDir.mkdirs()) {
            throw IOException("Failed to create staging directory: ${stagingDir.absolutePath}")
        }

        var extractedBytes = 0L
        var extractedFileCount = 0
        try {
            val canonicalStaging = stagingDir.canonicalPath
            FileInputStream(downloadedFile).use { fis ->
                BufferedInputStream(fis).use { bis ->
                    BZip2CompressorInputStream(bis).use { bzis ->
                        TarArchiveInputStream(bzis).use { tais ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            var entry = tais.nextEntry
                            while (entry != null) {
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
                                    FileOutputStream(outFile).use { fos ->
                                        while (true) {
                                            val read = tais.read(buffer)
                                            if (read <= 0) break
                                            fos.write(buffer, 0, read)
                                            extractedBytes += read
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

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        FileInputStream(file).use { fis ->
            while (true) {
                val read = fis.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
