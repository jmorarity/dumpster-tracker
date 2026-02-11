package com.dumpstertracker.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.dumpstertracker.app.data.model.DumpsterLocation
import com.dumpstertracker.app.data.repository.DumpsterRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.maplibre.android.geometry.LatLng

/**
 * ViewModel for the main map screen.
 * Manages location state, data fetching, and UI state.
 */
class MapViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = DumpsterRepository(application.applicationContext)
    private var observeJob: Job? = null
    private var currentRadiusMiles: Double = DumpsterRepository.DEFAULT_RADIUS_MILES

    // Current user location (or default)
    private val _currentLocation = MutableLiveData<LatLng>()
    val currentLocation: LiveData<LatLng> = _currentLocation

    // Dumpster locations to display
    private val _dumpsterLocations = MutableLiveData<List<DumpsterLocation>>()
    val dumpsterLocations: LiveData<List<DumpsterLocation>> = _dumpsterLocations

    // UI state
    private val _uiState = MutableLiveData<UiState>(UiState.Loading)
    val uiState: LiveData<UiState> = _uiState

    // Error messages
    private val _errorMessage = MutableLiveData<String?>()
    val errorMessage: LiveData<String?> = _errorMessage

    init {
        // Start with Seattle default
        _currentLocation.value = LatLng(
            DumpsterRepository.SEATTLE_DEFAULT_LAT,
            DumpsterRepository.SEATTLE_DEFAULT_LNG
        )
        loadDumpsterLocations()
    }

    /**
     * Update the user's current location and refresh data.
     */
    fun updateLocation(lat: Double, lng: Double) {
        val isFirstLocation = _currentLocation.value?.let {
            it.latitude == DumpsterRepository.SEATTLE_DEFAULT_LAT &&
            it.longitude == DumpsterRepository.SEATTLE_DEFAULT_LNG
        } ?: true
        _currentLocation.value = LatLng(lat, lng)
        // Only re-fetch data on the first real GPS fix (replacing the default)
        if (isFirstLocation) {
            loadDumpsterLocations(currentRadiusMiles)
        }
    }

    /**
     * Use the default Seattle location.
     */
    fun useDefaultLocation() {
        _currentLocation.value = LatLng(
            DumpsterRepository.SEATTLE_DEFAULT_LAT,
            DumpsterRepository.SEATTLE_DEFAULT_LNG
        )
        startObservingDumpsters()
    }

    /**
     * Load dumpster locations centered on current location.
     */
    fun loadDumpsterLocations(radiusMiles: Double = DumpsterRepository.DEFAULT_RADIUS_MILES) {
        currentRadiusMiles = radiusMiles
        startObservingDumpsters()
        refreshDumpsters()
    }

    private fun startObservingDumpsters() {
        val center = _currentLocation.value ?: return
        observeJob?.cancel()
        observeJob = viewModelScope.launch {
            repository.observeDumpsters(
                centerLat = center.latitude,
                centerLng = center.longitude,
                radiusMiles = currentRadiusMiles
            ).collectLatest { locations ->
                _dumpsterLocations.value = locations
                _uiState.value = UiState.Success(locations.size)
                _errorMessage.value = null
            }
        }
    }

    private fun refreshDumpsters() {
        _uiState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.refreshDumpsters()
            result.exceptionOrNull()?.let { error ->
                _uiState.value = UiState.Error(error.message ?: "Unknown error")
                _errorMessage.value = error.message
            }
        }
    }

    /**
     * Clear error message after it's been shown.
     */
    fun clearError() {
        _errorMessage.value = null
    }

    sealed class UiState {
        data object Loading : UiState()
        data class Success(val count: Int) : UiState()
        data class Error(val message: String) : UiState()
    }
}
