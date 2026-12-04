package com.postpole.dozelog.ads

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Reserve-then-collapse: the slot reserves its height while loading and collapses to nothing on failure. */
enum class AdSlotState(val heightDp: Int) {
    /** Not allowed: no request, 0 dp. */
    HIDDEN(0),

    /** Reserves the full height, blank, while the ad loads. */
    LOADING(SLOT_HEIGHT_DP),

    LOADED(SLOT_HEIGHT_DP),

    /** Load failure or no fill: 0 dp, never an empty strip. */
    COLLAPSED(0),
}

/** 50 dp ad area plus the 1 dp top hairline. */
const val SLOT_HEIGHT_DP = 51

/** Whether the slot occupies space, which is when the toolbar and FAB must sit above it. */
val AdSlotState.reservesSpace: Boolean get() = heightDp > 0

/**
 * State machine for one banner slot. [requestCount] is how many ad requests the slot has asked
 * for; the composable creates the ad view (and so makes the request) once per request.
 */
class AdSlotMachine {
    private val _state = MutableStateFlow(AdSlotState.HIDDEN)
    val state: StateFlow<AdSlotState> = _state.asStateFlow()

    var requestCount: Int = 0
        private set

    /** Feed the policy answer. Allowed starts a load from HIDDEN; not allowed hides from any state. */
    fun setAllowed(allowed: Boolean) {
        val current = _state.value
        _state.value = when {
            !allowed -> AdSlotState.HIDDEN
            current == AdSlotState.HIDDEN -> {
                requestCount++
                AdSlotState.LOADING
            }
            else -> current
        }
    }

    fun onAdLoaded() {
        if (_state.value == AdSlotState.LOADING) _state.value = AdSlotState.LOADED
    }

    fun onAdFailed() {
        if (_state.value == AdSlotState.LOADING) _state.value = AdSlotState.COLLAPSED
    }
}
