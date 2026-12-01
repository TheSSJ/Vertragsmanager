package de.vertragsmanager.ui

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import de.vertragsmanager.VaultViewModel
import de.vertragsmanager.data.RestoreMode
import de.vertragsmanager.data.backupPasswordStrong
import de.vertragsmanager.domain.Profile
import java.time.LocalDate

private class LocalOpenDocument : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

private class LocalBackupDocument : ActivityResultContracts.CreateDocument("application/octet-stream") {
    override fun createIntent(context: Context, input: String): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

private enum class BackupAction { EXPORT, IMPORT }

@Composable
internal fun SettingsScreen(model: VaultViewModel, profile: Profile, configureLock: (Boolean, Int) -> Unit,
    canLock: Boolean, documents: DocumentRequests) {
    val context = LocalContext.current
    var name by remember(profile) { mutableStateOf(profile.name) }
    var address by remember(profile) { mutableStateOf(profile.address) }
    var action by remember { mutableStateOf<BackupAction?>(null) }
    var success by remember { mutableStateOf<String?>(null) }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val source = documents.restoreSource
    LaunchedEffect(source) { if (source != null) action = BackupAction.IMPORT }
    ScreenColumn {
        Section("App-Updates") {
            Text("Installierte Version ${model.installedVersion}")
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Beim Start automatisch prüfen", Modifier.weight(1f))
                Switch(checked = model.automaticUpdates, onCheckedChange = model::configureAutomaticUpdates)
            }
            OutlinedButton(onClick = { model.checkUpdates() }, enabled = !model.checkingUpdates) {
                Text(if (model.checkingUpdates) "Prüfe GitHub …" else "Jetzt auf Updates prüfen")
            }
            model.updateStatus?.let { Text(it) }
        }
        Section("Sicherheit") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("App-Sperre", Modifier.weight(1f))
                Switch(checked = model.lockEnabled, onCheckedChange = { configureLock(it, model.timeoutSeconds) },
                    enabled = canLock && !model.busy)
            }
            if (!canLock) Text("Richte in Android eine Gerätesperre ein, um die App-Sperre zu verwenden.")
            if (model.lockEnabled) {
                Choice("Erneut sperren nach", model.timeoutSeconds, listOf(0, 15, 30, 60, 300),
                    { if (it == 0) "Sofort" else "$it Sekunden" }) { configureLock(true, it) }
            }
        }
        Section("Backup und Gerätewechsel") {
            Text("Das Backup enthält Verträge, Dokumente und Stammdaten. Für die Wiederherstellung brauchst du das Backup-Passwort.")
            OutlinedButton(onClick = { action = BackupAction.EXPORT }, enabled = !model.busy) { Text("Backup erstellen") }
            OutlinedButton(onClick = documents.pickBackup,
                enabled = !model.busy) { Text("Backup wiederherstellen") }
        }
        Section("Erinnerungen") {
            Text("30, 14 und 7 Tage vor der Kündigungsfrist. Die Meldung enthält keine Vertragsdaten.")
            if (Build.VERSION.SDK_INT >= 33) {
                OutlinedButton(onClick = {
                    if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    } else notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }) { Text("Benachrichtigungen verwalten") }
            }
            if (Build.VERSION.SDK_INT >= 31) {
                val alarms = context.getSystemService(AlarmManager::class.java)
                Text(if (alarms.canScheduleExactAlarms()) "Exakte Erinnerungen sind verfügbar."
                    else "Android kann Erinnerungen ohne Systemfreigabe verzögert zustellen.")
                OutlinedButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:${context.packageName}")))
                }) { Text("Exakte Erinnerungen verwalten") }
            }
        }
        Section("Eigene Stammdaten") {
            Field("Name", name) { name = it }
            Field("Anschrift", address, multiline = true) { address = it }
            Button(enabled = !model.busy && Profile(name.trim(), address.trim()) != profile, onClick = {
                model.save(Profile(name.trim(), address.trim())) { success = "Stammdaten gespeichert." }
            }) { Text("Stammdaten speichern") }
        }
    }
    action?.let { current ->
        BackupDialog(current == BackupAction.EXPORT, close = { action = null; documents.clearSource() }) { password, mode ->
            action = null
            if (current == BackupAction.EXPORT) {
                documents.export(password)
            } else {
                documents.clearSource()
                if (source != null) model.backup(source, password, mode) { success = "Backup wiederhergestellt." }
                else password.fill('\u0000')
            }
        }
    }
    success?.let { message ->
        AlertDialog(onDismissRequest = { success = null }, text = { Text(message) },
            confirmButton = { TextButton(onClick = { success = null }) { Text("OK") } })
    }
    if (documents.exported) AlertDialog(onDismissRequest = documents.clearExported, text = { Text("Backup erstellt.") },
        confirmButton = { TextButton(onClick = documents.clearExported) { Text("OK") } })
}

