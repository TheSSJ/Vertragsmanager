package de.vertragsmanager.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit

internal val contractDateYears = 1900..2200

enum class Category(val label: String, val glyph: String, val color: Long) {
    HOUSING("Wohnen", "⌂", 0xff285c8d), UTILITIES("Energie", "ϟ", 0xff86560b),
    TELECOM("Telekommunikation", "☎", 0xff564795), INSURANCE("Versicherung", "◇", 0xff156453),
    MOBILITY("Mobilität", "↗", 0xff8b4156), SUBSCRIPTION("Abos", "♫", 0xff514c76),
    LOANS("Kredite", "€", 0xff315f3d), OTHER("Sonstiges", "•", 0xff53606c)
}
enum class Interval(val label: String, val paymentsPerYear: Int) {
    MONTHLY("Monatlich", 12), QUARTERLY("Vierteljährlich", 4), SEMI_ANNUAL("Halbjährlich", 2),
    ANNUAL("Jährlich", 1), ONE_TIME("Einmalig", 0)
}
enum class NoticeUnit(val label: String) {
    DAYS("Tage"), WEEKS("Wochen"), MONTHS("Monate");
    fun before(date: LocalDate, value: Long): LocalDate = when (this) {
        DAYS -> date.minusDays(value)
        WEEKS -> date.minusWeeks(value)
        MONTHS -> date.minusMonths(value)
    }
}
enum class Status(val label: String) {
    ACTIVE("Aktiv"), CANCELLED("Gekündigt"), PAUSED("Pausiert"), EXPIRED("Abgelaufen")
}

data class Contract(
    val id: String = java.util.UUID.randomUUID().toString(),
    val title: String = "",
    val provider: String = "",
    val category: Category = Category.OTHER,
    val customerNumber: String = "",
    val contractNumber: String = "",
    val plan: String = "",
    val notes: String = "",
    val amountCents: Long = 0,
    val interval: Interval = Interval.MONTHLY,
    val paymentMethod: String = "",
    val start: LocalDate = LocalDate.now(),
    val nextDebit: LocalDate? = null,
    val minimumMonths: Int = 12,
    val renewalMonths: Int = 1,
    val noticeValue: Int = 1,
    val noticeUnit: NoticeUnit = NoticeUnit.MONTHS,
    val status: Status = Status.ACTIVE,
    val cancellation: LocalDate? = null,
    val providerAddress: String = ""
) {
    fun annualCents(): BigDecimal = BigDecimal.valueOf(amountCents)
        .multiply(BigDecimal.valueOf(interval.paymentsPerYear.toLong()))
}

data class Profile(val name: String = "", val address: String = "")
data class Deadline(val termination: LocalDate, val lastNotice: LocalDate)

object ContractMath {
    fun deadline(contract: Contract, today: LocalDate): Deadline? {
        if (contract.status != Status.ACTIVE && contract.status != Status.PAUSED) return null
        val firstEnd = contract.start.plusMonths(contract.minimumMonths.toLong())
        fun at(end: LocalDate) = Deadline(end, contract.noticeUnit.before(end, contract.noticeValue.toLong()))
        val first = at(firstEnd)
        if (!first.lastNotice.isBefore(today)) return first
        if (contract.renewalMonths == 0) return null

        // Keep the original start-day anchor across short months.
        val step = contract.renewalMonths.toLong()
        val monthsElapsed = ChronoUnit.MONTHS.between(firstEnd.withDayOfMonth(1), today.withDayOfMonth(1))
        var cycle = (monthsElapsed / step).coerceAtLeast(0)
        while (true) {
            val candidate = at(contract.start.plusMonths(contract.minimumMonths + cycle * step))
            if (!candidate.lastNotice.isBefore(today)) return candidate
            cycle++
        }
    }

    fun annual(contracts: List<Contract>): BigDecimal = contracts.asSequence()
        .filter { it.status == Status.ACTIVE }
        .fold(BigDecimal.ZERO) { total, contract -> total.add(contract.annualCents()) }

    fun monthly(annualCents: BigDecimal): BigDecimal =
        annualCents.divide(BigDecimal.valueOf(12), 0, RoundingMode.HALF_UP)
}
