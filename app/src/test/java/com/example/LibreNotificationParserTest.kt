package com.example

import com.example.data.GlucoseFormatter
import com.example.data.GlucoseStatus
import com.example.data.GlucoseUnit
import com.example.data.TrendArrow
import com.example.data.UserSettings
import com.example.libre.LibreNotificationParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibreNotificationParserTest {

    @Test
    fun `parses italian mg dl notification with trend arrow`() {
        val parsed = LibreNotificationParser.parseNotificationText(
            "FreeStyle LibreLink",
            "Glicemia attuale: 118 mg/dL ↗"
        )
        assertNotNull(parsed)
        assertEquals(118, parsed?.valueMgDl)
        assertEquals(TrendArrow.RISING, parsed?.trendArrow)
    }

    @Test
    fun `parses italian abbott glucosio basso notification`() {
        val parsed = LibreNotificationParser.parseNotificationText(
            "Allarme glucosio basso",
            "Glucosio: 68"
        )
        assertNotNull(parsed)
        assertEquals(68, parsed?.valueMgDl)
    }

    @Test
    fun `parses split remoteviews text parts with unit in separate view`() {
        val parsed = LibreNotificationParser.parseNotificationText(
            "118",
            "mg/dL",
            "↗"
        )
        assertNotNull(parsed)
        assertEquals(118, parsed?.valueMgDl)
        assertEquals(TrendArrow.RISING, parsed?.trendArrow)
    }

    @Test
    fun `parses italian comma mmol l notification`() {
        val parsed = LibreNotificationParser.parseNotificationText(
            "LibreLink 2",
            "6,5 mmol/L →"
        )
        assertNotNull(parsed)
        assertEquals(117, parsed?.valueMgDl)
        assertEquals(TrendArrow.STABLE, parsed?.trendArrow)
    }

    @Test
    fun `ignores non glucose sensor status notifications`() {
        val parsed = LibreNotificationParser.parseNotificationText(
            "FreeStyle LibreLink",
            "Il tuo sensore scade tra 14 giorni alle 18:30"
        )
        assertNull(parsed)
    }

    @Test
    fun `recognizes all freestyle and abbott packages automatically`() {
        assertTrue(LibreNotificationParser.isMonitoredPackage("com.freestylelibre.app.it"))
        assertTrue(LibreNotificationParser.isMonitoredPackage("com.freestylelibre3.app.it"))
        assertTrue(LibreNotificationParser.isMonitoredPackage("com.abbottdiabetescare.freestylelibre"))
        assertTrue(LibreNotificationParser.isMonitoredPackage("com.librelink.app"))
        assertFalse(LibreNotificationParser.isMonitoredPackage("com.whatsapp"))
    }

    @Test
    fun `formats values and evaluates thresholds accurately`() {
        val settings = UserSettings(
            unit = GlucoseUnit.MMOL_L,
            lowThresholdMgDl = 70,
            highThresholdMgDl = 180
        )
        assertEquals("6.5 mmol/L", GlucoseFormatter.formatWithUnit(117, GlucoseUnit.MMOL_L))
        assertEquals(GlucoseStatus.LOW, GlucoseFormatter.evaluateStatus(64, settings))
        assertEquals(GlucoseStatus.IN_RANGE, GlucoseFormatter.evaluateStatus(112, settings))
        assertEquals(GlucoseStatus.HIGH, GlucoseFormatter.evaluateStatus(205, settings))
    }
}
