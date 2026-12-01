package de.vertragsmanager.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import de.vertragsmanager.VaultViewModel
import de.vertragsmanager.data.Attachment
import de.vertragsmanager.domain.*
import de.vertragsmanager.platform.Letters
import de.vertragsmanager.platform.MemoryPdf
import de.vertragsmanager.platform.documentBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
internal fun ContractDetails(contract: Contract, profile: Profile, files: List<Attachment>, model: VaultViewModel,
    foreground: Boolean, pickDocument: () -> Unit, edit: () -> Unit, deleted: () -> Unit) {
    val context = LocalContext.current
    val today = LocalDate.now()
    val deadline = ContractMath.deadline(contract, today)
    var selected by remember { mutableStateOf<Attachment?>(null) }
    var deleteFile by remember { mutableStateOf<Attachment?>(null) }
    var scanner by remember { mutableStateOf(false) }
    var deleteContact by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scanner = true else error = "Für den Scan benötigt die App Kamerazugriff."
    }
    LaunchedEffect(foreground) { if (!foreground) { selected = null; scanner = false } }
    ScreenColumn {
        Section(contract.title) {
            Text(contract.provider, style = MaterialTheme.typography.titleMedium)
            Text("${contract.category.glyph} ${contract.category.label} · ${contract.status.label}")
            if (deadline != null) {
                DeadlineBadge(deadline)
                Text("Vertragsende bei fristgerechter Kündigung · ${deadline.termination.display()}")
            }
            OutlinedButton(onClick = edit, enabled = !model.busy) { Text("Bearbeiten") }
        }
        Section("Vertragsdaten") {
            if (contract.providerAddress.isNotBlank()) Text(contract.providerAddress)
            if (contract.customerNumber.isNotBlank()) Text("Kundennummer · ${contract.customerNumber}")
            if (contract.contractNumber.isNotBlank()) Text("Vertragsnummer · ${contract.contractNumber}")
            if (contract.plan.isNotBlank()) Text("Tarif · ${contract.plan}")
            Text("${money(contract.amountCents.toBigDecimal())} · ${contract.interval.label}")
            if (contract.paymentMethod.isNotBlank()) Text("Zahlungsart · ${contract.paymentMethod}")
            Text("Beginn · ${contract.start.display()}")
            contract.nextDebit?.let { Text("Nächste Abbuchung · ${it.display()}") }
            Text("Mindestlaufzeit · ${contract.minimumMonths} Monate")
            Text("Verlängerung · ${if (contract.renewalMonths == 0) "keine" else "${contract.renewalMonths} Monate"}")
            Text("Kündigungsfrist · ${contract.noticeValue} ${contract.noticeUnit.label}")
            contract.cancellation?.let { Text("Kündigungsdatum · ${it.display()}") }
        }
        if (contract.notes.isNotBlank()) Section("Notizen") { Text(contract.notes) }
        Section("Dokumente") {
            if (files.isEmpty()) Text("Keine Dokumente hinterlegt.")
            files.forEach { attachment ->
                Row(Modifier.fillMaxWidth()) {
                    TextButton(onClick = { selected = attachment }, modifier = Modifier.weight(1f)) {
                        Text(attachment.name)
                    }
                    TextButton(onClick = { deleteFile = attachment }, enabled = !model.busy) { Text("Löschen") }
                }
            }
            OutlinedButton(onClick = pickDocument, enabled = !model.busy) {
                Text("PDF oder Bild importieren")
            }
            OutlinedButton(onClick = {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
                    scanner = true
                else permission.launch(Manifest.permission.CAMERA)
            }, enabled = !model.busy) { Text("Dokument scannen") }
        }
        Section("Kündigungsschreiben") {
            val ready = profile.name.isNotBlank() && profile.address.isNotBlank() && contract.providerAddress.isNotBlank()
            if (!ready) Text("Ergänze deine Stammdaten in den Einstellungen und die Anschrift des Anbieters im Vertrag.")
            OutlinedButton(onClick = {
                runCatching { Letters.share(context, Letters.pdf(contract, profile)) }
                    .onFailure { error = "Das Kündigungsschreiben konnte nicht geteilt werden." }
            }, enabled = ready) { Text("PDF teilen") }
            OutlinedButton(onClick = {
                runCatching { Letters.print(context, Letters.pdf(contract, profile)) }
                    .onFailure { error = "Das Kündigungsschreiben konnte nicht gedruckt werden." }
            }, enabled = ready) { Text("Drucken") }
        }
        TextButton(onClick = { deleteContact = true }, enabled = !model.busy,
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Vertrag löschen") }
    }
    if (foreground) {
        selected?.let { attachment -> DocumentPreview(attachment, model) { selected = null } }
        if (scanner) CameraScanner(close = { scanner = false }) { bytes ->
            scanner = false
            model.scan(contract.id, bytes)
        }
    }
    if (deleteContact) Confirm("Vertrag löschen?", "Der Vertrag und seine Dokumente werden gelöscht.",
        close = { deleteContact = false }) { deleteContact = false; model.delete(contract, deleted) }
    deleteFile?.let { attachment ->
        Confirm("Dokument löschen?", attachment.name, close = { deleteFile = null }) {
            deleteFile = null
            model.delete(attachment)
        }
    }
    error?.let { message ->
        AlertDialog(onDismissRequest = { error = null }, title = { Text("Dokument") }, text = { Text(message) },
            confirmButton = { TextButton(onClick = { error = null }) { Text("Schließen") } })
    }
}

@Composable
internal fun Confirm(title: String, message: String, close: () -> Unit, label: String = "Löschen", confirm: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = { Text(message) },
        confirmButton = { Button(onClick = confirm) { Text(label) } },
        dismissButton = { TextButton(onClick = close) { Text("Abbrechen") } })
}

@Composable
private fun DocumentPreview(attachment: Attachment, model: VaultViewModel, close: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var page by remember { mutableIntStateOf(0) }
    var pages by remember { mutableIntStateOf(1) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(attachment.id, page) {
        bitmap = null
        failed = false
        var plaintext: ByteArray? = null
        var rendered: Bitmap? = null
        try {
            var count = 1
            val bytes = withContext(NonCancellable) { model.document(attachment).also { plaintext = it } }
            ensureActive()
            withContext(Dispatchers.IO) {
                if (attachment.mime == "application/pdf") {
                    MemoryPdf(context, bytes).use {
                        count = it.pageCount
                        rendered = it.page(page)
                    }
                } else rendered = documentBitmap(bytes)
                bytes.fill(0)
                plaintext = null
            }
            pages = count
            bitmap = rendered
            awaitCancellation()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            plaintext?.fill(0)
            rendered?.let { if (it.isMutable) it.eraseColor(android.graphics.Color.TRANSPARENT) }
        }
    }

    AlertDialog(onDismissRequest = close, title = { Text(attachment.name) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val visual = bitmap
            if (visual != null) Image(visual.asImageBitmap(), contentDescription = "Dokument, Seite ${page + 1}",
                modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp))
            else if (failed) Text("Das Dokument kann nicht angezeigt werden.")
            else CircularProgressIndicator()
            if (pages > 1) {
                Text("Seite ${page + 1} von $pages")
                Row {
                    TextButton(enabled = page > 0, onClick = { page-- }) { Text("Zurück") }
                    TextButton(enabled = page + 1 < pages, onClick = { page++ }) { Text("Weiter") }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = close) { Text("Schließen") } })
}
