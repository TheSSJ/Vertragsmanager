package de.vertragsmanager.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import de.vertragsmanager.domain.*

@Composable
internal fun ContractForm(initial: Contract, busy: Boolean, save: (Contract) -> Unit) {
    var draft by remember { mutableStateOf(initial) }
    var euros by remember { mutableStateOf((initial.amountCents / 100).takeIf { it != 0L }?.toString().orEmpty()) }
    var cents by remember {
        mutableStateOf((initial.amountCents % 100).takeIf { it != 0L }?.toString()?.padStart(2, '0').orEmpty())
    }
    var minimum by remember { mutableStateOf(initial.minimumMonths.toString()) }
    var renewal by remember { mutableStateOf(initial.renewalMonths.toString()) }
    var notice by remember { mutableStateOf(initial.noticeValue.toString()) }
    var error by remember { mutableStateOf<String?>(null) }

    ScreenColumn {
        Section("Vertrag") {
            Field("Titel", draft.title) { draft = draft.copy(title = it) }
            Field("Anbieter", draft.provider) { draft = draft.copy(provider = it) }
            Field("Anschrift des Anbieters", draft.providerAddress, multiline = true) { draft = draft.copy(providerAddress = it) }
            Choice("Kategorie", draft.category, Category.entries, { "${it.glyph} ${it.label}" }) { draft = draft.copy(category = it) }
            Field("Kundennummer", draft.customerNumber) { draft = draft.copy(customerNumber = it) }
            Field("Vertragsnummer", draft.contractNumber) { draft = draft.copy(contractNumber = it) }
            Field("Tarif", draft.plan) { draft = draft.copy(plan = it) }
        }
        Section("Zahlung") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field("Euro", euros, keyboard = KeyboardType.Number, modifier = Modifier.weight(2f)) {
                    euros = amountDigits(it)
                }
                Field("Cent", cents, keyboard = KeyboardType.Number, modifier = Modifier.weight(1f)) {
                    cents = amountDigits(it)
                }
            }
            Choice("Zahlungsintervall", draft.interval, Interval.entries, { it.label }) { draft = draft.copy(interval = it) }
            Field("Zahlungsmethode", draft.paymentMethod) { draft = draft.copy(paymentMethod = it) }
            ContractDateField("Nächste Abbuchung", draft.nextDebit, optional = true) { draft = draft.copy(nextDebit = it) }
        }
        Section("Laufzeit und Kündigung") {
            ContractDateField("Vertragsbeginn", draft.start, optional = false) { draft = draft.copy(start = checkNotNull(it)) }
            Field("Mindestlaufzeit in Monaten", minimum, keyboard = KeyboardType.Number) { minimum = it.take(4) }
            Presets(listOf(0, 12, 24), minimum) { minimum = it }
            Field("Verlängerung in Monaten (0 = keine)", renewal, keyboard = KeyboardType.Number) { renewal = it.take(4) }
            Presets(listOf(0, 1, 12), renewal) { renewal = it }
            Field("Kündigungsfrist", notice, keyboard = KeyboardType.Number) { notice = it.take(4) }
            Presets(listOf(1, 3, 14, 30), notice) { notice = it }
            Choice("Einheit", draft.noticeUnit, NoticeUnit.entries, { it.label }) { draft = draft.copy(noticeUnit = it) }
            Choice("Status", draft.status, Status.entries, { it.label }) { draft = draft.copy(status = it) }
            ContractDateField("Kündigungsdatum", draft.cancellation, optional = true) { draft = draft.copy(cancellation = it) }
        }
        Section("Notizen") { Field("Notizen", draft.notes, multiline = true) { draft = draft.copy(notes = it) } }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(enabled = !busy, onClick = {
            error = null
            val result = runCatching {
                require(draft.title.isNotBlank() && draft.provider.isNotBlank()) { "Gib einen Titel und einen Anbieter ein." }
                val amount = requireNotNull(amountInCents(euros, cents)) {
                    "Prüfe den Betrag. Das Cent-Feld darf höchstens zwei Ziffern enthalten."
                }
                fun number(value: String, max: Int, label: String): Int {
                    val parsed = value.toIntOrNull()
                    require(parsed != null && parsed in 0..max) { "Prüfe den Wert für $label (0 bis $max)." }
                    return parsed
                }
                draft.copy(title = draft.title.trim(), provider = draft.provider.trim(), amountCents = amount,
                    minimumMonths = number(minimum, 1200, "die Mindestlaufzeit"),
                    renewalMonths = number(renewal, 1200, "die Verlängerung"),
                    noticeValue = number(notice, 3650, "die Kündigungsfrist"))
            }
            result.onSuccess(save).onFailure { error = it.message ?: "Prüfe die Eingaben." }
        }) { Text("Vertrag speichern") }
    }
}

internal fun amountDigits(value: String): String = buildString {
    value.forEach { char -> char.digitToIntOrNull()?.let { append(it) } }
}

internal fun amountInCents(euros: String, cents: String): Long? {
    if (cents.length > 2) return null
    return (euros.trimStart('0') + cents.padStart(2, '0')).toLongOrNull()
}

@Composable
internal fun Field(label: String, text: String, multiline: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text, modifier: Modifier = Modifier, change: (String) -> Unit) {
    OutlinedTextField(text, { change(it.take(8_000)) }, modifier.fillMaxWidth(), label = { Text(label) },
        singleLine = !multiline, minLines = if (multiline) 3 else 1,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard))
}

@Composable
private fun Presets(values: List<Int>, current: String, select: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        values.forEach { value ->
            FilterChip(selected = current == value.toString(), onClick = { select(value.toString()) }, label = { Text("$value") })
        }
    }
}
