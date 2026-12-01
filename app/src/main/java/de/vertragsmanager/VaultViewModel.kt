package de.vertragsmanager

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.vertragsmanager.data.Attachment
import de.vertragsmanager.data.RestoreMode
import de.vertragsmanager.data.VaultSnapshot
import de.vertragsmanager.domain.Contract
import de.vertragsmanager.domain.Profile
import de.vertragsmanager.platform.GitHubUpdates
import de.vertragsmanager.platform.Reminders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class VaultViewModel(app: Application) : AndroidViewModel(app) {
    private val application = app as VaultApplication
    private val vault = application.vault
    private val settings = app.getSharedPreferences("security", 0)

    var snapshot by mutableStateOf<VaultSnapshot?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var lockEnabled by mutableStateOf(settings.getBoolean("lock", false))
        private set
    var timeoutSeconds by mutableStateOf(settings.getInt("timeout", 30))
        private set

    val installedVersion = app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()
    var automaticUpdates by mutableStateOf(settings.getBoolean("automatic_updates", true))
        private set
    var checkingUpdates by mutableStateOf(false)
        private set
    var updateStatus by mutableStateOf<String?>(null)
        private set
    var offeredUpdate by mutableStateOf<String?>(null)
        private set
    private var startupCheckStarted = false

    fun security(enabled: Boolean, timeout: Int) {
        if (!settings.edit().putBoolean("lock", enabled).putInt("timeout", timeout).commit()) {
            error = "Die Sicherheitseinstellung konnte nicht gespeichert werden."
            return
        }
        lockEnabled = enabled
        timeoutSeconds = timeout
    }

    fun clearError() { error = null }
    fun start() {
        if (snapshot == null) task("Tresor konnte nicht geöffnet werden.", clean = true) {}
        if (automaticUpdates && !startupCheckStarted) checkUpdates(manual = false)
    }
    fun reschedule() { snapshot?.let { Reminders.schedule(application, it.contracts) } }

    fun configureAutomaticUpdates(enabled: Boolean) {
        settings.edit().putBoolean("automatic_updates", enabled).apply()
        automaticUpdates = enabled
        if (enabled && !startupCheckStarted) checkUpdates(manual = false)
        if (!enabled) offeredUpdate = null
    }

    fun checkUpdates(manual: Boolean = true) {
        if (checkingUpdates) return
        startupCheckStarted = true
        checkingUpdates = true
        updateStatus = null
        viewModelScope.launch {
            try {
                val tag = withContext(Dispatchers.IO) { GitHubUpdates.newerRelease(installedVersion) }
                if (manual || automaticUpdates) {
                    offeredUpdate = tag
                    updateStatus = tag?.let { "Version $it ist verfügbar." } ?: "Kein neueres Update verfügbar."
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (manual || automaticUpdates) updateStatus = "Update-Prüfung fehlgeschlagen. Prüfe die Verbindung zu GitHub."
            } finally {
                checkingUpdates = false
            }
        }
    }

    fun dismissUpdate() { offeredUpdate = null }

    fun save(contract: Contract, done: () -> Unit) = task("Vertrag konnte nicht gespeichert werden.", done = done) {
        vault.save(contract)
    }

    fun save(profile: Profile, done: () -> Unit) = task("Stammdaten konnten nicht gespeichert werden.", done = done) {
        vault.save(profile)
    }

    fun delete(contract: Contract, done: () -> Unit) = task("Vertrag konnte nicht gelöscht werden.", done = done) {
        vault.removeContract(contract.id)
    }

    fun delete(attachment: Attachment) = task("Dokument konnte nicht gelöscht werden.") {
        vault.removeAttachment(attachment)
    }

    fun importDocument(id: String, uri: Uri) = task("Dokument konnte nicht importiert werden.") {
        vault.importDocument(id, uri)
    }

    fun scan(id: String, bytes: ByteArray) {
        if (busy) { bytes.fill(0); return }
        task("Scan konnte nicht gespeichert werden.") {
            try { vault.scan(id, bytes) } finally { bytes.fill(0) }
        }
    }

    suspend fun document(attachment: Attachment): ByteArray = vault.document(attachment)

    fun backup(uri: Uri, password: CharArray, mode: RestoreMode?, done: () -> Unit) {
        if (busy) { password.fill('\u0000'); return }
        val failure = if (mode == null) "Backup konnte nicht erstellt werden."
            else "Backup konnte nicht geprüft oder wiederhergestellt werden. Prüfe Datei und Passwort."
        task(failure, done = done) {
            try {
                if (mode == null) vault.export(uri, password) else vault.restore(uri, password, mode)
            } finally {
                password.fill('\u0000')
            }
        }
    }

    private fun task(message: String, clean: Boolean = false, done: () -> Unit = {}, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        viewModelScope.launch {
            try {
                action()
                snapshot = vault.snapshot(clean)
                reschedule()
                done()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = if (clean && failure is IllegalStateException) failure.message ?: message else message
            } catch (_: UnsatisfiedLinkError) {
                error = "Die SQLCipher-Bibliothek konnte auf diesem Gerät nicht geladen werden."
            } finally {
                busy = false
            }
        }
    }
}
