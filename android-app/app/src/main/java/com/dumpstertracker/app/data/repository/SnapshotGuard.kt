package com.dumpstertracker.app.data.repository

/**
 * Decides whether a freshly fetched snapshot is safe to publish over the cache.
 *
 * Kept free of Android dependencies so the rule can be unit tested directly.
 */
internal object SnapshotGuard {

    /**
     * A snapshot must retain at least this share of the currently cached rows,
     * so a partial upstream outage degrades to stale data instead of an empty map.
     */
    const val MIN_RETAINED_FRACTION = 0.5

    /**
     * @param sourceSizes number of rows returned per upstream source
     * @param cachedCount number of rows currently cached (0 on a cold start)
     * @param fetchedCount total rows in the new snapshot
     * @return null when the snapshot may replace the cache, otherwise a reason
     */
    fun rejectionReason(
        sourceSizes: List<Int>,
        cachedCount: Int,
        fetchedCount: Int
    ): String? {
        if (sourceSizes.any { it == 0 }) {
            return "one or more sources returned no data"
        }
        if (fetchedCount == 0) {
            return "snapshot is empty"
        }
        if (cachedCount > 0 && fetchedCount < cachedCount * MIN_RETAINED_FRACTION) {
            return "snapshot shrank to $fetchedCount rows from $cachedCount cached rows"
        }
        return null
    }
}
