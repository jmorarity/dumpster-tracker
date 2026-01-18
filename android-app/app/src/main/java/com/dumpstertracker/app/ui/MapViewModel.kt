package com.dumpstertracker.app.ui

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dumpstertracker.app.data.model.DumpsterLocation
import com.dumpstertracker.app.data.repository.DumpsterRepository
import org.maplibre.android.geometry.LatLng
import kotlinx.coroutines.launch

/**
 * ViewModel for the main map screen.
 * Manages location state, data fetching, and UI state.
 */
class MapViewModel : ViewModel() {

    private val repository = DumpsterRepository()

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
    }

    /**
     * Update the user's current location and refresh data.
     */
    fun updateLocation(lat: Double, lng: Double) {
        _currentLocation.value = LatLng(lat, lng)
        loadDumpsterLocations()
    }

    /**
     * Use the default Seattle location.
     */
    fun useDefaultLocation() {
        _currentLocation.value = LatLng(
            DumpsterRepository.SEATTLE_DEFAULT_LAT,
            DumpsterRepository.SEATTLE_DEFAULT_LNG
        )
        loadDumpsterLocations()
    }

    /**
     * Load dumpster locations centered on current location.
     */
    fun loadDumpsterLocations(radiusMiles: Double = DumpsterRepository.DEFAULT_RADIUS_MILES) {
        val center = _currentLocation.value ?: return

        _uiState.value = UiState.Loading

        viewModelScope.launch {
            val result = repository.getDumpsterLocations(
                centerLat = center.latitude,
                centerLng = center.longitude,
                radiusMiles = radiusMiles
            )

            result.fold(
                onSuccess = { locations ->
                    _dumpsterLocations.value = locations
                    _uiState.value = UiState.Success(locations.size)
                    _errorMessage.value = null
                },
                onFailure = { error ->
                    _uiState.value = UiState.Error(error.message ?: "Unknown error")
                    _errorMessage.value = error.message
                }
            )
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
