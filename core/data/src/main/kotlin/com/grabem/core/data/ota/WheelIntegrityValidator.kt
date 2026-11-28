package com.grabem.core.data.ota

import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Validates downloaded Python `.whl` archives for:
 * 1) Exact SHA-256 digest match.
 * 2) Zero path traversal (`../`) entries.
 * 3) Strictly pure-Python contents (zero `.so` / `.dll` / `.dylib` binaries, enforcing 16 KB ELF safety).
 */
object WheelIntegrityValidator {

    private val DISALLOWED_BINARY_EXTENSIONS = setOf(
        ".so",
        ".dll",
        ".dylib",
        ".pyd",
        ".exe",
        ".sl",
    )

    fun computeSha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verifyDigest(file: File, expectedSha256Hex: String): Boolean {
        val cleanExpected = expectedSha256Hex.trim().lowercase(Locale.US)
        if (cleanExpected.length != 64) return false
        val actual = computeSha256Hex(file).lowercase(Locale.US)
        return actual == cleanExpected
    }

    fun extractValidatedPurePythonWheel(
        wheelFile: File,
        destinationDir: File,
    ): Result<Int> = runCatching {
        require(wheelFile.exists() && wheelFile.isFile) { "Wheel file missing: ${wheelFile.name}" }
        if (destinationDir.exists()) {
            destinationDir.deleteRecursively()
        }
        destinationDir.mkdirs()

        val destCanonical = destinationDir.canonicalPath
        var extractedFiles = 0
        var totalUncompressedBytes = 0L

        wheelFile.inputStream().use { fis ->
            extractedFiles = extractStream(fis, destCanonical, destinationDir) { delta ->
                totalUncompressedBytes += delta
                require(totalUncompressedBytes <= MAX_UNCOMPRESSED_WHEEL_BYTES) {
                    "Wheel archive exceeds safe extraction size limit"
                }
            }
        }
        require(extractedFiles > 0) { "Wheel archive contained no files" }
        extractedFiles
    }.onFailure {
        destinationDir.deleteRecursively()
    }

    private fun extractStream(
        input: InputStream,
        destCanonical: String,
        destinationDir: File,
        onBytesWritten: (Long) -> Unit,
    ): Int {
        var count = 0
        ZipInputStream(input.buffered()).use { zip ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val entry = zip.nextEntry ?: break
                val rawName = entry.name
                require(!rawName.startsWith("/") && !rawName.contains("..")) {
                    "Rejected path-traversal wheel entry: $rawName"
                }

                val targetFile = File(destinationDir, rawName)
                val targetCanonical = targetFile.canonicalPath
                require(targetCanonical == destCanonical || targetCanonical.startsWith("$destCanonical${File.separator}")) {
                    "Wheel entry escaped destination directory: $rawName"
                }

                val lowerName = rawName.lowercase(Locale.US)
                require(DISALLOWED_BINARY_EXTENSIONS.none { lowerName.endsWith(it) || ".so." in lowerName }) {
                    "Rejected non-pure-Python binary inside OTA wheel: $rawName"
                }

                if (entry.isDirectory) {
                    targetFile.mkdirs()
                } else {
                    targetFile.parentFile?.mkdirs()
                    FileOutputStream(targetFile).use { fos ->
                        while (true) {
                            val read = zip.read(buffer)
                            if (read < 0) break
                            if (read == 0) continue
                            onBytesWritten(read.toLong())
                            fos.write(buffer, 0, read)
                        }
                        fos.flush()
                    }
                    count++
                }
                zip.closeEntry()
            }
        }
        return count
    }

    private const val MAX_UNCOMPRESSED_WHEEL_BYTES = 120L * 1024L * 1024L
}
