package de.vertragsmanager.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import de.vertragsmanager.domain.*
import java.math.BigDecimal
import java.math.MathContext
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val germanDate = DateTimeFormatter.ofPattern("dd.MM.yyyy")
internal fun LocalDate.display(): String = format(germanDate)
internal fun money(cents: BigDecimal): String =
    NumberFormat.getCurrencyInstance(Locale.GERMANY).format(cents.movePointLeft(2))

@Composable
internal fun Dashboard(contracts: List<Contract>, open: (Contract) -> Unit) {
    var annual by remember { mutableStateOf(false) }
    val total = ContractMath.annual(contracts)
    val categories = Category.entries.map { cat -> cat to ContractMath.annual(contracts.filter { it.category == cat }) }
        .filter { it.second.signum() > 0 }.sortedByDescending { it.second }
    ScreenColumn {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Fixkosten", style = MaterialTheme.typography.titleMedium)
                Text(money(if (annual) total else ContractMath.monthly(total)),
                    style = MaterialTheme.typography.headlineLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !annual, onClick = { annual = false }, label = { Text("Monat") })
                    FilterChip(selected = annual, onClick = { annual = true }, label = { Text("Jahr") })
                }
            }
        }
        Section("Kosten nach Kategorie") {
            if (categories.isEmpty()) Text("Noch keine laufenden Fixkosten.")
            for ((category, cents) in categories) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${category.glyph}  ${category.label}")
                    Text(money(if (annual) cents else ContractMath.monthly(cents)))
                }
                LinearProgressIndicator(progress = { cents.divide(total, MathContext.DECIMAL64).toFloat() },
                    modifier = Modifier.fillMaxWidth(), color = categoryColor(category))
            }
        }
        Section("Nächste Kündigungsfristen") {
            val upcoming = upcoming(contracts).take(3)
            if (upcoming.isEmpty()) Text("Keine anstehenden Kündigungsfristen.")
            for ((contract, deadline) in upcoming) ContractCard(contract, deadline, open)
        }
    }
}

private enum class Sort(val label: String) {
    DEADLINE("Kündigungsfrist"), TITLE("Titel"), COST("Kosten")
}

@Composable
internal fun ContractList(contracts: List<Contract>, open: (Contract) -> Unit) {
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<Category?>(null) }
    var sort by remember { mutableStateOf(Sort.DEADLINE) }
    val today = LocalDate.now()
    val matches = contracts.filter { contract ->
        (category == null || category == contract.category) &&
            listOf(contract.title, contract.provider, contract.contractNumber, contract.customerNumber, contract.plan)
                .any { it.contains(query.trim(), ignoreCase = true) }
    }.map { it to ContractMath.deadline(it, today) }.let { records ->
        when (sort) {
            Sort.DEADLINE -> records.sortedBy { it.second?.lastNotice ?: LocalDate.MAX }
            Sort.TITLE -> records.sortedBy { it.first.title.lowercase(Locale.GERMANY) }
            Sort.COST -> records.sortedByDescending { it.first.annualCents() }
        }
    }
    LazyColumn(contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Verträge suchen") },
                singleLine = true)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = category == null, onClick = { category = null }, label = { Text("Alle") })
                Category.entries.forEach { option ->
                    FilterChip(selected = option == category, onClick = { category = option },
                        label = { Text("${option.glyph} ${option.label}") })
                }
            }
            Choice("Sortieren nach", sort, Sort.entries, { it.label }) { sort = it }
        }
        if (matches.isEmpty()) item { Text(if (contracts.isEmpty()) "Noch keine Verträge erfasst." else "Keine Treffer.") }
        items(matches, key = { it.first.id }) { (contract, deadline) -> ContractCard(contract, deadline, open) }
    }
}

@Composable
internal fun Deadlines(contracts: List<Contract>, open: (Contract) -> Unit) {
    val items = upcoming(contracts)
    LazyColumn(contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (items.isEmpty()) item { Text("Keine anstehenden Kündigungsfristen.") }
        items(items, key = { it.first.id }) { (contract, deadline) -> ContractCard(contract, deadline, open) }
    }
}

private fun upcoming(contracts: List<Contract>): List<Pair<Contract, Deadline>> {
    val today = LocalDate.now()
    return contracts.mapNotNull { contract -> ContractMath.deadline(contract, today)?.let { contract to it } }
        .sortedBy { it.second.lastNotice }
}

@Composable
private fun ContractCard(contract: Contract, deadline: Deadline?, open: (Contract) -> Unit) {
    OutlinedCard(onClick = { open(contract) }, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(contract.category.glyph, color = categoryColor(contract.category))
                Spacer(Modifier.width(8.dp))
                Text(contract.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            }
            Text(contract.provider, color = MaterialTheme.colorScheme.onSurfaceVariant)
            val cost = if (contract.interval == Interval.ONE_TIME) "${money(BigDecimal.valueOf(contract.amountCents))} einmalig"
                else "${money(ContractMath.monthly(contract.annualCents()))} pro Monat"
            Text(cost)
            deadline?.let { DeadlineBadge(it) }
        }
    }
}

@Composable
internal fun DeadlineBadge(deadline: Deadline) {
    val days = ChronoUnit.DAYS.between(LocalDate.now(), deadline.lastNotice)
    val (container, ink) = when {
        days <= 7 -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        days <= 30 -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    }
    Surface(color = container, contentColor = ink, shape = MaterialTheme.shapes.small) {
        Text("Kündigen bis ${deadline.lastNotice.display()}", Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun categoryColor(category: Category): Color =
    if (androidx.compose.foundation.isSystemInDarkTheme()) Color(category.color).copy(alpha = 1f).let {
        androidx.compose.ui.graphics.lerp(it, Color.White, .45f)
    } else Color(category.color)

@Composable
internal fun <T> Choice(label: String, value: T, options: List<T>, name: (T) -> String, set: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) { Text("$label · ${name(value)}") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { option -> DropdownMenuItem(text = { Text(name(option)) },
                onClick = { set(option); expanded = false }) }
        }
    }
}
