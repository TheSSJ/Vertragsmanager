package de.vertragsmanager.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import de.vertragsmanager.VaultViewModel
import de.vertragsmanager.domain.Contract
import de.vertragsmanager.platform.GitHubUpdates

private enum class Tab(val title: String, val icon: ImageVector) {
    HOME("Übersicht", Icons.Default.Home), CONTRACTS("Verträge", Icons.AutoMirrored.Filled.List),
    DEADLINES("Fristen", Icons.Default.DateRange), SETTINGS("Einstellungen", Icons.Default.Settings)
}
private val dayColors = lightColorScheme(primary = Color(0xff236457), onPrimary = Color.White,
    primaryContainer = Color(0xffb6eddb), onPrimaryContainer = Color(0xff002019),
    secondary = Color(0xff47645b), secondaryContainer = Color(0xffcde9df),
    background = Color(0xfff7faf7), surface = Color(0xfff7faf7))
private val nightColors = darkColorScheme(primary = Color(0xff9ad0bf),
    primaryContainer = Color(0xff174d42), onPrimaryContainer = Color(0xffbbefdf))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultScreen(model: VaultViewModel, foreground: Boolean, locked: Boolean, unlock: () -> Unit,
    configureLock: (Boolean, Int) -> Unit, canLock: Boolean) {
    var tab by remember { mutableStateOf(Tab.HOME) }
    var selected by remember { mutableStateOf<String?>(null) }
    var edit by remember { mutableStateOf<Contract?>(null) }
    val documents = rememberDocumentRequests(model, foreground && !locked)
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) nightColors else dayColors) {
        if (locked) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Home, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(12.dp))
                    Text("Vertragsmanager", style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(20.dp))
                    Button(onClick = unlock, enabled = canLock) { Text("Entsperren") }
                    if (!canLock) Text("Fingerabdruck oder Gerätesperre ist derzeit nicht verfügbar.")
                }
            }
            return@MaterialTheme
        }

        val snapshot = model.snapshot
        val contract = snapshot?.contracts?.firstOrNull { it.id == selected }
        val back: () -> Unit = { if (edit != null) edit = null else selected = null }
        val open: (Contract) -> Unit = { selected = it.id }
        BackHandler(edit != null || selected != null) { back() }
        Scaffold(
            topBar = {
                TopAppBar(title = {
                    Text(when {
                        edit != null && contract == null -> "Neuer Vertrag"
                        edit != null -> "Vertrag bearbeiten"
                        contract != null -> "Vertragsdetails"
                        else -> tab.title
                    })
                }, navigationIcon = {
                    if (edit != null || contract != null) IconButton(onClick = back) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Zurück")
                    }
                })
            },
            bottomBar = {
                if (edit == null && contract == null) NavigationBar {
                    Tab.entries.forEach { item ->
                        NavigationBarItem(selected = item == tab, onClick = { tab = item },
                            icon = { Icon(item.icon, null) }, label = { Text(item.title, maxLines = 1) })
                    }
                }
            },
            floatingActionButton = {
                if (snapshot != null && edit == null && contract == null && (tab == Tab.HOME || tab == Tab.CONTRACTS)) {
                    FloatingActionButton(onClick = { edit = Contract() }) { Icon(Icons.Default.Add, "Vertrag anlegen") }
                }
            },
            containerColor = MaterialTheme.colorScheme.background
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize()) {
                when {
                    snapshot == null -> Column(Modifier.align(Alignment.Center).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        if (model.busy) CircularProgressIndicator() else {
                            Text(model.error ?: "Der Tresor wird vorbereitet.")
                            Button(onClick = model::start) { Text("Erneut versuchen") }
                        }
                    }
                    edit != null -> key(edit?.id) {
                        ContractForm(checkNotNull(edit), model.busy) { draft ->
                            model.save(draft) { edit = null; selected = draft.id }
                        }
                    }
                    contract != null -> ContractDetails(contract, snapshot.profile,
                        snapshot.attachments.filter { it.contractId == contract.id }, model, foreground,
                        pickDocument = { documents.pickAttachment(contract.id) },
                        edit = { edit = contract }, deleted = { selected = null })
                    tab == Tab.HOME -> Dashboard(snapshot.contracts, open)
                    tab == Tab.CONTRACTS -> ContractList(snapshot.contracts, open)
                    tab == Tab.DEADLINES -> Deadlines(snapshot.contracts, open)
                    else -> SettingsScreen(model, snapshot.profile, configureLock, canLock, documents)
                }
                if (model.busy && snapshot != null) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
            }
        }
        if (snapshot != null) model.error?.let { error ->
            AlertDialog(onDismissRequest = model::clearError, title = { Text("Vorgang fehlgeschlagen") },
                text = { Text(error) }, confirmButton = { TextButton(onClick = model::clearError) { Text("Schließen") } })
        }
        if (foreground && snapshot != null && model.error == null) model.offeredUpdate?.let { tag ->
            val context = LocalContext.current
            AlertDialog(onDismissRequest = model::dismissUpdate, title = { Text("Update verfügbar") },
                text = { Text("Vertragsmanager $tag ist auf GitHub verfügbar.") },
                confirmButton = {
                    TextButton(onClick = {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(GitHubUpdates.releaseUrl(tag))))
                        } catch (_: ActivityNotFoundException) {
                            Toast.makeText(context, "GitHub konnte nicht geöffnet werden.", Toast.LENGTH_SHORT).show()
                        }
                        model.dismissUpdate()
                    }) { Text("Release öffnen") }
                }, dismissButton = { TextButton(onClick = model::dismissUpdate) { Text("Später") } })
        }
    }
}

@Composable
internal fun ScreenColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding()
        .padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp), content = content)
}

@Composable
internal fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}
