package de.vertragsmanager.data

import android.content.Context
import android.content.ContextWrapper
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.StreamingAead
import de.vertragsmanager.domain.Contract
import de.vertragsmanager.domain.Profile
import de.vertragsmanager.platform.Letters
import de.vertragsmanager.platform.MemoryPdf
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import java.util.UUID
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.Assert.*
import org.junit.Test

class VaultDeviceTest {
    @Suppress("DEPRECATION")
    @Test fun encryptedVaultRoundTripsOnDeviceAndRejectsInvalidBackupsBeforeReplace() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "vault-test-${UUID.randomUUID()}").apply { check(mkdirs()) }
        val keys = KeystoreManager(context)
        val passphrase = "Ein starkes Testpasswort 2!".toCharArray()
        try {
            val source = directory.resolve("source.db")
            val target = directory.resolve("target.db")
            val cipher = keys.attachmentCipher()
            val originalStorage = storage(context, directory.resolve("source-files"), cipher)
            val restoredCipher = KeysetHandle.generateNew(KeyTemplates.get("AES256_GCM_HKDF_4KB"))
                .getPrimitive(StreamingAead::class.java)
            val restoredStorage = storage(context, directory.resolve("target-files"), restoredCipher)
            val contract = Contract(title = "Testvertrag", provider = "Beispiel GmbH",
                providerAddress = "Musterweg 1", notes = "Test-Notiz")
            val current = Contract(title = "Vorhandener Vertrag", provider = "Beispiel GmbH")
            val profile = Profile("Test Person", "Beispielstraße 2")
            val clearDocument = Letters.pdf(contract, profile)
            val attachmentId = UUID.randomUUID().toString()

            System.loadLibrary("sqlcipher")
            withDatabase(context, source, keys.databasePassword()) { db ->
                db.vault().put(ContractRow(contract.id, contract))
                db.vault().put(ProfileRow(profile = profile))
                val (fileId, _) = originalStorage.store(clearDocument.inputStream())
                db.vault().insert(Attachment(attachmentId, contract.id, fileId, "Test.pdf", "application/pdf"))
                assertFalse(directory.resolve("source-files/attachments/$fileId.vm").readBytes().contentEquals(clearDocument))

                val archive = ByteArrayOutputStream().also { BackupManager(db, originalStorage).export(it, passphrase) }.toByteArray()
                val newKey = ByteArray(32).also(SecureRandom()::nextBytes)
                withDatabase(context, target, newKey) { receiver ->
                    receiver.vault().put(ContractRow(current.id, current))
                    val backup = BackupManager(receiver, restoredStorage)
                    assertThrows(IOException::class.java) {
                        backup.restore(archive.copyOf(archive.size - 1).inputStream(), passphrase, RestoreMode.REPLACE)
                    }
                    assertEquals(listOf(current), receiver.vault().contracts().map { it.contract })
                    backup.restore(archive.inputStream(), passphrase, RestoreMode.MERGE)
                    assertEquals(setOf(current, contract), receiver.vault().contracts().map { it.contract }.toSet())
                    val restored = receiver.vault().attachments().single()
                    assertEquals(attachmentId, restored.id)
                    assertNotEquals(fileId, restored.fileId)
                    assertArrayEquals(clearDocument, restoredStorage.read(restored.fileId) { it.readBytes() })
                    val restoredPdf = restoredStorage.read(restored.fileId) { it.readBytes() }
                    MemoryPdf(context, restoredPdf).use { pdf ->
                        assertEquals(1, pdf.pageCount)
                        pdf.page(0).recycle()
                    }
                    assertEquals(profile, receiver.vault().profile()?.profile)
                    backup.restore(archive.inputStream(), passphrase, RestoreMode.REPLACE)
                    assertEquals(listOf(contract), receiver.vault().contracts().map { it.contract })
                }
            }
            val header = ByteArray(16)
            DataInputStream(source.inputStream()).use { it.readFully(header) }
            assertFalse(header.contentEquals("SQLite format 3\u0000".toByteArray()))
        } finally {
            passphrase.fill('\u0000')
            directory.deleteRecursively()
        }
    }

    private fun withDatabase(context: Context, file: File, password: ByteArray, block: (VaultDatabase) -> Unit) {
        val db = Room.databaseBuilder(context, VaultDatabase::class.java, file.absolutePath)
            .openHelperFactory(SupportOpenHelperFactory(password)).build()
        try {
            block(db)
        } finally {
            db.close()
        }
    }

    private fun storage(context: Context, directory: File, cipher: StreamingAead): EncryptedAttachmentStorage {
        check(directory.mkdirs())
        val isolated = object : ContextWrapper(context) { override fun getFilesDir() = directory }
        return EncryptedAttachmentStorage(isolated, cipher)
    }
}
