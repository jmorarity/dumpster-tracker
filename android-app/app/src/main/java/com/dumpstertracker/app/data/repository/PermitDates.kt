package com.dumpstertracker.app.data.repository

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/**
 * Permit dates are calendar dates, not instants, and they round-trip through
 * the database as text. Everything here is expressed in UTC so the value shown
 * for a permit never depends on the device's time zone.
 */
internal object PermitDates {

    /** Storage and display format, e.g. `3/9/24`. */
    private val SHORT_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("M/d/yy", Locale.US)

    private val ISO_LOCAL: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    private val ARCGIS_TIMESTAMP: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

    /**
     * Convert an ISO-8601 timestamp as published by Socrata into the stored
     * short form. Returns null for input that isn't a date at all.
     */
    fun shortFromIso(iso: String?): String? {
        if (iso.isNullOrBlank()) return null
        return try {
            // The source uses 'T' with an optional fractional part; parsing the
            // date prefix avoids needing to enumerate every variant.
            LocalDate.parse(iso.substringBefore('T').trim(), ISO_LOCAL).format(SHORT_FORMAT)
        } catch (_: DateTimeParseException) {
            null
        } catch (_: IndexOutOfBoundsException) {
            null
        }
    }

    /**
     * Convert ArcGIS epoch-millisecond dates into the stored short form.
     * ArcGIS stores these as UTC midnight, so they are read as UTC too.
     */
    fun shortFromEpochMillis(epochMillis: Long?): String? {
        if (epochMillis == null || epochMillis <= 0L) return null
        return Instant.ofEpochMilli(epochMillis)
            .atZone(ZoneOffset.UTC)
            .toLocalDate()
            .format(SHORT_FORMAT)
    }

    /** `yyyy-MM-dd`, in UTC, for Socrata's `issueddate >=` comparison. */
    fun threeYearsAgoIsoDate(today: LocalDate = LocalDate.now(ZoneOffset.UTC)): String =
        today.minusYears(3).format(ISO_LOCAL)

    /** `yyyy-MM-dd HH:mm:ss`, in UTC, for ArcGIS's `TIMESTAMP '...'` literal. */
    fun threeYearsAgoArcGisTimestamp(today: LocalDate = LocalDate.now(ZoneOffset.UTC)): String =
        LocalDateTime.of(today.minusYears(3), LocalTime.MIDNIGHT).format(ARCGIS_TIMESTAMP)

    /** Parse a stored short-form date. */
    fun parseShort(value: String?): LocalDate? {
        if (value.isNullOrBlank()) return null
        return try {
            LocalDate.parse(value.trim(), SHORT_FORMAT)
        } catch (_: DateTimeParseException) {
            null
        }
    }

    /**
     * True when this permit has already ended, or — for building permits, which
     * have no reliable end date — when it was issued more than three years ago.
     * Evaluated against [today] in UTC so the answer is stable across time zones.
     */
    fun isExpired(
        endDate: String?,
        startDate: String?,
        isBuildingPermit: Boolean,
        today: LocalDate = LocalDate.now(ZoneOffset.UTC)
    ): Boolean {
        parseShort(endDate)?.let { return it.isBefore(today) }

        if (isBuildingPermit) {
            parseShort(startDate)?.let { return it.isBefore(today.minusYears(3)) }
        }

        return false
    }
}
