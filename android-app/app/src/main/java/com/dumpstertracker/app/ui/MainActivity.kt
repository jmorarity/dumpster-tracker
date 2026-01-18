package com.dumpstertracker.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.dumpstertracker.app.R
import com.dumpstertracker.app.data.model.DumpsterLocation
import com.dumpstertracker.app.data.model.DumpsterType
import com.dumpstertracker.app.databinding.ActivityMainBinding
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.*
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

/**
 * Main activity displaying a MapLibre map with clustered dumpster markers.
 * 
 * UI Elements:
 * - Full-screen MapLibre map with pan/zoom (OpenStreetMap tiles, no API key)
 * - Two marker types: orange (building permits) and blue (street use)
 * - "My Location" button to recenter on GPS
 * - Loading indicator during data fetch
 * - Legend showing marker types
 * 
 * Note: Uses public OSM tile server for hobby/personal use only.
 * For production apps, use a tile provider with appropriate terms.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: MapViewModel by viewModels()

    private lateinit var mapView: MapView
    private var mapLibreMap: MapLibreMap? = null
    private lateinit var fusedLocationClient: FusedLocationProviderClient

    private val locationPermissionRequest = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        when {
            permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true -> {
                getCurrentLocation()
            }
            permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true -> {
                getCurrentLocation()
            }
            else -> {
                Toast.makeText(this, "Using default Seattle location", Toast.LENGTH_SHORT).show()
                viewModel.useDefaultLocation()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Initialize MapLibre with disk caching before inflating layout
        initializeMapLibreWithCache()
        
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        mapView = binding.mapView

        setupMap(savedInstanceState)
        setupObservers()
        setupClickListeners()
    }

    /**
     * Initialize MapLibre.
     * MapLibre handles tile caching internally (uses OkHttp cache).
     */
    private fun initializeMapLibreWithCache() {
        // Initialize MapLibre - caching is handled internally by the SDK
        MapLibre.getInstance(this)
    }

    private fun setupMap(savedInstanceState: Bundle?) {
        mapView.onCreate(savedInstanceState)
        mapView.getMapAsync { map ->
            mapLibreMap = map

            // Use OpenStreetMap raster tiles (free, no API key)
            // Note: Respect OSM tile usage policy for hobby/personal use
            val styleJson = """
            {
                "version": 8,
                "glyphs": "https://fonts.openmaptiles.org/{fontstack}/{range}.pbf",
                "sources": {
                    "osm": {
                        "type": "raster",
                        "tiles": ["https://tile.openstreetmap.org/{z}/{x}/{y}.png"],
                        "tileSize": 256,
                        "attribution": "© OpenStreetMap contributors"
                    }
                },
                "layers": [{
                    "id": "osm-tiles",
                    "type": "raster",
                    "source": "osm",
                    "minzoom": 0,
                    "maxzoom": 19
                }]
            }
            """.trimIndent()

            map.setStyle(Style.Builder().fromJson(styleJson)) { style ->
                setupClusteringLayers(style)
                
                // CRITICAL FIX: The ViewModel observer might have fired before the map style was ready.
                // Re-apply the data now that the Source exists.
                viewModel.dumpsterLocations.value?.let { locations ->
                    if (locations.isNotEmpty()) {
                         android.util.Log.d("DumpsterTracker", "Refreshing map with ${locations.size} locations after style load")
                         updateMapMarkers(locations)
                    }
                }

                // Request location permission or use default
                if (hasLocationPermission()) {
                    getCurrentLocation()
                } else {
                    requestLocationPermission()
                }
            }

            // Enable zoom controls
            map.uiSettings.apply {
                isZoomGesturesEnabled = true
                isScrollGesturesEnabled = true
                isRotateGesturesEnabled = true
                isTiltGesturesEnabled = true
            }
        }
    }

    private fun setupClusteringLayers(style: Style) {
        // GeoJSON source WITH clustering enabled
        val geoJsonOptions = GeoJsonOptions()
            .withCluster(true)
            .withClusterMaxZoom(14)
            .withClusterRadius(50)

        // IMPORTANT: Initialize with empty FeatureCollection when clustering is enabled
        val geoJsonSource = GeoJsonSource(
            SOURCE_ID, 
            FeatureCollection.fromFeatures(emptyList()), 
            geoJsonOptions
        )
        style.addSource(geoJsonSource)

        // LAYER 1: Cluster circles - SIMPLIFED (No Steps, just blue)
        val clusterLayer = CircleLayer(CLUSTER_LAYER_ID, SOURCE_ID)
        clusterLayer.setProperties(
            circleColor(Color.parseColor("#51bbd6")),
            circleRadius(20f),
            circleStrokeColor(Color.WHITE),
            circleStrokeWidth(2f)
        )
        // Use explicit check for cluster property
        clusterLayer.setFilter(has("point_count"))
        style.addLayer(clusterLayer)

        // LAYER 2: Cluster Text
        val countLayer = SymbolLayer(CLUSTER_COUNT_LAYER_ID, SOURCE_ID)
        countLayer.setProperties(
            textField(org.maplibre.android.style.expressions.Expression.toString(get("point_count"))),
            textSize(12f),
            textColor(Color.WHITE),
            textIgnorePlacement(true),
            textAllowOverlap(true),
            // CRITICAL: Must specify a font stack that matches the glyphs URL
            textFont(arrayOf("Open Sans Regular"))
        )
        countLayer.setFilter(has("point_count"))
        style.addLayer(countLayer)

        // LAYER 3: Individual unclustered points
        // Restore standard behavior: Only show points that are NOT clusters
        val pointLayer = CircleLayer(UNCLUSTERED_LAYER_ID, SOURCE_ID)
        pointLayer.setProperties(
            circleColor(Color.parseColor("#FF6D00")),
            circleRadius(10f),
            circleStrokeWidth(2f),
            circleStrokeColor(Color.WHITE)
        )
        pointLayer.setFilter(not(has("point_count")))
        style.addLayer(pointLayer)

        // Click listener
        mapLibreMap?.addOnMapClickListener { latLng ->
            val screenPoint = mapLibreMap?.projection?.toScreenLocation(latLng)
            screenPoint?.let { sp ->
                val features = mapLibreMap?.queryRenderedFeatures(sp, UNCLUSTERED_LAYER_ID)
                if (!features.isNullOrEmpty()) {
                    showMarkerInfoPopup(features[0])
                    return@addOnMapClickListener true
                }
            }
            false
        }
    }

    /**
     * Show info popup when an individual marker is tapped.
     */
    private fun showMarkerInfoPopup(feature: Feature) {
        val type = feature.getStringProperty("type") ?: "unknown"
        val address = feature.getStringProperty("address") ?: "Unknown location"
        val description = feature.getStringProperty("description") ?: ""
        val status = feature.getStringProperty("status") ?: ""
        val startDate = feature.getStringProperty("startDate") ?: ""
        val endDate = feature.getStringProperty("endDate") ?: ""
        val detailUrl = feature.getStringProperty("detailUrl")
        
        val typeLabel = if (type == "building_permit") "Building/Demolition Permit" else "Street Use Permit"
        
        val message = StringBuilder()
        message.append("Type: $typeLabel")
        if (description.isNotEmpty()) {
            val shortDesc = if (description.length > 150) description.take(150) + "..." else description
            message.append("\n\nDescription:\n$shortDesc")
        }
        if (status.isNotEmpty()) {
            message.append("\n\nStatus: $status")
        }
        if (startDate.isNotEmpty() || endDate.isNotEmpty()) {
            val dateRange = listOfNotNull(
                startDate.takeIf { it.isNotEmpty() },
                endDate.takeIf { it.isNotEmpty() }
            ).joinToString(" – ")
            if (dateRange.isNotEmpty()) {
                message.append("\n\nDates: $dateRange")
            }
        }
        
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(address)
            .setMessage(message.toString())
            .setPositiveButton("Close", null)
        
        if (!detailUrl.isNullOrEmpty()) {
            dialog.setNeutralButton("View Details") { _, _ ->
                startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(detailUrl)))
            }
        }
        
        dialog.show()
    }

    private fun setupObservers() {
        viewModel.uiState.observe(this) { state ->
            when (state) {
                is MapViewModel.UiState.Loading -> {
                    binding.progressBar.visibility = View.VISIBLE
                    binding.statusText.text = getString(R.string.loading_data)
                    binding.statusText.visibility = View.VISIBLE
                }
                is MapViewModel.UiState.Success -> {
                    binding.progressBar.visibility = View.GONE
                    binding.statusText.text = getString(R.string.locations_found, state.count)
                    binding.statusText.postDelayed({
                        binding.statusText.visibility = View.GONE
                    }, 3000)
                }
                is MapViewModel.UiState.Error -> {
                    binding.progressBar.visibility = View.GONE
                    binding.statusText.text = getString(R.string.error_loading, state.message)
                    binding.statusText.visibility = View.VISIBLE
                }
            }
        }

        viewModel.dumpsterLocations.observe(this) { locations ->
            updateMapMarkers(locations)
        }

        viewModel.currentLocation.observe(this) { location ->
            mapLibreMap?.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(location.latitude, location.longitude))
                        .zoom(DEFAULT_ZOOM)
                        .build()
                )
            )
        }

        viewModel.errorMessage.observe(this) { message ->
            message?.let {
                Toast.makeText(this, it, Toast.LENGTH_LONG).show()
                viewModel.clearError()
            }
        }
    }

    private fun setupClickListeners() {
        binding.fabRecenter.setOnClickListener {
            if (hasLocationPermission()) {
                getCurrentLocation()
            } else {
                requestLocationPermission()
            }
        }
    }

    private fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestLocationPermission() {
        locationPermissionRequest.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    @SuppressLint("MissingPermission")
    private fun getCurrentLocation() {
        val cancellationToken = CancellationTokenSource()
        
        fusedLocationClient.getCurrentLocation(
            Priority.PRIORITY_HIGH_ACCURACY,
            cancellationToken.token
        ).addOnSuccessListener { location ->
            if (location != null) {
                viewModel.updateLocation(location.latitude, location.longitude)
            } else {
                fusedLocationClient.lastLocation.addOnSuccessListener { lastLocation ->
                    if (lastLocation != null) {
                        viewModel.updateLocation(lastLocation.latitude, lastLocation.longitude)
                    } else {
                        viewModel.useDefaultLocation()
                    }
                }
            }
        }.addOnFailureListener {
            viewModel.useDefaultLocation()
        }
    }

    private fun updateMapMarkers(locations: List<DumpsterLocation>) {
        mapLibreMap?.getStyle { style ->
            val source = style.getSourceAs<GeoJsonSource>(SOURCE_ID)
            
            val features = locations.map { location ->
                Feature.fromGeometry(
                    Point.fromLngLat(location.longitude, location.latitude)
                ).apply {
                    addStringProperty("type", when (location.type) {
                        DumpsterType.BUILDING_PERMIT -> "building_permit"
                        DumpsterType.STREET_USE -> "street_use"
                    })
                    location.address?.let { addStringProperty("address", it) }
                    location.description?.let { addStringProperty("description", it) }
                    location.status?.let { addStringProperty("status", it) }
                    location.startDate?.let { addStringProperty("startDate", it) }
                    location.endDate?.let { addStringProperty("endDate", it) }
                    location.detailUrl?.let { addStringProperty("detailUrl", it) }
                }
            }
            
            val featureCollection = FeatureCollection.fromFeatures(features)
            source?.setGeoJson(featureCollection)
            
            if (source == null) {
                android.util.Log.e("DumpsterTracker", "Source was null during update! Data lost.")
            } else {
                android.util.Log.d("DumpsterTracker", "Updated map with ${locations.size} locations, ${features.size} features")
            }
        }
    }

    // MapView lifecycle methods
    override fun onStart() {
        super.onStart()
        mapView.onStart()
    }

    override fun onResume() {
        super.onResume()
        mapView.onResume()
    }

    override fun onPause() {
        super.onPause()
        mapView.onPause()
    }

    override fun onStop() {
        super.onStop()
        mapView.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        mapView.onSaveInstanceState(outState)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        mapView.onLowMemory()
    }

    override fun onDestroy() {
        super.onDestroy()
        mapView.onDestroy()
    }

    companion object {
        private const val DEFAULT_ZOOM = 14.0
        private const val SOURCE_ID = "dumpster-source"
        private const val CLUSTER_LAYER_ID = "clusters"
        private const val CLUSTER_COUNT_LAYER_ID = "cluster-count"
        private const val UNCLUSTERED_LAYER_ID = "unclustered-points"
    }
}
