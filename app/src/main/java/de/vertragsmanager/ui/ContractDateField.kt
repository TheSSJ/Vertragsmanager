package de.vertragsmanager.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.vertragsmanager.domain.contractDateYears
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ContractDateField(label: String, date: LocalDate?, optional: Boolean, change: (LocalDate?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(date?.display() ?: "Datum auswählen")
        }
        Icon(Icons.Default.DateRange, contentDescription = null)
    }

    if (open) {
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = date?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli(),
            yearRange = contractDateYears
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(enabled = picker.selectedDateMillis != null, onClick = {
                    picker.selectedDateMillis?.let { millis ->
                        change(Instant.ofEpochMilli(millis).atOffset(ZoneOffset.UTC).toLocalDate())
                        open = false
                    }
                }) { Text("Übernehmen") }
            },
            dismissButton = {
                if (optional && date != null) {
                    TextButton(onClick = {
                        change(null)
                        open = false
                    }) { Text("Leeren") }
                }
                TextButton(onClick = { open = false }) { Text("Abbrechen") }
            }
        ) {
            DatePicker(
                state = picker,
                title = { Text(label, Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp)) },
                showModeToggle = true
            )
        }
    }
}
