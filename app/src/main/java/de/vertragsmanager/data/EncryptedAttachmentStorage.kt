package de.vertragsmanager.data

import android.content.Context
import com.google.crypto.tink.StreamingAead
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.UUID

const val MAX_DOCUMENT_BYTES = 24L * 1024 * 1024
val DOCUMENT_TYPES = setOf("application/pdf", "image/jpeg", "image/png", "image/webp")

class EncryptedAttachmentStorage(context: Context, private val cipher: StreamingAead) {
    private val directory = context.filesDir.resolve("attachments").apply { check(isDirectory || mkdirs()) }

    fun store(input: InputStream): Pair<String, String> {
        val id = UUID.randomUUID().toString()
        val target = file(id)
        val digest = MessageDigest.getInstance("SHA-256")
        try {
            target.outputStream().use { raw ->
                cipher.newEncryptingStream(raw, id.toByteArray()).use { encrypted ->
                    check(copyBounded(DigestInputStream(input, digest), encrypted, MAX_DOCUMENT_BYTES) > 0)
                }
            }
            RandomAccessFile(target, "rw").use { it.fd.sync() }
            return id to digest.digest().hex()
        } catch (failure: Exception) {
            target.delete()
            throw failure
        }
    }

    fun <T> read(id: String, block: (InputStream) -> T): T = file(id).inputStream().use { input ->
        cipher.newDecryptingStream(input, id.toByteArray()).use(block)
    }

    fun remove(id: String) { file(id).delete() }

    fun removeOrphans(used: Set<String>) {
        directory.listFiles()?.filter { it.isFile && it.name.removeSuffix(".vm") !in used }?.forEach(File::delete)
    }

    private fun file(id: String): File {
        require(UUID.fromString(id).toString() == id)
        return directory.resolve("$id.vm")
    }
}

internal fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }

internal fun copyBounded(input: InputStream, output: OutputStream, limit: Long): Long {
    val buffer = ByteArray(32 * 1024)
    var total = 0L
    try {
        while (true) {
            val size = input.read(buffer)
            if (size < 0) return total
            total += size
            require(total <= limit) { "Eine Datei überschreitet die zulässige Größe." }
            output.write(buffer, 0, size)
        }
    } finally {
        buffer.fill(0)
    }
}
