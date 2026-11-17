package com.mediguard.app.ui.nearby

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mediguard.app.util.LocationHelper
import com.mediguard.app.util.UserLocation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface LocationUiState {
    data object Loading : LocationUiState
    data class Success(val location: UserLocation) : LocationUiState
    data class Unavailable(val reason: String) : LocationUiState
}

class NearbyHealthcareViewModel(application: Application) : AndroidViewModel(application) {

    private val _locationState = MutableStateFlow<LocationUiState>(LocationUiState.Loading)
    val locationState: StateFlow<LocationUiState> = _locationState.asStateFlow()

    var currentLatitude: Double? = null
        private set

    var currentLongitude: Double? = null
        private set

    fun setInitialLocation(latitude: Double?, longitude: Double?) {
        if (latitude != null && longitude != null) {
            currentLatitude = latitude
            currentLongitude = longitude
            _locationState.value = LocationUiState.Success(
                UserLocation(latitude = latitude, longitude = longitude)
            )
        } else {
            // If passed as null, trigger location fetch
            detectLocation(getApplication())
        }
    }

    fun detectLocation(context: Context) {
        viewModelScope.launch {
            _locationState.value = LocationUiState.Loading

            if (!LocationHelper.hasLocationPermission(context)) {
                _locationState.value = LocationUiState.Unavailable("Location permission not granted")
                return@launch
            }

            if (!LocationHelper.isLocationEnabled(context)) {
                _locationState.value = LocationUiState.Unavailable("Device location services are disabled")
                return@launch
            }

            val loc = LocationHelper.getCurrentLocation(context)
            if (loc != null) {
                currentLatitude = loc.latitude
                currentLongitude = loc.longitude
                _locationState.value = LocationUiState.Success(loc)
            } else {
                _locationState.value = LocationUiState.Unavailable("Location temporarily unavailable")
            }
        }
    }
}
