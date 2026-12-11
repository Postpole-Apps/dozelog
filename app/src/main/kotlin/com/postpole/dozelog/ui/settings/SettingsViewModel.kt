package com.postpole.dozelog.ui.settings

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.ads.ConsentManager
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.data.SettingsRepository
import com.postpole.dozelog.data.ThemeMode
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.AllowedParam
import com.postpole.dozelog.telemetry.LimitParam
import com.postpole.dozelog.telemetry.Telemetry
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** One-shot results shown as a snackbar. */
sealed interface SettingsEvent {
    data object RestoreChecked : SettingsEvent
    data object RestoreFailed : SettingsEvent
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val billing: BillingRepository,
    private val settings: SettingsRepository,
    private val consent: ConsentManager,
    private val telemetry: Telemetry,
) : ViewModel() {
    /** A free user tapped "PDF report": count the hit (no baby data), the screen then opens the Pro sheet. */
    fun onPdfLocked() {
        telemetry.log(AllowedEvent.FREE_LIMIT_HIT, mapOf(AllowedParam.LIMIT to LimitParam.PDF))
    }

    val isPro: StateFlow<Boolean> = billing.isPro

    /** True only when UMP says a privacy options entry point is required. */
    val privacyOptionsRequired: StateFlow<Boolean> = consent.privacyOptionsRequired

    fun showPrivacyOptions(activity: Activity) = consent.showPrivacyOptions(activity)

    val themeMode: StateFlow<ThemeMode> = settings.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ThemeMode.SYSTEM)
    val dynamicColor: StateFlow<Boolean> = settings.dynamicColor
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _events = Channel<SettingsEvent>(Channel.BUFFERED)
    val events: Flow<SettingsEvent> = _events.receiveAsFlow()

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settings.setThemeMode(mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { settings.setDynamicColor(enabled) }
    }

    fun restore() {
        viewModelScope.launch {
            _events.trySend(if (billing.restore()) SettingsEvent.RestoreChecked else SettingsEvent.RestoreFailed)
        }
    }
}
