package com.postpole.dozelog.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.StartGate
import com.postpole.dozelog.data.ThemeMode
import com.postpole.dozelog.telemetry.ScreenName
import com.postpole.dozelog.telemetry.Telemetry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ThemeState(val mode: ThemeMode = ThemeMode.SYSTEM, val dynamicColor: Boolean = true)

/** Activity-level state: theme for [com.postpole.dozelog.ui.theme.DozelogTheme] and screen-view logging. */
@HiltViewModel
class MainViewModel @Inject constructor(
    settings: SettingsRepository,
    private val telemetry: Telemetry,
) : ViewModel() {

    val theme: StateFlow<ThemeState> = combine(settings.themeMode, settings.dynamicColor, ::ThemeState)
        .stateIn(viewModelScope, SharingStarted.Eagerly, ThemeState())

    private val _startDestination = MutableStateFlow<String?>(null)

    /**
     * `setup` until both setup flags are true, else `today`. Read once: it must not flip while the
     * app is running, or the NavHost would be rebuilt when setup finishes.
     */
    val startDestination: StateFlow<String?> = _startDestination.asStateFlow()

    init {
        viewModelScope.launch {
            _startDestination.value = StartGate.startDestination(
                setupComplete = settings.setupComplete.first(),
                adultConfirmed = settings.adultConfirmed.first(),
            )
        }
    }

    /** [route] is the nav route pattern (e.g. `entry/{id}`), never a concrete argument. Unknown routes log nothing. */
    fun onScreen(route: String) {
        screenFor(route)?.let(telemetry::screen)
    }

    companion object {
        private val SCREENS = mapOf(
            Routes.TODAY to ScreenName.TODAY,
            Routes.HISTORY to ScreenName.HISTORY,
            Routes.TRENDS to ScreenName.TRENDS,
            Routes.GROWTH to ScreenName.GROWTH,
            Routes.SETTINGS to ScreenName.SETTINGS,
            Routes.SETUP to ScreenName.SETUP,
            Routes.BABIES to ScreenName.BABIES,
            Routes.PRO to ScreenName.PAYWALL,
            Routes.PRO_PATTERN to ScreenName.PAYWALL,
        )

        fun screenFor(route: String): ScreenName? = SCREENS[route]
    }
}
