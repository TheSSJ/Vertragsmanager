package de.vertragsmanager.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import de.vertragsmanager.domain.Contract
import de.vertragsmanager.domain.Profile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.UUID

data class VaultSnapshot(
    val contracts: List<Contract> = emptyList(),
    val attachments: List<Attachment> = emptyList(),
    val profile: Profile = Profile()
)

class VaultRepository(private val context: Context) {
    private val operations = Mutex()
    private val keys = KeystoreManager(context)
    private val database by lazy { VaultDatabase.open(context, keys.databasePassword()) }
    private val dao get() = database.vault()
    private val storage by lazy { EncryptedAttachmentStorage(context, keys.attachmentCipher()) }
    private val backup by lazy { BackupManager(database, storage) }

    suspend fun snapshot(clean: Boolean = false): VaultSnapshot = io {
        val attachments = dao.attachments()
        if (clean) storage.removeOrphans(attachments.mapTo(hashSetOf()) { it.fileId })
        VaultSnapshot(dao.contracts().map { it.contract }, attachments, dao.profile()?.profile ?: Profile())
    }

    suspend fun save(contract: Contract) = io {
        validate(contract)
        dao.put(ContractRow(contract.id, contract))
    }

    suspend fun save(profile: Profile) = io {
        validate(profile)
        dao.put(ProfileRow(profile = profile))
    }

    suspend fun removeContract(id: String) = io {
        val attachments = dao.attachments().filter { it.contractId == id }
        dao.removeContract(id)
        attachments.forEach { storage.remove(it.fileId) }
    }

    suspend fun removeAttachment(attachment: Attachment) = io {
        dao.removeAttachment(attachment.id)
        storage.remove(attachment.fileId)
    }

    suspend fun importDocument(id: String, uri: Uri) = io {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri)
        require(mime in DOCUMENT_TYPES) { "Unterstützt werden PDF, JPEG, PNG und WebP." }
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }?.take(255)?.takeIf(String::isNotBlank) ?: "Dokument"
        checkNotNull(resolver.openInputStream(uri)).use { attach(id, name, checkNotNull(mime), it) }
    }

    suspend fun scan(id: String, bytes: ByteArray) = io {
        bytes.inputStream().use { attach(id, "Scan.jpg", "image/jpeg", it) }
    }

    suspend fun document(attachment: Attachment): ByteArray = io {
        storage.read(attachment.fileId) { input ->
            val out = ByteArrayOutputStream()
            copyBounded(input, out, MAX_DOCUMENT_BYTES)
            out.toByteArray()
        }
    }

    suspend fun export(uri: Uri, password: CharArray) = io {
        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { backup.export(it, password) }
    }

    suspend fun restore(uri: Uri, password: CharArray, mode: RestoreMode) = io {
        checkNotNull(context.contentResolver.openInputStream(uri)).use { backup.restore(it, password, mode) }
    }

    private fun attach(id: String, name: String, mime: String, stream: InputStream) {
        val (fileId, _) = storage.store(stream)
        try {
            dao.insert(Attachment(UUID.randomUUID().toString(), id, fileId, name, mime))
        } catch (failure: Exception) {
            storage.remove(fileId)
            throw failure
        }
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) {
        operations.withLock { block() }
    }
}
