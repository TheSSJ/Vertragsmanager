package de.vertragsmanager.data

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class BackupCryptoTest {
    private val password = "Äpfel und Pfirsiche im Hochbeet!83".toCharArray()
    private val data = ByteArray(160_000) { (it * 31).toByte() }

    @Test fun streamsRoundTripAndUsesFreshSalt() {
        val first = encrypted()
        val second = encrypted()
        assertFalse(first.copyOfRange(6, 22).contentEquals(second.copyOfRange(6, 22)))
        assertArrayEquals(data, read(first))
        assertArrayEquals(data, read(second))
    }

    @Test fun rejectsWrongPasswordModifiedHeaderOrCiphertextAndTruncation() {
        val valid = encrypted()
        assertThrows(IOException::class.java) { read(valid, "wrong password".toCharArray()) }
        for (index in listOf(10, 70_000, valid.lastIndex)) {
            val tampered = valid.copyOf().apply { this[index] = (this[index].toInt() xor 1).toByte() }
            assertThrows(IOException::class.java) { read(tampered) }
        }
        assertThrows(IOException::class.java) { read(valid.copyOf(valid.size - 1)) }
        assertThrows(IOException::class.java) { read(valid.copyOf(64 * 1024 + 22)) }
        assertThrows(IOException::class.java) { read(valid + byteArrayOf(1)) }
    }

    @Test fun passwordStrengthRejectsShortOrRepetitiveInputs() {
        assertFalse(backupPasswordStrong("Abc123!"))
        assertFalse(backupPasswordStrong("aaaaaaaaaaaaaaaaaaaaaaa"))
        assertTrue(backupPasswordStrong(password.concatToString()))
    }

    private fun encrypted(): ByteArray = ByteArrayOutputStream().also { out ->
        BackupCrypto.encrypt(out, password).use { encrypted -> data.inputStream().copyTo(encrypted) }
    }.toByteArray()

    private fun read(bytes: ByteArray, key: CharArray = password): ByteArray =
        BackupCrypto.decrypt(bytes.inputStream(), key).use { it.readBytes() }
}
