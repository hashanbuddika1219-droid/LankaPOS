package com.lankapos.app.core

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/**
 * Header metadata of a ZELVO Binary Delta Patch (`ZLP1` format).
 */
data class DeltaPatchHeader(
    val baseSha256: String,
    val targetSha256: String,
    val targetSize: Long
)

/**
 * Pure Kotlin/JVM streaming binary delta patcher (`ZLP1` format) for ZELVO Smart Updates.
 *
 * Allows an already-installed ZELVO APK (`context.applicationInfo.sourceDir`) to be upgraded
 * by downloading ONLY the changed bytes (~3–5 MB instead of the full APK), copying all unchanged
 * native libraries, ML models, images, and resources directly from the installed APK on disk,
 * and cryptographically verifying both base and reconstructed target SHA-256 hashes before install.
 *
 * Uses streaming I/O with a 64 KB buffer (<1 MB RAM peak on any Android device).
 */
object ZelvoDeltaPatch {
    private val MAGIC = byteArrayOf('Z'.code.toByte(), 'L'.code.toByte(), 'P'.code.toByte(), '1'.code.toByte())
    private const val OP_EOF: Int = 0
    private const val OP_COPY: Int = 1
    private const val OP_LITERAL: Int = 2
    private const val IO_BUF_SIZE = 64 * 1024

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(IO_BUF_SIZE)
        BufferedInputStream(FileInputStream(file), IO_BUF_SIZE).use { input ->
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun readHeader(patchFile: File): Result<DeltaPatchHeader> = runCatching {
        DataInputStream(BufferedInputStream(FileInputStream(patchFile), 256)).use { din ->
            readHeaderFromStream(din)
        }
    }

    private fun readHeaderFromStream(din: DataInputStream): DeltaPatchHeader {
        val magic = ByteArray(4)
        din.readFully(magic)
        require(magic.contentEquals(MAGIC)) { "Invalid ZELVO delta patch header." }
        val baseHash = ByteArray(32)
        val targetHash = ByteArray(32)
        din.readFully(baseHash)
        din.readFully(targetHash)
        val targetSize = din.readLong()
        require(targetSize in 1L..500_000_000L) { "Invalid patch target size: $targetSize" }
        return DeltaPatchHeader(
            baseSha256 = baseHash.joinToString("") { "%02x".format(it) },
            targetSha256 = targetHash.joinToString("") { "%02x".format(it) },
            targetSize = targetSize
        )
    }

    /**
     * Applies [patchFile] onto [baseApk] to reconstruct [outputApk] byte-for-byte.
     * Verifies both [baseApk] SHA-256 before patching and [outputApk] SHA-256 + exact size after patching.
     */
    fun applyPatch(
        baseApk: File,
        patchFile: File,
        outputApk: File,
        onProgress: (writtenBytes: Long, totalTargetBytes: Long) -> Unit = { _, _ -> }
    ): Result<DeltaPatchHeader> = runCatching {
        require(baseApk.exists() && baseApk.isFile && baseApk.canRead()) { "Installed base APK is not readable." }
        require(patchFile.exists() && patchFile.isFile) { "Patch file is missing." }

        val header = readHeader(patchFile).getOrThrow()
        val actualBaseSha = sha256Hex(baseApk)
        require(actualBaseSha.equals(header.baseSha256, ignoreCase = true)) {
            "Installed APK hash does not match this patch (base mismatch)."
        }

        val baseLen = baseApk.length()
        val mdTarget = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(IO_BUF_SIZE)
        var written = 0L
        var lastEmitMs = 0L

        if (outputApk.exists()) outputApk.delete()

        try {
            FileInputStream(patchFile).use { rawIn ->
                val rawBuf = BufferedInputStream(rawIn, IO_BUF_SIZE)
                // Consume the 76-byte uncompressed header first
                val headerDin = DataInputStream(rawBuf)
                readHeaderFromStream(headerDin)

                DataInputStream(BufferedInputStream(GZIPInputStream(rawBuf, IO_BUF_SIZE), IO_BUF_SIZE)).use { gzIn ->
                    RandomAccessFile(baseApk, "r").use { baseRaf ->
                        BufferedOutputStream(FileOutputStream(outputApk), IO_BUF_SIZE).use { out ->
                            while (true) {
                                val op = gzIn.read()
                                if (op == -1 || op == OP_EOF) break
                                when (op) {
                                    OP_COPY -> {
                                        val offset = gzIn.readLong()
                                        val length = gzIn.readInt()
                                        require(offset >= 0L && length > 0 && offset + length <= baseLen) {
                                            "Corrupted COPY range in patch ($offset+$length > $baseLen)."
                                        }
                                        baseRaf.seek(offset)
                                        var rem = length
                                        while (rem > 0) {
                                            val toRead = minOf(rem, buf.size)
                                            baseRaf.readFully(buf, 0, toRead)
                                            out.write(buf, 0, toRead)
                                            mdTarget.update(buf, 0, toRead)
                                            rem -= toRead
                                            written += toRead
                                        }
                                    }
                                    OP_LITERAL -> {
                                        val length = gzIn.readInt()
                                        require(length > 0 && written + length <= header.targetSize) {
                                            "Corrupted LITERAL length in patch ($length)."
                                        }
                                        var rem = length
                                        while (rem > 0) {
                                            val toRead = minOf(rem, buf.size)
                                            gzIn.readFully(buf, 0, toRead)
                                            out.write(buf, 0, toRead)
                                            mdTarget.update(buf, 0, toRead)
                                            rem -= toRead
                                            written += toRead
                                        }
                                    }
                                    else -> error("Unknown patch opcode: $op")
                                }
                                require(written <= header.targetSize) { "Patched output exceeded expected size." }
                                val now = System.currentTimeMillis()
                                if (now - lastEmitMs >= 100L) {
                                    lastEmitMs = now
                                    onProgress(written, header.targetSize)
                                }
                            }
                            out.flush()
                        }
                    }
                }
            }

            require(written == header.targetSize) {
                "Patched APK size mismatch: got $written, expected ${header.targetSize}."
            }
            val actualTargetSha = mdTarget.digest().joinToString("") { "%02x".format(it) }
            require(actualTargetSha.equals(header.targetSha256, ignoreCase = true)) {
                "Patched APK SHA-256 verification failed."
            }
            onProgress(written, header.targetSize)
            header
        } catch (t: Throwable) {
            runCatching { outputApk.delete() }
            throw t
        }
    }
}
