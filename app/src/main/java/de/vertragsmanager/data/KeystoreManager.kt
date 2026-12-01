package de.vertragsmanager.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.crypto.tink.BinaryKeysetReader
import com.google.crypto.tink.BinaryKeysetWriter
import com.google.crypto.tink.CleartextKeysetHandle
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.streamingaead.StreamingAeadConfig
import java.io.ByteArrayOutputStream
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory

@Suppress("DEPRECATION")
class KeystoreManager(private val context: Context) {
    private val preferences by lazy {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build()
        if (!store.containsAlias(ALIAS)) {
            check(!context.getDatabasePath(VaultDatabase.FILE).exists()) { "Der Geräteschlüssel fehlt." }
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(spec)
            }.generateKey()
        }
        val key = store.getKey(ALIAS, null) as SecretKey
        val info = SecretKeyFactory.getInstance(key.algorithm, "AndroidKeyStore")
            .getKeySpec(key, KeyInfo::class.java) as KeyInfo
        check(info.isInsideSecureHardware && key.encoded == null) {
            "Dieses Gerät stellt keinen hardwaregeschützten AES-Schlüssel bereit."
        }
        val master = MasterKey.Builder(context, ALIAS).setKeyGenParameterSpec(spec).build()
        EncryptedSharedPreferences.create(context, "vault_keys", master,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
    }

    fun databasePassword(): ByteArray = secret("database") {
        check(!context.getDatabasePath(VaultDatabase.FILE).exists()) { "Der Datenbankschlüssel fehlt." }
        ByteArray(32).also(SecureRandom()::nextBytes)
    }.also { check(it.size == 32) }

    fun attachmentCipher(): StreamingAead {
        StreamingAeadConfig.register()
        val serialized = secret("attachments") {
            val dir = context.filesDir.resolve("attachments")
            check(dir.listFiles().isNullOrEmpty()) { "Der Dokumentenschlüssel fehlt." }
            val keyset = KeysetHandle.generateNew(KeyTemplates.get("AES256_GCM_HKDF_4KB"))
            ByteArrayOutputStream().use { out ->
                CleartextKeysetHandle.write(keyset, BinaryKeysetWriter.withOutputStream(out))
                out.toByteArray()
            }
        }
        return try {
            CleartextKeysetHandle.read(BinaryKeysetReader.withBytes(serialized))
                .getPrimitive(StreamingAead::class.java)
        } finally {
            serialized.fill(0)
        }
    }

    private fun secret(name: String, create: () -> ByteArray): ByteArray {
        preferences.getString(name, null)?.let { return Base64.getDecoder().decode(it) }
        val bytes = create()
        try {
            check(preferences.edit().putString(name, Base64.getEncoder().encodeToString(bytes)).commit())
            return bytes
        } catch (failure: Exception) {
            bytes.fill(0)
            throw failure
        }
    }

    private companion object { const val ALIAS = "vertragsmanager.hardware.master.v1" }
}
