package de.vertragsmanager.ui

import org.junit.Assert.*
import org.junit.Test

class ContractFormTest {
    @Test fun pastedAmountKeepsOnlyDigits() {
        assertEquals("123", amountDigits("−1a +2.3€"))
        assertEquals("12", amountDigits("١２"))
        assertEquals("", amountDigits("€-+ABC"))
    }

    @Test fun eurosAndCentsPreservePrecisionAndRejectOverflow() {
        assertEquals(1205L, amountInCents("12", "5"))
        assertEquals(9L, amountInCents("", "09"))
        assertEquals(0L, amountInCents("", ""))
        assertEquals(Long.MAX_VALUE, amountInCents("92233720368547758", "07"))
        assertNull(amountInCents("92233720368547758", "08"))
        assertNull(amountInCents("12", "345"))
    }
}
