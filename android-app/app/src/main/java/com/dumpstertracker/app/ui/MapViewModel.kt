package com.dumpstertracker.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.dumpstertracker.app.data.model.DumpsterLocation
import com.dumpstertracker.app.data.repository.CacheUnusableException
import com.dumpstertracker.app.data.repository.DumpsterRepository
import kotlinx.coroutines.CancellationException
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
    private var refreshJob: Job? = null
    private var currentRadiusMiles: Double = DumpsterRepository.DEFAULT_RADIUS_MILES

    /** True while a network refresh is in flight; cache emissions are not a result. */
    private var isRefreshing = false

    /** False until the first real GPS fix replaces the Seattle placeholder. */
    private var hasRealFix = false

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
     * Update the user's current location.
     *
     * The network fetch is deliberately not repeated per fix: the whole dataset
     * is cached anyway, so moving only needs the local radius re-applied.
     */
    fun updateLocation(lat: Double, lng: Double) {
        val isFirstFix = !hasRealFix
        _currentLocation.value = LatLng(lat, lng)

        if (isFirstFix) {
            hasRealFix = true
            // Replace the Seattle placeholder with results centered on the user.
            startObservingDumpsters()
            refreshDumpsters()
        }
    }

    /**
     * Use the default Seattle location.
     */
    fun useDefaultLocation() {
        hasRealFix = false
        _currentLocation.value = LatLng(
            DumpsterRepository.SEATTLE_DEFAULT_LAT,
            DumpsterRepository.SEATTLE_DEFAULT_LNG
        )
        startObservingDumpsters()
    }

    /**
     * Load dumpster locations centered on current location.
     *
     * The cached snapshot is shown immediately and only re-fetched when it has
     * aged out, so relaunching the app doesn't re-download every permit.
     */
    fun loadDumpsterLocations(radiusMiles: Double = DumpsterRepository.DEFAULT_RADIUS_MILES) {
        currentRadiusMiles = radiusMiles
        startObservingDumpsters()

        refreshJob?.cancel()
        viewModelScope.launch {
            if (repository.isCacheStale()) {
                refreshDumpsters()
            }
        }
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
                // Only report success once the refresh that produced these rows
                // finished; otherwise the UI flashes "0 locations" mid-flight.
                if (!isRefreshing) {
                    _uiState.value = UiState.Success(locations.size)
                }
            }
        }
    }

    private fun refreshDumpsters() {
        refreshJob?.cancel()
        _uiState.value = UiState.Loading
        isRefreshing = true
        refreshJob = viewModelScope.launch {
            try {
                val result = repository.refreshDumpsters()
                result.exceptionOrNull()?.let { error ->
                    reportRefreshFailure(error)
                }
            } catch (e: CancellationException) {
                // Superseded by a newer refresh; that one owns the UI state.
                throw e
            } finally {
                isRefreshing = false
            }
        }
    }

    private fun reportRefreshFailure(error: Throwable) {
        val message = error.message ?: "Unknown error"
        _uiState.value = UiState.Error(message)
        // A rejected snapshot is expected occasionally and already logged by the
        // repository; only surface failures the user can actually act on.
        _errorMessage.value = if (error is CacheUnusableException) null else message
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
