package com.dumpstertracker.app.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class PermitDatesTest {

    private val today = LocalDate.of(2026, 12, 3)

    @Test
    fun `parses Socrata timestamps with and without fractions`() {
        assertEquals("3/9/24", PermitDates.shortFromIso("2024-03-09T00:00:00.000"))
        assertEquals("3/9/24", PermitDates.shortFromIso("2024-03-09T00:00:00"))
    }

    @Test
    fun `reads ArcGIS epoch millis as UTC so the date does not shift`() {
        // 2024-03-09T00:00:00Z. Formatting this in a zone behind UTC would
        // render 3/8/24, which is the bug this guards.
        val utcMidnight = 1709942400000L
        assertEquals("3/9/24", PermitDates.shortFromEpochMillis(utcMidnight))
    }

    @Test
    fun `rejects unusable input instead of inventing a date`() {
        assertNull(PermitDates.shortFromIso(null))
        assertNull(PermitDates.shortFromIso(""))
        assertNull(PermitDates.shortFromIso("not-a-date"))
        assertNull(PermitDates.shortFromEpochMillis(null))
        assertNull(PermitDates.shortFromEpochMillis(0L))
    }

    @Test
    fun `round trips a stored short date`() {
        assertEquals(LocalDate.of(2024, 3, 9), PermitDates.parseShort("3/9/24"))
    }

    @Test
    fun `a permit ending today is not expired`() {
        assertFalse(
            PermitDates.isExpired("12/3/26", null, isBuildingPermit = false, today = today)
        )
    }

    @Test
    fun `a permit ending yesterday is expired`() {
        assertTrue(
            PermitDates.isExpired("12/2/26", null, isBuildingPermit = false, today = today)
        )
    }

    @Test
    fun `a permit with no end date falls back to the three year rule for building permits only`() {
        val fourYearsAgo = "1/1/22"
        assertTrue(PermitDates.isExpired(null, fourYearsAgo, isBuildingPermit = true, today = today))
        assertFalse(PermitDates.isExpired(null, fourYearsAgo, isBuildingPermit = false, today = today))
    }

    @Test
    fun `an unparseable end date does not mark the permit expired`() {
        assertFalse(
            PermitDates.isExpired("garbage", "1/1/22", isBuildingPermit = false, today = today)
        )
    }

    @Test
    fun `reference dates match the format each upstream API expects`() {
        assertEquals("2023-12-03", PermitDates.threeYearsAgoIsoDate(today))
        assertEquals("2023-12-03 00:00:00", PermitDates.threeYearsAgoArcGisTimestamp(today))
    }
}
