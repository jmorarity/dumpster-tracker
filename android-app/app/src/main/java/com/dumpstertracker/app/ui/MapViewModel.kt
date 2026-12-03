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

    /**
     * Incremented for every refresh attempt. A finishing refresh only publishes
     * its result if it still owns the current generation, so a cancelled job can
     * never overwrite the state of the job that replaced it.
     */
    private var refreshGeneration = 0

    /** True while a refresh owns the UI state; observer emissions are not results. */
    private var refreshActive = false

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
     * Moving re-centres the local radius filter but does not touch the network:
     * the whole dataset is cached anyway, and a GPS fix is not a reason to
     * re-download it.
     */
    fun updateLocation(lat: Double, lng: Double) {
        _currentLocation.value = LatLng(lat, lng)

        if (hasRealFix) {
            // Later fixes only move the observer's centre.
            startObservingDumpsters()
            return
        }

        hasRealFix = true
        // Replace the Seattle placeholder with results centered on the user.
        // This goes through the normal TTL gate so a fresh cache is not re-fetched;
        // loadDumpsterLocations restarts the observer itself.
        loadDumpsterLocations(currentRadiusMiles)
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
                // Only report success outside a refresh; otherwise the UI
                // flashes "N locations" mid-flight. refreshDumpsters publishes
                // the authoritative count when it finishes.
                if (!refreshActive) {
                    _uiState.value = UiState.Success(locations.size)
                }
            }
        }
    }

    /**
     * Start a refresh, superseding any refresh already in flight. The newest
     * generation alone is allowed to publish UI state.
     */
    private fun refreshDumpsters() {
        refreshJob?.cancel()
        val generation = ++refreshGeneration
        refreshActive = true
        _uiState.value = UiState.Loading

        refreshJob = viewModelScope.launch {
            val result = try {
                repository.refreshDumpsters()
            } catch (e: CancellationException) {
                // Superseded by a newer refresh; that one owns the UI state.
                throw e
            }

            // A cancelled job's finally block can still run, so gate on the
            // generation rather than relying on the job's own cancellation.
            if (generation != refreshGeneration) return@launch

            refreshActive = false
            result.exceptionOrNull()?.let { reportRefreshFailure(it) }
                ?: publishRefreshSuccess()
        }
    }

    private fun publishRefreshSuccess() {
        _uiState.value = UiState.Success(_dumpsterLocations.value?.size ?: 0)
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
