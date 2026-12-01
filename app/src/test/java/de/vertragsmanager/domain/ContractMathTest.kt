package de.vertragsmanager.domain

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class ContractMathTest {
    private fun date(value: String) = LocalDate.parse(value)

    @Test fun initialTermAndExactDeadlineAreInclusive() {
        val contract = Contract(start = date("2025-01-31"), minimumMonths = 12, renewalMonths = 12,
            noticeValue = 1, noticeUnit = NoticeUnit.MONTHS)
        assertEquals(Deadline(date("2026-01-31"), date("2025-12-31")),
            ContractMath.deadline(contract, date("2025-12-31")))
        assertEquals(Deadline(date("2027-01-31"), date("2026-12-31")),
            ContractMath.deadline(contract, date("2026-01-01")))
    }

    @Test fun monthEndAnchorSurvivesFebruary() {
        val contract = Contract(start = date("2024-01-31"), minimumMonths = 1, renewalMonths = 1,
            noticeValue = 1, noticeUnit = NoticeUnit.WEEKS)
        assertEquals(Deadline(date("2024-02-29"), date("2024-02-22")),
            ContractMath.deadline(contract, date("2024-02-22")))
        assertEquals(Deadline(date("2024-03-31"), date("2024-03-24")),
            ContractMath.deadline(contract, date("2024-02-23")))
    }

    @Test fun missedFixedTermAndCancelledContractHaveNoUpcomingDeadline() {
        val fixed = Contract(start = date("2025-01-01"), minimumMonths = 1, renewalMonths = 0,
            noticeValue = 7, noticeUnit = NoticeUnit.DAYS)
        assertNull(ContractMath.deadline(fixed, date("2025-01-26")))
        assertNull(ContractMath.deadline(fixed.copy(status = Status.CANCELLED), date("2025-01-01")))
    }

    @Test fun recurringTotalsExcludeCancelledPausedAndOneTimeCharges() {
        val annual = ContractMath.annual(listOf(
            Contract(amountCents = 199, interval = Interval.QUARTERLY),
            Contract(amountCents = 100, interval = Interval.ANNUAL),
            Contract(amountCents = Long.MAX_VALUE, interval = Interval.ONE_TIME),
            Contract(amountCents = 1000, status = Status.PAUSED),
            Contract(amountCents = 1000, status = Status.CANCELLED)
        ))
        assertEquals(BigDecimal(896), annual)
        assertEquals(BigDecimal(75), ContractMath.monthly(annual))
    }

    @Test fun annualTotalsSupportFullLongRangeWithoutOverflow() {
        assertEquals(BigDecimal.valueOf(Long.MAX_VALUE).multiply(BigDecimal(12)),
            ContractMath.annual(listOf(Contract(amountCents = Long.MAX_VALUE))))
    }
}
