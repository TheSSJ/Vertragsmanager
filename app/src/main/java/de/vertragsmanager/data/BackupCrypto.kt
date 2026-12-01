package de.vertragsmanager.data

import com.google.crypto.tink.subtle.AesGcmHkdfStreaming
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

internal object BackupCrypto {
    private val magic = byteArrayOf(0x56, 0x4d, 0x42, 0x41, 0x4b, 0x01)
    private const val saltSize = 16

    fun encrypt(out: OutputStream, password: CharArray): OutputStream {
        val salt = ByteArray(saltSize).also(SecureRandom()::nextBytes)
        val header = magic + salt
        out.write(header)
        return cipher(password, salt).newEncryptingStream(out, header)
    }

    fun decrypt(input: InputStream, password: CharArray): InputStream {
        val header = ByteArray(magic.size + saltSize)
        DataInputStream(input).readFully(header)
        require(header.copyOfRange(0, magic.size).contentEquals(magic)) { "Unbekanntes Backup-Format." }
        return cipher(password, header.copyOfRange(magic.size, header.size)).newDecryptingStream(input, header)
    }

    private fun cipher(password: CharArray, salt: ByteArray): AesGcmHkdfStreaming {
        val spec = PBEKeySpec(password, salt, 600_000, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            AesGcmHkdfStreaming(key, "HmacSha256", 32, 64 * 1024, 0)
        } finally {
            key.fill(0)
        }
    }
}

fun backupPasswordStrong(password: String): Boolean {
    if (password.length !in 16..128 || password.toSet().size < 8) return false
    return password.length >= 22 || listOf(
        password.any(Char::isUpperCase), password.any(Char::isLowerCase),
        password.any(Char::isDigit), password.any { !it.isLetterOrDigit() }
    ).count { it } >= 3
}
