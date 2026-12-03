package com.dumpstertracker.app.data.repository

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SnapshotGuardTest {

    @Test
    fun `accepts a complete snapshot on a cold start`() {
        assertNull(SnapshotGuard.rejectionReason(listOf(100, 50), cachedCount = 0, fetchedCount = 150))
    }

    @Test
    fun `rejects when either source came back empty`() {
        assertNotNull(SnapshotGuard.rejectionReason(listOf(0, 50), cachedCount = 0, fetchedCount = 50))
        assertNotNull(SnapshotGuard.rejectionReason(listOf(100, 0), cachedCount = 120, fetchedCount = 100))
    }

    @Test
    fun `rejects a snapshot that collapsed against a populated cache`() {
        assertNotNull(SnapshotGuard.rejectionReason(listOf(10, 10), cachedCount = 1000, fetchedCount = 20))
    }

    @Test
    fun `accepts small shrinkage above the retention floor`() {
        assertNull(SnapshotGuard.rejectionReason(listOf(300, 300), cachedCount = 1000, fetchedCount = 600))
    }

    @Test
    fun `rejects an entirely empty result`() {
        assertNotNull(SnapshotGuard.rejectionReason(emptyList(), cachedCount = 0, fetchedCount = 0))
    }
}
