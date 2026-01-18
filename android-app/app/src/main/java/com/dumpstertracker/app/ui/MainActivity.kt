package com.dumpstertracker.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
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
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.OnMapReadyCallback
import com.google.android.gms.maps.SupportMapFragment
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.maps.android.clustering.ClusterItem
import com.google.maps.android.clustering.ClusterManager

/**
 * Main activity displaying a Google Map with clustered dumpster markers.
 * 
 * UI Elements:
 * - Full-screen Google Map with pan/zoom
 * - Two marker types: orange (building permits) and blue (street use)
 * - "My Location" button to recenter on GPS
 * - Loading indicator during data fetch
 * - Legend showing marker types
 */
class MainActivity : AppCompatActivity(), OnMapReadyCallback {

    private lateinit var binding: ActivityMainBinding
    private val viewModel: MapViewModel by viewModels()

    private var googleMap: GoogleMap? = null
    private var clusterManager: ClusterManager<DumpsterClusterItem>? = null
    private lateinit var fusedLocationClient: FusedLocationProviderClient

    private val locationPermissionRequest = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        when {
            permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true -> {
                // Precise location granted
                enableMyLocation()
                getCurrentLocation()
            }
            permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true -> {
                // Approximate location granted (API 31+)
                enableMyLocation()
                getCurrentLocation()
            }
            else -> {
                // No location permission, use default
                Toast.makeText(this, "Using default Seattle location", Toast.LENGTH_SHORT).show()
                viewModel.useDefaultLocation()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

        setupMap()
        setupObservers()
        setupClickListeners()
    }

    private fun setupMap() {
        val mapFragment = supportFragmentManager
            .findFragmentById(R.id.map_fragment) as SupportMapFragment
        mapFragment.getMapAsync(this)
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
                    // Hide status after delay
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
            googleMap?.animateCamera(
                CameraUpdateFactory.newLatLngZoom(location, DEFAULT_ZOOM)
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

    override fun onMapReady(map: GoogleMap) {
        googleMap = map

        // Setup cluster manager
        clusterManager = ClusterManager<DumpsterClusterItem>(this, map).apply {
            renderer = DumpsterClusterRenderer(this@MainActivity, map, this)
        }

        map.setOnCameraIdleListener(clusterManager)
        map.setOnMarkerClickListener(clusterManager)

        // Enable map UI controls
        map.uiSettings.apply {
            isZoomControlsEnabled = true
            isCompassEnabled = true
            isMapToolbarEnabled = false
        }

        // Request location permission or use default
        if (hasLocationPermission()) {
            enableMyLocation()
            getCurrentLocation()
        } else {
            requestLocationPermission()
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
    private fun enableMyLocation() {
        googleMap?.isMyLocationEnabled = true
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
                // Fall back to last known location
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
        clusterManager?.let { manager ->
            manager.clearItems()
            
            locations.forEach { location ->
                manager.addItem(DumpsterClusterItem(location))
            }
            
            manager.cluster()
        }
    }

    companion object {
        private const val DEFAULT_ZOOM = 14f
    }
}

/**
 * Cluster item wrapper for DumpsterLocation.
 */
class DumpsterClusterItem(
    val dumpsterLocation: DumpsterLocation
) : ClusterItem {
    
    override fun getPosition(): LatLng = 
        LatLng(dumpsterLocation.latitude, dumpsterLocation.longitude)
    
    override fun getTitle(): String = 
        when (dumpsterLocation.type) {
            DumpsterType.BUILDING_PERMIT -> "Building Permit"
            DumpsterType.STREET_USE -> "Street Use Permit"
        }
    
    override fun getSnippet(): String? = dumpsterLocation.description
    
    override fun getZIndex(): Float = 0f
}
