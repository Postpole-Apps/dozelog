package com.postpole.dozelog.ads

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.ui.theme.Sizes

/** Reserve-then-collapse: the banner slot never leaves an empty strip behind. */
enum class AdSlotState {
    /** Not allowed. No request, 0 dp. */
    HIDDEN,

    /** Requested; the height is reserved and blank. */
    LOADING,

    /** The ad is showing. */
    LOADED,

    /** The load failed or had no fill. Shrinks to 0 dp. */
    COLLAPSED,
    ;

    /** True when the toolbar and FAB must sit above the slot (91 dp instead of 40 dp). */
    val reservesSpace: Boolean get() = this == LOADING || this == LOADED

    val height: Dp get() = if (reservesSpace) Sizes.adSlotHeight + Sizes.adSlotHairline else 0.dp
}

/**
 * The slot's state machine. [requestAd] runs exactly once each time the slot leaves HIDDEN for LOADING;
 * a hidden slot never requests. Callbacks that arrive after the slot became hidden are ignored.
 */
class AdSlotMachine(private val requestAd: () -> Unit) {
    var state: AdSlotState = AdSlotState.HIDDEN
        private set

    fun setAllowed(allowed: Boolean) {
        if (!allowed) {
            state = AdSlotState.HIDDEN
        } else if (state == AdSlotState.HIDDEN) {
            state = AdSlotState.LOADING
            requestAd()
        }
    }

    fun onLoaded() {
        if (state == AdSlotState.LOADING) state = AdSlotState.LOADED
    }

    fun onFailed() {
        if (state == AdSlotState.LOADING) state = AdSlotState.COLLAPSED
    }
}
