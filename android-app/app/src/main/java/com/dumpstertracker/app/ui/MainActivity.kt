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
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.dumpstertracker.app.R
import com.dumpstertracker.app.data.model.DumpsterLocation
import com.dumpstertracker.app.data.model.DumpsterType
import com.dumpstertracker.app.databinding.ActivityMainBinding
import android.os.Looper
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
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
    private var locationCallback: LocationCallback? = null
    private var hasCenteredOnUser = false
    private val locationRequest: LocationRequest = LocationRequest.Builder(
        Priority.PRIORITY_BALANCED_POWER_ACCURACY,
        10_000L
    ).setMinUpdateIntervalMillis(5_000L).build()

    private val locationPermissionRequest = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        when {
            permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true -> {
                startLocationUpdates()
            }
            permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true -> {
                startLocationUpdates()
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

        // Handle system window insets so UI doesn't overlap status/nav bars
        setupEdgeToEdgeInsets()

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
                    startLocationUpdates()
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

        // USER LOCATION SOURCE - for current location indicator
        val userLocationSource = GeoJsonSource(USER_LOCATION_SOURCE_ID)
        style.addSource(userLocationSource)

        // Resolve marker colors from resources once
        val colorBuilding = ContextCompat.getColor(this, R.color.marker_building)
        val colorResidential = ContextCompat.getColor(this, R.color.marker_residential)
        val colorCommercial = ContextCompat.getColor(this, R.color.marker_commercial)
        val colorCluster = ContextCompat.getColor(this, R.color.marker_cluster)
        val colorUserLocation = ContextCompat.getColor(this, R.color.user_location)
        val colorUserGlow = ContextCompat.getColor(this, R.color.user_location_glow)

        // USER LOCATION LAYER - Outer accuracy circle
        val userAccuracyLayer = CircleLayer(USER_ACCURACY_LAYER_ID, USER_LOCATION_SOURCE_ID)
        userAccuracyLayer.setProperties(
            circleColor(colorUserGlow),
            circleRadius(15f),
            circleOpacity(0.3f)
        )
        style.addLayer(userAccuracyLayer)

        // USER LOCATION LAYER - Inner dot
        val userLocationLayer = CircleLayer(USER_LOCATION_LAYER_ID, USER_LOCATION_SOURCE_ID)
        userLocationLayer.setProperties(
            circleColor(colorUserLocation),
            circleRadius(8f),
            circleStrokeWidth(2f),
            circleStrokeColor(Color.WHITE)
        )
        style.addLayer(userLocationLayer)

        // LAYER 1: Cluster circles
        val clusterLayer = CircleLayer(CLUSTER_LAYER_ID, SOURCE_ID)
        clusterLayer.setProperties(
            circleColor(colorCluster),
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
            textField(toString(get("point_count"))),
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
            // Dynamic color based on 'type' property
            circleColor(
                match(
                    get("type"),
                    literal("building_permit"), color(colorBuilding),
                    literal("street_use_residential"), color(colorResidential),
                    literal("street_use_commercial"), color(colorCommercial),
                    color(Color.GRAY) // Fallback
                )
            ),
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
        
        val typeLabel = when(type) {
            "building_permit" -> "Building/Demolition Permit"
            "street_use_residential" -> "Residential Dumpster (Storage)"
            "street_use_commercial" -> "Commercial Dumpster"
            else -> "Street Use Permit"
        }
        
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
        
        val dialog = com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(address)
            .setMessage(message.toString())
            .setPositiveButton("Close", null)
        
        if (!detailUrl.isNullOrEmpty()) {
            dialog.setNeutralButton("View Details") { _, _ ->
                startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, detailUrl.toUri()))
            }
        }
        
        dialog.show()
    }

    private fun setupObservers() {
        viewModel.uiState.observe(this) { state ->
            when (state) {
                is MapViewModel.UiState.Loading -> {
                    binding.statusCard.visibility = View.VISIBLE
                    binding.progressBar.visibility = View.VISIBLE
                    binding.statusText.text = getString(R.string.loading_data)
                    binding.statusText.visibility = View.VISIBLE
                }
                is MapViewModel.UiState.Success -> {
                    binding.progressBar.visibility = View.GONE
                    binding.statusText.text = getString(R.string.locations_found, state.count)
                    binding.statusCard.postDelayed({
                        binding.statusCard.visibility = View.GONE
                    }, 3000)
                }
                is MapViewModel.UiState.Error -> {
                    binding.statusCard.visibility = View.VISIBLE
                    binding.progressBar.visibility = View.GONE
                    binding.statusText.text = getString(R.string.error_loading, state.message)
                    binding.statusText.visibility = View.VISIBLE
                }
            }
        }

        viewModel.dumpsterLocations.observe(this) { _ ->
            applyFilters()
        }

        viewModel.currentLocation.observe(this) { location ->
            // Only auto-center on the very first real GPS fix
            if (!hasCenteredOnUser) {
                hasCenteredOnUser = true
                mapLibreMap?.animateCamera(
                    CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder()
                            .target(LatLng(location.latitude, location.longitude))
                            .zoom(DEFAULT_ZOOM)
                            .build()
                    )
                )
            }
            // Always update the blue dot silently
            updateUserLocationMarker(location.latitude, location.longitude)
        }

        viewModel.errorMessage.observe(this) { message ->
            // Suppress 404/403 errors in UI if partial data is shown
            // But still show generic errors.
            if (message != null) {
                if (message.contains("404") || message.contains("403")) {
                     android.util.Log.e("DumpsterTracker", "API Error suppressed: $message")
                } else {
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                }
                viewModel.clearError()
            }
        }
    }

    private fun setupClickListeners() {
        binding.fabRecenter.setOnClickListener {
            val current = viewModel.currentLocation.value
            if (current != null) {
                mapLibreMap?.animateCamera(
                    CameraUpdateFactory.newCameraPosition(
                        CameraPosition.Builder()
                            .target(LatLng(current.latitude, current.longitude))
                            .zoom(DEFAULT_ZOOM)
                            .build()
                    )
                )
            } else if (hasLocationPermission()) {
                startLocationUpdates()
            } else {
                requestLocationPermission()
            }
        }

        // Bottom sheet filter button
        binding.fabFilters.setOnClickListener {
            showFilterBottomSheet()
        }
    }

    private var hideExpiredPermits: Boolean = true
    private var currentRadiusMiles: Double = 5.0
    private var showBuilding: Boolean = true
    private var showResidential: Boolean = true
    private var showCommercial: Boolean = true

    private fun applyFilters() {
        viewModel.dumpsterLocations.value?.let { locations ->
            filterAndUpdateMap(locations, showBuilding, showResidential, showCommercial, hideExpiredPermits)
        }
    }

    @SuppressLint("InflateParams")
    private fun showFilterBottomSheet() {
        val bottomSheetDialog = com.google.android.material.bottomsheet.BottomSheetDialog(this)
        val bottomSheetView = layoutInflater.inflate(R.layout.bottom_sheet_filters, null)
        bottomSheetDialog.setContentView(bottomSheetView)

        // Layer checkboxes
        val checkBuilding = bottomSheetView.findViewById<com.google.android.material.checkbox.MaterialCheckBox>(R.id.check_building)
        val checkResidential = bottomSheetView.findViewById<com.google.android.material.checkbox.MaterialCheckBox>(R.id.check_residential)
        val checkCommercial = bottomSheetView.findViewById<com.google.android.material.checkbox.MaterialCheckBox>(R.id.check_commercial)

        checkBuilding.isChecked = showBuilding
        checkResidential.isChecked = showResidential
        checkCommercial.isChecked = showCommercial

        checkBuilding.setOnCheckedChangeListener { _, isChecked ->
            showBuilding = isChecked
            applyFilters()
        }
        checkResidential.setOnCheckedChangeListener { _, isChecked ->
            showResidential = isChecked
            applyFilters()
        }
        checkCommercial.setOnCheckedChangeListener { _, isChecked ->
            showCommercial = isChecked
            applyFilters()
        }

        // Radius chips
        val chipGroupRadius = bottomSheetView.findViewById<com.google.android.material.chip.ChipGroup>(R.id.chip_group_radius)
        val switchHideExpired = bottomSheetView.findViewById<com.google.android.material.materialswitch.MaterialSwitch>(R.id.switch_hide_expired)
        val rowAbout = bottomSheetView.findViewById<android.widget.LinearLayout>(R.id.row_about)

        // Set current values
        switchHideExpired.isChecked = hideExpiredPermits

        // Pre-select the correct chip based on current radius
        when (currentRadiusMiles) {
            5.0 -> chipGroupRadius.check(R.id.chip_5mi)
            10.0 -> chipGroupRadius.check(R.id.chip_10mi)
            20.0 -> chipGroupRadius.check(R.id.chip_20mi)
            else -> chipGroupRadius.check(R.id.chip_5mi)
        }

        // Handle radius chip change
        chipGroupRadius.setOnCheckedStateChangeListener { _, checkedIds ->
            if (checkedIds.isEmpty()) return@setOnCheckedStateChangeListener
            val radius = when (checkedIds.first()) {
                R.id.chip_5mi -> 5.0
                R.id.chip_10mi -> 10.0
                R.id.chip_20mi -> 20.0
                else -> 5.0
            }
            currentRadiusMiles = radius
            viewModel.loadDumpsterLocations(radius)
            bottomSheetDialog.dismiss()
        }

        // Handle expired toggle
        switchHideExpired.setOnCheckedChangeListener { _, isChecked ->
            hideExpiredPermits = isChecked
            applyFilters()
        }

        // Handle About row tap
        rowAbout.setOnClickListener {
            showAboutDialog()
            bottomSheetDialog.dismiss()
        }

        bottomSheetDialog.show()
    }

    /**
     * Apply system window insets so the status card and FABs don't
     * overlap the status bar, navigation bar, or gesture area.
     */
    private fun setupEdgeToEdgeInsets() {
        val density = resources.displayMetrics.density
        val padVertical = (12 * density).toInt()
        val padHorizontal = (16 * density).toInt()

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, windowInsets ->
            // systemBars covers status/nav/gesture bars; displayCutout covers notches and
            // side-mounted cutouts. Both are needed now that API 36 enforces edge-to-edge.
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )

            // Layout margins are start/end, but window insets are physically
            // left/right, so mirror them or RTL locales put a control under the
            // cutout. Resolve once per insets pass, not once per view.
            val isRtl = resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
            val insetStart = if (isRtl) insets.right else insets.left
            val insetEnd = if (isRtl) insets.left else insets.right

            // Status card: clear the status bar and any cutout, and stay off side nav bars.
            val statusCard = binding.statusCard
            val scLp = statusCard.layoutParams as androidx.constraintlayout.widget.ConstraintLayout.LayoutParams
            scLp.topMargin = insets.top + padVertical
            scLp.marginEnd = insetEnd
            statusCard.layoutParams = scLp

            // FABs: clear the bottom nav/gesture bar and side-mounted nav bars in landscape.
            val fabRecenter = binding.fabRecenter
            val frLp = fabRecenter.layoutParams as androidx.constraintlayout.widget.ConstraintLayout.LayoutParams
            frLp.bottomMargin = insets.bottom + padHorizontal
            frLp.marginEnd = insetEnd + padHorizontal
            fabRecenter.layoutParams = frLp

            val fabFilters = binding.fabFilters
            val ffLp = fabFilters.layoutParams as androidx.constraintlayout.widget.ConstraintLayout.LayoutParams
            ffLp.bottomMargin = insets.bottom + padHorizontal
            ffLp.marginStart = insetStart
            fabFilters.layoutParams = ffLp

            // Attribution is bottom-start, alongside the filters FAB.
            val attribution = binding.mapAttribution
            val atLp = attribution.layoutParams as androidx.constraintlayout.widget.ConstraintLayout.LayoutParams
            atLp.bottomMargin = insets.bottom + padHorizontal
            atLp.marginStart = insetStart + padHorizontal
            attribution.layoutParams = atLp

            windowInsets
        }
    }

    private fun filterAndUpdateMap(
        locations: List<DumpsterLocation>,
        showBuilding: Boolean,
        showResidential: Boolean,
        showCommercial: Boolean,
        hideExpired: Boolean = true
    ) {
        val filtered = locations.filter { location ->
            // Type filter
            val typeMatch = when (location.type) {
                DumpsterType.BUILDING_PERMIT -> showBuilding
                DumpsterType.STREET_USE_RESIDENTIAL -> showResidential
                DumpsterType.STREET_USE_COMMERCIAL -> showCommercial
            }
            
            // Expiration filter
            val expirationMatch = if (hideExpired) {
                !com.dumpstertracker.app.data.repository.DumpsterRepository.isExpired(location)
            } else {
                true
            }
            
            typeMatch && expirationMatch
        }
        updateMapMarkers(filtered)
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
    private fun startLocationUpdates() {
        if (!hasLocationPermission()) return

        if (locationCallback == null) {
            locationCallback = object : LocationCallback() {
                override fun onLocationResult(result: LocationResult) {
                    val location = result.lastLocation ?: return
                    viewModel.updateLocation(location.latitude, location.longitude)
                }
            }
        }

        fusedLocationClient.requestLocationUpdates(
            locationRequest,
            locationCallback!!,
            Looper.getMainLooper()
        )
    }

    private fun stopLocationUpdates() {
        locationCallback?.let { fusedLocationClient.removeLocationUpdates(it) }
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
                        DumpsterType.STREET_USE_RESIDENTIAL -> "street_use_residential"
                        DumpsterType.STREET_USE_COMMERCIAL -> "street_use_commercial"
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

    private fun showAboutDialog() {
        val version = resolveAppVersion()
        val aboutMessage = getString(R.string.about_message, version)

        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle(R.string.about_title)
            .setMessage(aboutMessage)
            .setPositiveButton("Close", null)
            .setNeutralButton("Privacy Policy") { _, _ ->
                startActivity(
                    android.content.Intent(
                        android.content.Intent.ACTION_VIEW,
                        getString(R.string.privacy_policy_url).toUri()
                    )
                )
            }
            .show()
    }

    private fun resolveAppVersion(): String {
        return try {
            val pkgInfo = packageManager.getPackageInfo(packageName, 0)
            pkgInfo.versionName ?: "unknown"
        } catch (_: Exception) {
            "unknown"
        }
    }

    private fun updateUserLocationMarker(latitude: Double, longitude: Double) {
        mapLibreMap?.getStyle { style ->
            val source = style.getSourceAs<GeoJsonSource>(USER_LOCATION_SOURCE_ID)
            if (source != null) {
                val point = Point.fromLngLat(longitude, latitude)
                val feature = Feature.fromGeometry(point)
                source.setGeoJson(FeatureCollection.fromFeatures(listOf(feature)))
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
        if (hasLocationPermission()) {
            startLocationUpdates()
        }
    }

    override fun onPause() {
        super.onPause()
        mapView.onPause()
        stopLocationUpdates()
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
        private const val USER_LOCATION_SOURCE_ID = "user-location-source"
        private const val USER_LOCATION_LAYER_ID = "user-location-dot"
        private const val USER_ACCURACY_LAYER_ID = "user-accuracy-circle"
    }
}
