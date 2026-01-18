package com.dumpstertracker.app.ui

import android.content.Context
import com.dumpstertracker.app.data.model.DumpsterType
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.MarkerOptions
import com.google.maps.android.clustering.ClusterManager
import com.google.maps.android.clustering.view.DefaultClusterRenderer

/**
 * Custom renderer for dumpster markers with different colors by type.
 * 
 * - Orange markers: Building/Demolition permits (inferred dumpster locations)
 * - Blue markers: Street use permits (direct dumpster/container permits)
 */
class DumpsterClusterRenderer(
    context: Context,
    map: GoogleMap,
    clusterManager: ClusterManager<DumpsterClusterItem>
) : DefaultClusterRenderer<DumpsterClusterItem>(context, map, clusterManager) {

    override fun onBeforeClusterItemRendered(
        item: DumpsterClusterItem,
        markerOptions: MarkerOptions
    ) {
        val color = when (item.dumpsterLocation.type) {
            DumpsterType.BUILDING_PERMIT -> BitmapDescriptorFactory.HUE_ORANGE
            DumpsterType.STREET_USE -> BitmapDescriptorFactory.HUE_AZURE
        }
        
        markerOptions
            .icon(BitmapDescriptorFactory.defaultMarker(color))
            .title(item.title)
            .snippet(item.snippet)
    }
}
