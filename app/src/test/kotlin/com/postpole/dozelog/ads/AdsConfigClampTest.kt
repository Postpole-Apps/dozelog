package com.postpole.dozelog.ads

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Remote Config can only make the rules stricter. */
class AdsConfigClampTest {
    private class Values(vararg overrides: Pair<String, Any>) : RemoteValues {
        private val map = mutableMapOf<String, Any>(
            AdsConfigKeys.ADS_ENABLED to true,
            AdsConfigKeys.BANNER_ENABLED to true,
            AdsConfigKeys.INTERSTITIAL_ENABLED to true,
            AdsConfigKeys.BLOCK_FIRST_SESSION to true,
            AdsConfigKeys.MIN_INSTALL_DAYS to 3L,
            AdsConfigKeys.MIN_INTERVAL_SEC to 480L,
            AdsConfigKeys.MAX_PER_SESSION to 1L,
            AdsConfigKeys.MAX_PER_DAY to 3L,
            AdsConfigKeys.MAX_CONTENT_RATING to "PG",
        ).apply { putAll(overrides) }

        override fun bool(key: String) = map.getValue(key) as Boolean
        override fun long(key: String) = (map.getValue(key) as Number).toLong()
        override fun string(key: String) = map.getValue(key) as String
    }

    private fun config(vararg overrides: Pair<String, Any>) = AdsConfig.from(Values(*overrides))

    @Test fun noFetch_usesDefaults() {
        assertEquals(AdsConfig.DEFAULTS, AdsConfig.from(null))
        val d = AdsConfig.DEFAULTS
        assertTrue(d.adsEnabled && d.bannerEnabled && d.interstitialEnabled && d.interstitialBlockFirstSession)
        assertEquals(3, d.interstitialMinInstallDays)
        assertEquals(480, d.interstitialMinIntervalSec)
        assertEquals(1, d.interstitialMaxPerSession)
        assertEquals(3, d.interstitialMaxPerDay)
        assertEquals(AdContentRating.PG, d.maxContentRating)
    }

    @Test fun defaultsValuesAreUnchangedByClamping() {
        assertEquals(AdsConfig.DEFAULTS, config())
    }

    @Test fun minInstallDays_isRaisedToThree() {
        assertEquals(3, config(AdsConfigKeys.MIN_INSTALL_DAYS to 1L).interstitialMinInstallDays)
        assertEquals(3, config(AdsConfigKeys.MIN_INSTALL_DAYS to 2L).interstitialMinInstallDays)
        assertEquals(3, config(AdsConfigKeys.MIN_INSTALL_DAYS to 3L).interstitialMinInstallDays)
        assertEquals(4, config(AdsConfigKeys.MIN_INSTALL_DAYS to 4L).interstitialMinInstallDays)
    }

    @Test fun minIntervalSec_isRaisedTo480() {
        assertEquals(480, config(AdsConfigKeys.MIN_INTERVAL_SEC to 60L).interstitialMinIntervalSec)
        assertEquals(480, config(AdsConfigKeys.MIN_INTERVAL_SEC to 479L).interstitialMinIntervalSec)
        assertEquals(480, config(AdsConfigKeys.MIN_INTERVAL_SEC to 480L).interstitialMinIntervalSec)
        assertEquals(900, config(AdsConfigKeys.MIN_INTERVAL_SEC to 900L).interstitialMinIntervalSec)
    }

    @Test fun maxPerSession_isCappedAtOne() {
        assertEquals(1, config(AdsConfigKeys.MAX_PER_SESSION to 5L).interstitialMaxPerSession)
        assertEquals(1, config(AdsConfigKeys.MAX_PER_SESSION to 2L).interstitialMaxPerSession)
        assertEquals(1, config(AdsConfigKeys.MAX_PER_SESSION to 1L).interstitialMaxPerSession)
        assertEquals(0, config(AdsConfigKeys.MAX_PER_SESSION to 0L).interstitialMaxPerSession)
    }

    @Test fun maxPerDay_isCappedAtThree() {
        assertEquals(3, config(AdsConfigKeys.MAX_PER_DAY to 10L).interstitialMaxPerDay)
        assertEquals(3, config(AdsConfigKeys.MAX_PER_DAY to 4L).interstitialMaxPerDay)
        assertEquals(3, config(AdsConfigKeys.MAX_PER_DAY to 3L).interstitialMaxPerDay)
        assertEquals(2, config(AdsConfigKeys.MAX_PER_DAY to 2L).interstitialMaxPerDay)
    }

    @Test fun blockFirstSession_falseIsIgnored() {
        assertTrue(config(AdsConfigKeys.BLOCK_FIRST_SESSION to false).interstitialBlockFirstSession)
    }

    @Test fun contentRating_onlyGOrPg() {
        assertEquals(AdContentRating.PG, config(AdsConfigKeys.MAX_CONTENT_RATING to "MA").maxContentRating)
        assertEquals(AdContentRating.PG, config(AdsConfigKeys.MAX_CONTENT_RATING to "T").maxContentRating)
        assertEquals(AdContentRating.PG, config(AdsConfigKeys.MAX_CONTENT_RATING to "").maxContentRating)
        assertEquals(AdContentRating.PG, config(AdsConfigKeys.MAX_CONTENT_RATING to "PG").maxContentRating)
        assertEquals(AdContentRating.G, config(AdsConfigKeys.MAX_CONTENT_RATING to "G").maxContentRating)
    }

    @Test fun switchesCanTurnAdsOff() {
        assertFalse(config(AdsConfigKeys.ADS_ENABLED to false).adsEnabled)
        assertFalse(config(AdsConfigKeys.BANNER_ENABLED to false).bannerEnabled)
        assertFalse(config(AdsConfigKeys.INTERSTITIAL_ENABLED to false).interstitialEnabled)
    }

    @Test fun unusedFormats_areAlwaysOff() {
        val c = config()
        assertFalse(c.rewardedEnabled)
        assertFalse(c.nativeEnabled)
        assertFalse(c.appOpenEnabled)
    }

    @Test fun defaultsXml_matchesTheCodeDefaults() {
        val xml = File("src/main/res/xml/remote_config_defaults.xml").readText()
        fun value(key: String) = Regex("<key>$key</key><value>([^<]*)</value>").find(xml)!!.groupValues[1]
        val d = AdsConfig.DEFAULTS
        assertEquals(d.adsEnabled.toString(), value(AdsConfigKeys.ADS_ENABLED))
        assertEquals(d.bannerEnabled.toString(), value(AdsConfigKeys.BANNER_ENABLED))
        assertEquals(d.interstitialEnabled.toString(), value(AdsConfigKeys.INTERSTITIAL_ENABLED))
        assertEquals(d.interstitialBlockFirstSession.toString(), value(AdsConfigKeys.BLOCK_FIRST_SESSION))
        assertEquals(d.interstitialMinInstallDays.toString(), value(AdsConfigKeys.MIN_INSTALL_DAYS))
        assertEquals(d.interstitialMinIntervalSec.toString(), value(AdsConfigKeys.MIN_INTERVAL_SEC))
        assertEquals(d.interstitialMaxPerSession.toString(), value(AdsConfigKeys.MAX_PER_SESSION))
        assertEquals(d.interstitialMaxPerDay.toString(), value(AdsConfigKeys.MAX_PER_DAY))
        assertEquals(d.maxContentRating.name, value(AdsConfigKeys.MAX_CONTENT_RATING))
        assertEquals("false", value("ads_rewarded_enabled"))
        assertEquals("false", value("ads_native_enabled"))
        assertEquals("false", value("ads_app_open_enabled"))
    }
}
