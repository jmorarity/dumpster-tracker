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
     * The share a single source must retain. Lower than [MIN_RETAINED_FRACTION]
     * because one source's volume can legitimately swing more than the total,
     * but high enough that a source returning a handful of rows is still caught:
     * in a combined total a healthy source can mask a broken one.
     */
    const val MIN_PER_SOURCE_RETAINED_FRACTION = 0.25

    private const val ID_SEPARATOR = "-"

    /**
     * @param sourceIds cache prefix -> distinct new row IDs contributed by that source
     * @param cachedIds cache prefix -> number of cached rows for that source
     * @param fetchedUniqueCount distinct rows in the whole new snapshot
     * @param cachedCount rows currently cached (0 on a cold start)
     * @return null when the snapshot may replace the cache, otherwise a reason
     */
    fun rejectionReason(
        sourceIds: Map<String, Set<String>>,
        cachedIds: Map<String, Int>,
        fetchedUniqueCount: Int,
        cachedCount: Int
    ): String? {
        if (sourceIds.isEmpty()) {
            return "snapshot has no sources"
        }
        if (fetchedUniqueCount == 0) {
            return "snapshot is empty"
        }
        val emptySources = sourceIds.filterValues { it.isEmpty() }.keys
        if (emptySources.isNotEmpty()) {
            return "no data from ${emptySources.joinToString()}"
        }

        // Duplicate IDs silently collapse under REPLACE, so the number of rows a
        // source produced and the number it contributes are not the same value.
        if (sourceIds.values.sumOf { it.size } != fetchedUniqueCount) {
            return "sources overlap: $fetchedUniqueCount unique rows across ${sourceIds.values.sumOf { it.size }}"
        }

        if (cachedCount > 0 && fetchedUniqueCount < cachedCount * MIN_RETAINED_FRACTION) {
            return "snapshot shrank to $fetchedUniqueCount rows from $cachedCount cached rows"
        }

        for ((source, ids) in sourceIds) {
            val cachedForSource = cachedIds[source] ?: continue
            if (cachedForSource == 0) continue
            if (ids.size < cachedForSource * MIN_PER_SOURCE_RETAINED_FRACTION) {
                return "$source collapsed to ${ids.size} rows from $cachedForSource cached rows"
            }
        }

        return null
    }

    /** Cache rows are prefixed with their source, e.g. `bp-12345`. */
    fun sourceOf(id: String): String = id.substringBefore(ID_SEPARATOR)

    /** Count cached rows per source prefix. */
    fun countBySource(ids: Collection<String>): Map<String, Int> =
        ids.groupingBy(::sourceOf).eachCount()
}