internal class DocumentRequests(
    val pickAttachment: (String) -> Unit,
    val pickBackup: () -> Unit,
    val export: (CharArray) -> Unit,
    val restoreSource: Uri?,
    val clearSource: () -> Unit,
    val exported: Boolean,
    val clearExported: () -> Unit
)

@Composable
internal fun rememberDocumentRequests(model: VaultViewModel, active: Boolean): DocumentRequests {
    var pendingExport by remember { mutableStateOf<CharArray?>(null) }
    var target by remember { mutableStateOf<Uri?>(null) }
    var source by remember { mutableStateOf<Uri?>(null) }
    var exported by remember { mutableStateOf(false) }
    var requestedContract by remember { mutableStateOf<String?>(null) }
    var attachment by remember { mutableStateOf<Pair<String, Uri>?>(null) }
    val save = rememberLauncherForActivityResult(LocalBackupDocument()) { uri ->
        if (uri == null) {
            pendingExport?.fill('\u0000')
            pendingExport = null
        }
        target = uri
    }
    val open = rememberLauncherForActivityResult(LocalOpenDocument()) { source = it }
    val openAttachment = rememberLauncherForActivityResult(LocalOpenDocument()) { uri ->
        attachment = requestedContract?.let { id -> uri?.let { id to it } }
        requestedContract = null
    }
    DisposableEffect(Unit) { onDispose { pendingExport?.fill('\u0000') } }
    LaunchedEffect(active, target, attachment, model.busy) {
        if (!active || model.busy) return@LaunchedEffect
        val uri = target
        val password = pendingExport
        if (uri != null && password != null) {
            target = null
            pendingExport = null
            model.backup(uri, password, null) { exported = true }
        } else attachment?.let { (id, document) ->
            attachment = null
            model.importDocument(id, document)
        }
    }
    return DocumentRequests(
        pickAttachment = { id ->
            requestedContract = id
            openAttachment.launch(de.vertragsmanager.data.DOCUMENT_TYPES.toTypedArray())
        },
        pickBackup = { open.launch(arrayOf("*/*")) },
        export = { password ->
            pendingExport?.fill('\u0000')
            pendingExport = password
            save.launch("vertragsmanager_backup_${LocalDate.now()}.vmbak")
        },
        restoreSource = source, clearSource = { source = null },
        exported = exported, clearExported = { exported = false }
    )
}

@Composable
internal fun BackupDialog(export: Boolean, close: () -> Unit, submit: (CharArray, RestoreMode) -> Unit) {
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(RestoreMode.MERGE) }
    var confirmReplace by remember { mutableStateOf(false) }
    val strong = backupPasswordStrong(password)
    val valid = if (export) strong && password == confirmation else password.isNotEmpty()
    val send: () -> Unit = {
        val chars = password.toCharArray()
        password = ""
        confirmation = ""
        submit(chars, mode)
    }
    if (confirmReplace) {
        Confirm("Bestehende Daten ersetzen?",
            "Ein erfolgreich geprüftes Backup ersetzt alle Verträge, Dokumente und Stammdaten auf diesem Gerät.",
            close = { confirmReplace = false }, label = "Ersetzen", confirm = send)
        return
    }
    AlertDialog(onDismissRequest = close, title = { Text(if (export) "Backup erstellen" else "Backup wiederherstellen") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PasswordField("Backup-Passwort", password) { password = it }
                if (export) {
                    Text(if (strong) "Passwortstärke: stark" else
                        "Passwortstärke: zu schwach. Verwende eine lange Passphrase oder mindestens 16 Zeichen mit gemischten Zeichentypen.")
                    PasswordField("Passwort wiederholen", confirmation) { confirmation = it }
                } else {
                    Choice("Wiederherstellung", mode, RestoreMode.entries, { it.label }) { mode = it }
                    if (mode == RestoreMode.MERGE) Text("Verträge mit derselben ID bleiben lokal erhalten.")
                }
            }
        }, confirmButton = {
            Button(enabled = valid, onClick = {
                if (!export && mode == RestoreMode.REPLACE) confirmReplace = true else send()
            }) { Text(if (export) "Speicherort auswählen" else "Wiederherstellen") }
        }, dismissButton = { TextButton(onClick = close) { Text("Abbrechen") } })
}

@Composable
private fun PasswordField(label: String, password: String, set: (String) -> Unit) {
    OutlinedTextField(password, { set(it.take(128)) }, Modifier.fillMaxWidth(), label = { Text(label) },
        singleLine = true, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
}
