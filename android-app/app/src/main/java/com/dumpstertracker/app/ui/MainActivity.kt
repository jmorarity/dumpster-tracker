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
import org.maplibre.android.storage.Resource
import java.io.File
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
        super.onCreate(savedInswith disk caching before inflating layout
        initializeMapLibreWithCache(
        // Initialize MapLibre before inflating layout
        MapLibre.getInstance(this)
        
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        mapView = binding.mapView

        setupMap(savedInstanceState)
        setupObservers()
        setupClickListeners()
    }

    /**
     * Initialize MapLibre with disk caching enabled.
     * Tiles will be cached locally to reduce network requests and enable partial offline use.
     */
    private fun initializeMapLibreWithCache() {
        // Create cache directory if it doesn't exist
        val cacheDir = File(cacheDir, "maplibre-tiles")
        if (!cacheDir.exists()) {
            cacheDir.mkdirs()
        }

        // Configure MapLibre with 150MB disk cache
        // This caches OSM tiles as you navigate, reducing repeated downloads
        MapLibre.getInstance(this)
        
        // Set cache size (tiles will be automatically cached and reused)
        Resource.setCacheSize(150 * 1024 * 1024L) // 150 MB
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
        // Add GeoJSON source with clustering enabled
        val geoJsonOptions = GeoJsonOptions()
            .withCluster(true)
            .withClusterMaxZoom(14)
            .withClusterRadius(50)

        style.addSource(
            GeoJsonSource(SOURCE_ID, FeatureCollection.fromFeatures(emptyList()), geoJsonOptions)
        )

        // Cluster circles (aggregated points)
        style.addLayer(
            CircleLayer(CLUSTER_LAYER_ID, SOURCE_ID)
                .withProperties(
                    circleColor(
                        step(
                            get("point_count"),
                            literal(COLOR_CLUSTER_SMALL),
                            stop(10, COLOR_CLUSTER_MEDIUM),
                            stop(50, COLOR_CLUSTER_LARGE)
                        )
                    ),
                    circleRadius(
                        step(
                            get("point_count"),
                            literal(15f),
                            stop(10, 20f),
                            stop(50, 25f)
                        )
                    ),
                    circleStrokeWidth(2f),
                    circleStrokeColor(Color.WHITE)
                )
                .withFilter(has("point_count"))
        )

        // Cluster count labels
        style.addLayer(
            SymbolLayer(CLUSTER_COUNT_LAYER_ID, SOURCE_ID)
                .withProperties(
                    textField(toString(get("point_count"))),
                    textSize(12f),
                    textColor(Color.WHITE),
                    textIgnorePlacement(true),
                    textAllowOverlap(true)
                )
                .withFilter(has("point_count"))
        )

        // Individual unclustered points - Building Permits (orange)
        style.addLayer(
            CircleLayer(UNCLUSTERED_BUILDING_LAYER_ID, SOURCE_ID)
                .withProperties(
                    circleColor(COLOR_BUILDING_PERMIT),
                    circleRadius(8f),
                    circleStrokeWidth(2f),
                    circleStrokeColor(Color.WHITE)
                )
                .withFilter(
                    all(
                        not(has("point_count")),
                        eq(get("type"), literal("building_permit"))
                    )
                )
        )

        // Individual unclustered points - Street Use (blue)
        style.addLayer(
            CircleLayer(UNCLUSTERED_STREET_LAYER_ID, SOURCE_ID)
                .withProperties(
                    circleColor(COLOR_STREET_USE),
                    circleRadius(8f),
                    circleStrokeWidth(2f),
                    circleStrokeColor(Color.WHITE)
                )
                .withFilter(
                    all(
                        not(has("point_count")),
                        eq(get("type"), literal("street_use"))
                    )
                )
        )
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
                    location.description?.let { addStringProperty("description", it) }
                }
            }
            
            source?.setGeoJson(FeatureCollection.fromFeatures(features))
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

        // Source and layer IDs
        private const val SOURCE_ID = "dumpster-source"
        private const val CLUSTER_LAYER_ID = "clusters"
        private const val CLUSTER_COUNT_LAYER_ID = "cluster-count"
        private const val UNCLUSTERED_BUILDING_LAYER_ID = "unclustered-building"
        private const val UNCLUSTERED_STREET_LAYER_ID = "unclustered-street"

        // Colors
        private const val COLOR_BUILDING_PERMIT = "#FF9800"  // Orange
        private const val COLOR_STREET_USE = "#2196F3"       // Blue
        private const val COLOR_CLUSTER_SMALL = "#51bbd6"
        private const val COLOR_CLUSTER_MEDIUM = "#f1f075"
        private const val COLOR_CLUSTER_LARGE = "#f28cb1"
    }
}
