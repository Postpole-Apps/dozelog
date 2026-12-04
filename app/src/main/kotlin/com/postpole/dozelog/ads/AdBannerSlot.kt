package com.postpole.dozelog.ads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.postpole.dozelog.BuildConfig
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.theme.LocalDozelogColors
import com.postpole.dozelog.ui.theme.Sizes
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class AdBannerViewModel @Inject constructor(val controller: AdsController) : ViewModel()

private fun BannerScreen.adUnitId(): String = when (this) {
    BannerScreen.HISTORY -> BuildConfig.AD_UNIT_BANNER_HISTORY
    BannerScreen.TRENDS -> BuildConfig.AD_UNIT_BANNER_TRENDS
    BannerScreen.GROWTH -> BuildConfig.AD_UNIT_BANNER_GROWTH
}

/** The slot's state as Compose state, driven by [AdSlotMachine]. */
@Stable
class AdBannerSlotHandle internal constructor() {
    /** Bumped once per ad request; the banner view is rebuilt (and requests once) for each value. */
    var requestToken by mutableIntStateOf(0)
        private set

    var state by mutableStateOf(AdSlotState.HIDDEN)
        private set

    private val machine = AdSlotMachine { requestToken++ }

    /** Screens pass `bottomBar` to the scaffold only while this is true, so it lifts 40 dp to 91 dp. */
    val reservesSpace: Boolean get() = state.reservesSpace

    internal fun setAllowed(allowed: Boolean) {
        machine.setAllowed(allowed)
        state = machine.state
    }

    internal fun onLoaded() {
        machine.onLoaded()
        state = machine.state
    }

    internal fun onFailed() {
        machine.onFailed()
        state = machine.state
    }
}

/**
 * Decides whether [screen] may show a banner. Quiet hours are read on every entry and resume, so a
 * banner showing at 20:59 goes away on the next entry or resume after 21:00, never mid-scroll.
 * Everything else (such as buying Remove ads) takes effect at once.
 */
@Composable
fun rememberAdBannerSlot(
    screen: BannerScreen,
    hasContent: Boolean,
    viewModel: AdBannerViewModel = hiltViewModel(),
): AdBannerSlotHandle {
    val controller = viewModel.controller
    val adsState by controller.state.collectAsStateWithLifecycle()
    var evaluatedAt by remember { mutableStateOf(controller.policy.now()) }
    LifecycleResumeEffect(Unit) {
        evaluatedAt = controller.policy.now()
        onPauseOrDispose { }
    }
    val handle = remember { AdBannerSlotHandle() }
    val allowed = controller.policy.bannerAllowed(screen, hasContent, adsState, evaluatedAt)
    LaunchedEffect(allowed) { handle.setAllowed(allowed) }
    return handle
}

/** Draws the slot for [handle]: 0 dp unless it is LOADING or LOADED (51 dp). */
@Composable
fun AdBannerSlot(screen: BannerScreen, handle: AdBannerSlotHandle, modifier: Modifier = Modifier) {
    if (!handle.reservesSpace) return
    val colors = LocalDozelogColors.current
    val description = stringResource(R.string.cd_ad)
    Column(
        modifier
            .fillMaxWidth()
            .height(handle.state.height)
            .background(colors.adSlotContainer)
            .semantics { contentDescription = description },
    ) {
        Box(Modifier.fillMaxWidth().height(Sizes.adSlotHairline).background(colors.adSlotOutline))
        key(handle.requestToken) {
            val context = LocalContext.current
            val widthDp = LocalConfiguration.current.screenWidthDp
            Box(Modifier.fillMaxWidth().height(Sizes.adSlotHeight).clipToBounds()) {
                AndroidView(
                    modifier = Modifier.fillMaxWidth(),
                    factory = {
                        AdView(context).apply {
                            adUnitId = screen.adUnitId()
                            setAdSize(AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, widthDp))
                            adListener = object : AdListener() {
                                override fun onAdLoaded() = handle.onLoaded()
                                override fun onAdFailedToLoad(error: LoadAdError) = handle.onFailed()
                            }
                            loadAd(AdRequestFactory.build())
                        }
                    },
                    onRelease = { it.destroy() },
                )
            }
        }
    }
}

/** The whole slot for a screen that doesn't need to lift its toolbar by itself. */
@Composable
fun AdBannerSlot(screen: BannerScreen, hasContent: Boolean, modifier: Modifier = Modifier) {
    val handle = rememberAdBannerSlot(screen, hasContent)
    AdBannerSlot(screen, handle, modifier)
}
