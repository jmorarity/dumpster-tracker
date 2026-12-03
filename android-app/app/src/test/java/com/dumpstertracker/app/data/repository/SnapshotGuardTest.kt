package com.dumpstertracker.app.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SnapshotGuardTest {

    private fun ids(prefix: String, count: Int): Set<String> =
        (1..count).mapTo(mutableSetOf()) { "$prefix-$it" }

    @Test
    fun `accepts a complete snapshot on a cold start`() {
        assertNull(
            SnapshotGuard.rejectionReason(
                sourceIds = mapOf("bp" to ids("bp", 100), "su" to ids("su", 50)),
                cachedIds = emptyMap(),
                fetchedUniqueCount = 150,
                cachedCount = 0
            )
        )
    }

    @Test
    fun `rejects a snapshot with no sources`() {
        assertNotNull(
            SnapshotGuard.rejectionReason(
                sourceIds = emptyMap(),
                cachedIds = emptyMap(),
                fetchedUniqueCount = 0,
                cachedCount = 0
            )
        )
    }

    @Test
    fun `rejects when either source came back empty`() {
        assertNotNull(
            SnapshotGuard.rejectionReason(
                sourceIds = mapOf("bp" to emptySet(), "su" to ids("su", 50)),
                cachedIds = emptyMap(),
                fetchedUniqueCount = 50,
                cachedCount = 0
            )
        )
        assertNotNull(
            SnapshotGuard.rejectionReason(
                sourceIds = mapOf("bp" to ids("bp", 100), "su" to emptySet()),
                cachedIds = mapOf("bp" to 100, "su" to 20),
                fetchedUniqueCount = 100,
                cachedCount = 120
            )
        )
    }

    @Test
    fun `rejects one source collapsing while the other stays healthy`() {
        // Total rows barely move, so only the per-source floor catches this.
        assertNotNull(
            SnapshotGuard.rejectionReason(
                sourceIds = mapOf("bp" to ids("bp", 500), "su" to ids("su", 5)),
                cachedIds = mapOf("bp" to 500, "su" to 400),
                fetchedUniqueCount = 505,
                cachedCount = 900
            )
        )
    }

    @Test
    fun `rejects a snapshot whose sources collapse onto the same IDs`() {
        // Room's REPLACE turns duplicate IDs into a single row, so a source's
        // row count cannot be trusted to match the rows it actually contributes.
        val shared = ids("bp", 100)
        assertNotNull(
            SnapshotGuard.rejectionReason(
                sourceIds = mapOf("bp" to shared, "su" to shared),
                cachedIds = emptyMap(),
                fetchedUniqueCount = 100,
                cachedCount = 0
            )
        )
    }

    @Test
    fun `rejects a snapshot that collapsed against a populated cache`() {
        assertNotNull(
            SnapshotGuard.rejectionReason(
                sourceIds = mapOf("bp" to ids("bp", 10), "su" to ids("su", 10)),
                cachedIds = mapOf("bp" to 500, "su" to 500),
                fetchedUniqueCount = 20,
                cachedCount = 1000
            )
        )
    }

    @Test
    fun `accepts small shrinkage above the retention floor`() {
        assertNull(
            SnapshotGuard.rejectionReason(
                sourceIds = mapOf("bp" to ids("bp", 350), "su" to ids("su", 300)),
                cachedIds = mapOf("bp" to 500, "su" to 500),
                fetchedUniqueCount = 650,
                cachedCount = 1000
            )
        )
    }

    @Test
    fun `accepts a source that has no cached rows yet`() {
        assertNull(
            SnapshotGuard.rejectionReason(
                sourceIds = mapOf("bp" to ids("bp", 400), "su" to ids("su", 400)),
                cachedIds = mapOf("bp" to 400),
                fetchedUniqueCount = 800,
                cachedCount = 400
            )
        )
    }

    @Test
    fun `groups and counts cached ids by source prefix`() {
        assertEquals("bp", SnapshotGuard.sourceOf("bp-1234"))
        assertEquals(
            mapOf("bp" to 2, "su" to 1),
            SnapshotGuard.countBySource(listOf("bp-1", "bp-2", "su-1"))
        )
    }
}
