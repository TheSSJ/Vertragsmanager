package de.vertragsmanager.data

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONObject

enum class RestoreMode(val label: String) {
    MERGE("Zusammenführen"), REPLACE("Alles ersetzen")
}

class BackupManager(private val database: VaultDatabase, private val storage: EncryptedAttachmentStorage) {
    private val dao = database.vault()

    fun export(output: OutputStream, password: CharArray) {
        require(backupPasswordStrong(password.concatToString()))
        val contracts = dao.contracts().map { it.contract }
        val attachments = dao.attachments()
        val content = BackupContent(contracts, attachments.map {
            BackupDocument(it.id, it.contractId, it.name, it.mime)
        }, dao.profile()?.profile ?: ProfileDefault)
        require(contracts.size <= MAX_ENTRIES && attachments.size <= MAX_ENTRIES)
        val checksums = JSONObject()
        var remaining = MAX_ARCHIVE_DATA
        ZipOutputStream(BackupCrypto.encrypt(output, password)).use { zip ->
            fun entry(name: String, input: InputStream, limit: Long) {
                val digest = MessageDigest.getInstance("SHA-256")
                zip.putNextEntry(ZipEntry(name))
                remaining -= copyBounded(input, DigestOutputStream(zip, digest), minOf(limit, remaining))
                zip.closeEntry()
                checksums.put(name, digest.digest().hex())
            }
            val records = BackupJson.encode(content).toString().toByteArray()
            try {
                entry(RECORDS, records.inputStream(), MAX_RECORD_BYTES)
            } finally {
                records.fill(0)
            }
            for (attachment in attachments) {
                storage.read(attachment.fileId) { entry("documents/${attachment.id}", it, MAX_DOCUMENT_BYTES) }
            }
            val manifest = JSONObject().put("schemaVersion", SCHEMA).put("createdAt", Instant.now().toString())
                .put("sha256", checksums)
            zip.putNextEntry(ZipEntry(MANIFEST))
            zip.write(manifest.toString().toByteArray())
            zip.closeEntry()
        }
    }

    fun restore(input: InputStream, password: CharArray, mode: RestoreMode) {
        val staged = linkedMapOf<String, String>()
        val checksums = linkedMapOf<String, String>()
        var content: BackupContent? = null
        var manifest: JSONObject? = null
        var remaining = MAX_ARCHIVE_DATA
        try {
            BackupCrypto.decrypt(input, password).use { decrypted ->
                ZipInputStream(decrypted).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val name = entry.name
                        require(!entry.isDirectory && manifest == null && name !in checksums)
                        when {
                            name == RECORDS && checksums.isEmpty() -> {
                                val limited = LimitedInput(zip, minOf(MAX_RECORD_BYTES, remaining))
                                val (json, hash) = readJson(limited, MAX_RECORD_BYTES)
                                remaining -= limited.readBytes
                                checksums[name] = hash
                                content = BackupJson.decode(json)
                            }
                            name == MANIFEST && content != null -> manifest = readJson(zip, MAX_MANIFEST_BYTES).first
                            name.startsWith("documents/") && content != null -> {
                                require(staged.size < MAX_ENTRIES)
                                val id = canonicalId(name.removePrefix("documents/"))
                                val limited = LimitedInput(zip, minOf(remaining, MAX_DOCUMENT_BYTES))
                                val (fileId, hash) = storage.store(limited)
                                staged[id] = fileId
                                checksums[name] = hash
                                remaining -= limited.readBytes
                            }
                            else -> error("Unbekannter Eintrag im Backup.")
                        }
                        zip.closeEntry()
                    }
                    // ZIP iteration can stop at the central directory before the final GCM segment.
                    val discard = object : OutputStream() { override fun write(b: Int) = Unit
                        override fun write(b: ByteArray, off: Int, len: Int) = Unit }
                    copyBounded(decrypted, discard, MAX_MANIFEST_BYTES * 2)
                }
            }
            val records = checkNotNull(content)
            val metadata = checkNotNull(manifest)
            require(metadata.getInt("schemaVersion") == SCHEMA) { "Backup-Schema wird nicht unterstützt." }
            Instant.parse(metadata.getString("createdAt"))
            val hashes = metadata.getJSONObject("sha256")
            require(hashes.length() == checksums.size && checksums.all { (name, hash) -> hashes.getString(name) == hash })
            require(records.attachments.mapTo(hashSetOf()) { it.id } == staged.keys)
            database.runInTransaction {
                val existing = dao.contracts().mapTo(hashSetOf()) { it.uuid }
                if (mode == RestoreMode.REPLACE) {
                    dao.clearContracts()
                    existing.clear()
                }
                val imported = records.contracts.filter { it.id !in existing }
                val importedIds = imported.mapTo(hashSetOf()) { it.id }
                imported.forEach { dao.put(ContractRow(it.id, it)) }
                records.attachments.filter { it.contractId in importedIds }.forEach {
                    dao.insert(Attachment(it.id, it.contractId, staged.getValue(it.id), it.name, it.mime))
                }
                if (mode == RestoreMode.REPLACE || dao.profile()?.profile in listOf(null, ProfileDefault)) {
                    dao.put(ProfileRow(profile = records.profile))
                }
            }
        } finally {
            runCatching { storage.removeOrphans(dao.attachments().mapTo(hashSetOf()) { it.fileId }) }
        }
    }

    private fun readJson(input: InputStream, limit: Long): Pair<JSONObject, String> {
        val out = ByteArrayOutputStream()
        copyBounded(input, out, limit)
        val bytes = out.toByteArray()
        return try {
            JSONObject(bytes.toString(Charsets.UTF_8)) to MessageDigest.getInstance("SHA-256").digest(bytes).hex()
        } finally {
            bytes.fill(0)
        }
    }

    private class LimitedInput(private val input: InputStream, private val limit: Long) : InputStream() {
        var readBytes = 0L
            private set
        override fun read(): Int = input.read().also { if (it >= 0) count(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int =
            input.read(b, off, len).also { if (it > 0) count(it) }
        private fun count(size: Int) {
            readBytes += size
            require(readBytes <= limit) { "Das Backup ist zu groß." }
        }
    }

    private companion object {
        const val SCHEMA = 1
        const val RECORDS = "records.json"
        const val MANIFEST = "manifest.json"
        const val MAX_RECORD_BYTES = 16L * 1024 * 1024
        const val MAX_MANIFEST_BYTES = 2L * 1024 * 1024
        const val MAX_ARCHIVE_DATA = 1024L * 1024 * 1024
        val ProfileDefault = de.vertragsmanager.domain.Profile()
    }
}
