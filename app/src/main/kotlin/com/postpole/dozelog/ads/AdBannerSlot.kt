package com.postpole.dozelog.ads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.postpole.dozelog.ui.shell.LocalAdSlotReservation
import com.postpole.dozelog.ui.theme.LocalDozelogColors
import com.postpole.dozelog.ui.theme.Sizes
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class AdsViewModel @Inject constructor(private val controller: AdsController) : ViewModel() {
    val state = controller.state
    val policy: AdsPolicy get() = controller.policy
}

/**
 * Anchored adaptive banner (sound muted app-wide), 51 dp including a 1 dp top hairline. Place it
 * directly above the gesture inset on History, Trends and Growth only.
 *
 * Reserve-then-collapse: HIDDEN (not allowed, no request, 0 dp), LOADING (reserves the height,
 * blank), LOADED, COLLAPSED (failed or no fill, 0 dp). Quiet hours are re-read on every entry and
 * resume, never mid-scroll.
 */
@Composable
fun AdBannerSlot(
    screen: BannerScreen,
    hasContent: Boolean,
    modifier: Modifier = Modifier,
    viewModel: AdsViewModel = hiltViewModel(),
) {
    val adsState by viewModel.state.collectAsStateWithLifecycle()
    val policy = viewModel.policy
    var quiet by remember { mutableStateOf(policy.isQuietNow()) }
    LifecycleResumeEffect(policy) {
        quiet = policy.isQuietNow()
        onPauseOrDispose { }
    }
    val allowed = policy.bannerAllowed(screen, hasContent, adsState, quiet)

    val machine = remember { AdSlotMachine() }
    val slot by machine.state.collectAsStateWithLifecycle()
    LaunchedEffect(allowed) { machine.setAllowed(allowed) }

    // Tell DozelogScaffold whether the slot takes space, so the toolbar and FAB lift (91 dp) or sit at 40 dp.
    val reserve = LocalAdSlotReservation.current
    LaunchedEffect(slot) { reserve(slot.reservesSpace) }
    DisposableEffect(Unit) { onDispose { reserve(false) } }

    if (!slot.reservesSpace) return

    val colors = LocalDozelogColors.current
    val description = stringResource(R.string.cd_ad)
    val context = LocalContext.current
    val widthDp = LocalConfiguration.current.screenWidthDp
    val adSize = remember(widthDp) {
        AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(context, widthDp)
    }
    val unitId = when (screen) {
        BannerScreen.HISTORY -> BuildConfig.AD_UNIT_BANNER_HISTORY
        BannerScreen.TRENDS -> BuildConfig.AD_UNIT_BANNER_TRENDS
        BannerScreen.GROWTH -> BuildConfig.AD_UNIT_BANNER_GROWTH
    }

    Column(
        modifier
            .fillMaxWidth()
            .background(colors.adSlotContainer)
            .semantics { contentDescription = description },
    ) {
        Box(Modifier.fillMaxWidth().height(Sizes.adSlotHairline).background(colors.adSlotOutline))
        Box(Modifier.fillMaxWidth().height(Sizes.adSlotHeight), contentAlignment = Alignment.Center) {
            AndroidView(
                factory = { ctx ->
                    AdView(ctx).apply {
                        setAdSize(adSize)
                        adUnitId = unitId
                        adListener = object : AdListener() {
                            override fun onAdLoaded() = machine.onAdLoaded()

                            override fun onAdFailedToLoad(error: LoadAdError) = machine.onAdFailed()
                        }
                        loadAd(AdRequestFactory.build())
                    }
                },
                onRelease = { it.destroy() },
            )
        }
    }
}
