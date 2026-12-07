package com.lookora.app.ui

import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookingFormattingTest {
    @Test
    fun priceUsesCurrencyMinorUnits() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            assertEquals("$12.50", money(1250, "USD"))
            assertEquals("¥1,250", money(1250, "JPY"))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun appointmentsShowTheRequestedTimeZone() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            val shown = displayTime("2026-12-07T06:30:00Z", ZoneId.of("Asia/Kolkata"))
            assertTrue(shown.contains("12:00") && shown.contains("PM"))
        } finally {
            Locale.setDefault(previous)
        }
    }
}
