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
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle

private val inputDate = DateTimeFormatter.ofPattern("dd.MM.uuuu").withResolverStyle(ResolverStyle.STRICT)

@Composable
internal fun ContractForm(initial: Contract, busy: Boolean, save: (Contract) -> Unit) {
    var draft by remember { mutableStateOf(initial) }
    var amount by remember { mutableStateOf((initial.amountCents.toBigDecimal().movePointLeft(2)).toPlainString().replace('.', ',')) }
    var start by remember { mutableStateOf(initial.start.display()) }
    var debit by remember { mutableStateOf(initial.nextDebit?.display().orEmpty()) }
    var cancellation by remember { mutableStateOf(initial.cancellation?.display().orEmpty()) }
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
            Field("Betrag in Euro", amount, keyboard = KeyboardType.Decimal) { amount = it.take(24) }
            Choice("Zahlungsintervall", draft.interval, Interval.entries, { it.label }) { draft = draft.copy(interval = it) }
            Field("Zahlungsmethode", draft.paymentMethod) { draft = draft.copy(paymentMethod = it) }
            Field("Nächste Abbuchung (TT.MM.JJJJ)", debit) { debit = it.take(10) }
        }
        Section("Laufzeit und Kündigung") {
            Field("Vertragsbeginn (TT.MM.JJJJ)", start) { start = it.take(10) }
            Field("Mindestlaufzeit in Monaten", minimum, keyboard = KeyboardType.Number) { minimum = it.take(4) }
            Presets(listOf(0, 12, 24), minimum) { minimum = it }
            Field("Verlängerung in Monaten (0 = keine)", renewal, keyboard = KeyboardType.Number) { renewal = it.take(4) }
            Presets(listOf(0, 1, 12), renewal) { renewal = it }
            Field("Kündigungsfrist", notice, keyboard = KeyboardType.Number) { notice = it.take(4) }
            Presets(listOf(1, 3, 14, 30), notice) { notice = it }
            Choice("Einheit", draft.noticeUnit, NoticeUnit.entries, { it.label }) { draft = draft.copy(noticeUnit = it) }
            Choice("Status", draft.status, Status.entries, { it.label }) { draft = draft.copy(status = it) }
            Field("Kündigungsdatum (TT.MM.JJJJ)", cancellation) { cancellation = it.take(10) }
        }
        Section("Notizen") { Field("Notizen", draft.notes, multiline = true) { draft = draft.copy(notes = it) } }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(enabled = !busy, onClick = {
            error = null
            val result = runCatching {
                require(draft.title.isNotBlank() && draft.provider.isNotBlank()) { "Gib einen Titel und einen Anbieter ein." }
                val cents = runCatching { amount.trim().replace(',', '.').toBigDecimal().movePointRight(2).longValueExact() }
                    .getOrNull()
                require(cents != null && cents >= 0) { "Gib einen gültigen Betrag mit bis zu zwei Nachkommastellen ein." }
                fun parse(value: String, label: String): LocalDate {
                    val parsed = runCatching { LocalDate.parse(value, inputDate) }.getOrNull()
                    require(parsed != null && parsed.year in 1900..2200) { "Prüfe das Datum für $label (TT.MM.JJJJ)." }
                    return parsed
                }
                fun number(value: String, max: Int, label: String): Int {
                    val parsed = value.toIntOrNull()
                    require(parsed != null && parsed in 0..max) { "Prüfe den Wert für $label (0 bis $max)." }
                    return parsed
                }
                draft.copy(title = draft.title.trim(), provider = draft.provider.trim(), amountCents = cents,
                    start = parse(start, "den Vertragsbeginn"), nextDebit = debit.takeIf(String::isNotBlank)
                        ?.let { parse(it, "die nächste Abbuchung") },
                    cancellation = cancellation.takeIf(String::isNotBlank)?.let { parse(it, "die Kündigung") },
                    minimumMonths = number(minimum, 1200, "die Mindestlaufzeit"),
                    renewalMonths = number(renewal, 1200, "die Verlängerung"),
                    noticeValue = number(notice, 3650, "die Kündigungsfrist"))
            }
            result.onSuccess(save).onFailure { error = it.message ?: "Prüfe die Eingaben." }
        }) { Text("Vertrag speichern") }
    }
}

@Composable
internal fun Field(label: String, text: String, multiline: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text, change: (String) -> Unit) {
    OutlinedTextField(text, { change(it.take(8_000)) }, Modifier.fillMaxWidth(), label = { Text(label) },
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
