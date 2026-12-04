package com.postpole.dozelog.ads

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Remote Config values. The [overrides] only show once a fetch has activated them (or at once with
 * [activated]); until then, and for any key not set, the in-app default is returned.
 */
private class FakeRemoteValues(
    private val overrides: Map<String, Any> = emptyMap(),
    activated: Boolean = true,
    private val fetchResult: () -> Boolean = { true },
) : RemoteValues {
    @Volatile private var live = activated
    private fun value(key: String): Any? = if (live) overrides[key] else null
    override fun bool(key: String) = value(key) as? Boolean ?: DefaultRemoteValues.bool(key)
    override fun long(key: String) = (value(key) as? Number)?.toLong() ?: DefaultRemoteValues.long(key)
    override fun string(key: String) = value(key) as? String ?: DefaultRemoteValues.string(key)
    override suspend fun fetchAndActivate(): Boolean = fetchResult().also { if (it) live = true }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AdsConfigClampTest {
    private fun config(vararg values: Pair<String, Any>) = AdsConfig.from(FakeRemoteValues(mapOf(*values)))

    @Test fun noFetch_usesTheDefaults() {
        assertEquals(AdsConfig(), AdsConfig.from(FakeRemoteValues()))
        assertEquals(
            AdsConfig(
                adsEnabled = true, bannerEnabled = true, interstitialEnabled = true, blockFirstSession = true,
                minInstallDays = 3, minIntervalSec = 480, maxPerSession = 1, maxPerDay = 3,
                maxContentRating = AdContentRating.PG,
            ),
            AdsConfig(),
        )
    }

    @Test fun minInstallDays_hasAFloorOfThree() {
        assertEquals(3, config(AdsConfig.KEY_MIN_INSTALL_DAYS to 1L).minInstallDays)
        assertEquals(3, config(AdsConfig.KEY_MIN_INSTALL_DAYS to 3L).minInstallDays)
        assertEquals(4, config(AdsConfig.KEY_MIN_INSTALL_DAYS to 4L).minInstallDays)
    }

    @Test fun minIntervalSec_hasAFloorOf480() {
        assertEquals(480, config(AdsConfig.KEY_MIN_INTERVAL_SEC to 60L).minIntervalSec)
        assertEquals(480, config(AdsConfig.KEY_MIN_INTERVAL_SEC to 479L).minIntervalSec)
        assertEquals(480, config(AdsConfig.KEY_MIN_INTERVAL_SEC to 480L).minIntervalSec)
        assertEquals(481, config(AdsConfig.KEY_MIN_INTERVAL_SEC to 481L).minIntervalSec)
    }

    @Test fun maxPerSession_isCappedAtOne() {
        assertEquals(1, config(AdsConfig.KEY_MAX_PER_SESSION to 5L).maxPerSession)
        assertEquals(1, config(AdsConfig.KEY_MAX_PER_SESSION to 2L).maxPerSession)
        assertEquals(1, config(AdsConfig.KEY_MAX_PER_SESSION to 1L).maxPerSession)
        assertEquals(0, config(AdsConfig.KEY_MAX_PER_SESSION to 0L).maxPerSession)
    }

    @Test fun maxPerDay_isCappedAtThree() {
        assertEquals(3, config(AdsConfig.KEY_MAX_PER_DAY to 10L).maxPerDay)
        assertEquals(3, config(AdsConfig.KEY_MAX_PER_DAY to 4L).maxPerDay)
        assertEquals(3, config(AdsConfig.KEY_MAX_PER_DAY to 3L).maxPerDay)
        assertEquals(2, config(AdsConfig.KEY_MAX_PER_DAY to 2L).maxPerDay)
    }

    @Test fun blockFirstSession_falseIsIgnored() {
        assertEquals(true, config(AdsConfig.KEY_BLOCK_FIRST_SESSION to false).blockFirstSession)
    }

    @Test fun contentRating_onlyGOrPG() {
        assertEquals(AdContentRating.PG, config(AdsConfig.KEY_MAX_CONTENT_RATING to "MA").maxContentRating)
        assertEquals(AdContentRating.PG, config(AdsConfig.KEY_MAX_CONTENT_RATING to "T").maxContentRating)
        assertEquals(AdContentRating.PG, config(AdsConfig.KEY_MAX_CONTENT_RATING to "").maxContentRating)
        assertEquals(AdContentRating.PG, config(AdsConfig.KEY_MAX_CONTENT_RATING to "PG").maxContentRating)
        assertEquals(AdContentRating.G, config(AdsConfig.KEY_MAX_CONTENT_RATING to "G").maxContentRating)
    }

    @Test fun switches_canOnlyTurnThingsOff() {
        val off = config(
            AdsConfig.KEY_ADS_ENABLED to false,
            AdsConfig.KEY_BANNER_ENABLED to false,
            AdsConfig.KEY_INTERSTITIAL_ENABLED to false,
        )
        assertEquals(false, off.adsEnabled)
        assertEquals(false, off.bannerEnabled)
        assertEquals(false, off.interstitialEnabled)
    }

    @Test fun unusedFormats_areNeverEnabledByRemoteConfig() {
        // The config has no field for rewarded, native or app-open: the keys cannot switch them on.
        val names = AdsConfig::class.java.declaredFields.map { it.name.lowercase() }
        assertEquals(emptyList<String>(), names.filter { "rewarded" in it || "native" in it || "appopen" in it })
    }

    @Test fun source_usesDefaultsUntilAFetchSucceeds() = runTest {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler))
        val values = FakeRemoteValues(mapOf(AdsConfig.KEY_BANNER_ENABLED to false), activated = false)
        val source = AdsConfigSource(values, scope)
        assertEquals(true, source.config.value.bannerEnabled)
        source.start()
        advanceUntilIdle()
        assertEquals(false, source.config.value.bannerEnabled)
    }

    @Test fun source_keepsDefaultsWhenTheFetchFails() = runTest {
        val scope = CoroutineScope(StandardTestDispatcher(testScheduler))
        val failing = FakeRemoteValues(
            mapOf(AdsConfig.KEY_BANNER_ENABLED to false), activated = false, fetchResult = { error("offline") },
        )
        val source = AdsConfigSource(failing, scope)
        source.start()
        advanceUntilIdle()
        assertEquals(AdsConfig(), source.config.value)

        val notActivated = AdsConfigSource(FakeRemoteValues(fetchResult = { false }), scope)
        notActivated.start()
        advanceUntilIdle()
        assertEquals(AdsConfig(), notActivated.config.value)
    }
}
