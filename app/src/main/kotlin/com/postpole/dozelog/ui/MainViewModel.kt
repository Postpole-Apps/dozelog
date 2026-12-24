package com.postpole.dozelog.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.data.DatabaseHealth
import com.postpole.dozelog.data.DatabaseState
import com.postpole.dozelog.data.SettingsRepository
import kotlinx.coroutines.launch
import com.postpole.dozelog.data.ThemeMode
import com.postpole.dozelog.telemetry.ScreenName
import com.postpole.dozelog.telemetry.Telemetry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class ThemeState(val mode: ThemeMode = ThemeMode.SYSTEM, val dynamicColor: Boolean = true)

/** Activity-level state: theme for [com.postpole.dozelog.ui.theme.DozelogTheme] and screen-view logging. */
@HiltViewModel
class MainViewModel @Inject constructor(
    private val settings: SettingsRepository,
    private val telemetry: Telemetry,
    private val health: DatabaseHealth,
) : ViewModel() {

    val theme: StateFlow<ThemeState> = combine(settings.themeMode, settings.dynamicColor, ::ThemeState)
        .stateIn(viewModelScope, SharingStarted.Eagerly, ThemeState())

    /** Whether the database opens. Checked once here, off the main thread, before any screen reads data. */
    val databaseState: StateFlow<DatabaseState> = health.state

    init {
        viewModelScope.launch { health.check() }
    }

    /**
     * Read once the database is healthy: `setup` until setup and the adult confirmation are both done, else `today`.
     * Null while loading, and while the recovery screen is showing.
     */
    val startRoute: StateFlow<String?> = flow {
        health.state.first { it == DatabaseState.HEALTHY }
        emit(Routes.startDestination(settings.setupComplete.first(), settings.adultConfirmed.first()))
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** [route] is the nav route pattern (e.g. `entry/{id}`), never a concrete argument. Unknown routes log nothing. */
    fun onScreen(route: String) {
        screenFor(route)?.let(telemetry::screen)
    }

    companion object {
        private val SCREENS = mapOf(
            Routes.SETUP to ScreenName.SETUP,
            Routes.BABIES to ScreenName.BABIES,
            Routes.TODAY to ScreenName.TODAY,
            Routes.HISTORY to ScreenName.HISTORY,
            Routes.TRENDS to ScreenName.TRENDS,
            Routes.GROWTH to ScreenName.GROWTH,
            Routes.SETTINGS to ScreenName.SETTINGS,
            Routes.PRO to ScreenName.PAYWALL,
            Routes.PRO_PATTERN to ScreenName.PAYWALL,
        )

        fun screenFor(route: String): ScreenName? = SCREENS[route]
    }
}
