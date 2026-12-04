package com.postpole.dozelog.ads

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings
import com.postpole.dozelog.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Highest content rating we allow. RC may only tighten from PG to G. */
enum class AdContentRating { G, PG }

/** Remote Config keys for ads. */
object AdsConfigKeys {
    const val ADS_ENABLED = "ads_enabled"
    const val BANNER_ENABLED = "ads_banner_enabled"
    const val INTERSTITIAL_ENABLED = "ads_interstitial_enabled"
    const val BLOCK_FIRST_SESSION = "ads_interstitial_block_first_session"
    const val MIN_INSTALL_DAYS = "ads_interstitial_min_install_days"
    const val MIN_INTERVAL_SEC = "ads_interstitial_min_interval_sec"
    const val MAX_PER_SESSION = "ads_interstitial_max_per_session"
    const val MAX_PER_DAY = "ads_interstitial_max_per_day"
    const val MAX_CONTENT_RATING = "ads_max_content_rating"
}

/** Raw values as Remote Config reports them (the defaults XML until the first fetch). */
interface RemoteValues {
    fun bool(key: String): Boolean
    fun long(key: String): Long
    fun string(key: String): String
}

/**
 * Ads settings after clamping: Remote Config can only make the rules stricter, never looser.
 * Rewarded, native and app-open ads are not used and are always off.
 */
data class AdsConfig(
    val adsEnabled: Boolean = true,
    val bannerEnabled: Boolean = true,
    val interstitialEnabled: Boolean = true,
    val interstitialBlockFirstSession: Boolean = true,
    val interstitialMinInstallDays: Int = MIN_INSTALL_DAYS_FLOOR,
    val interstitialMinIntervalSec: Int = MIN_INTERVAL_SEC_FLOOR,
    val interstitialMaxPerSession: Int = MAX_PER_SESSION_CEILING,
    val interstitialMaxPerDay: Int = MAX_PER_DAY_CEILING,
    val maxContentRating: AdContentRating = AdContentRating.PG,
) {
    val rewardedEnabled: Boolean get() = false
    val nativeEnabled: Boolean get() = false
    val appOpenEnabled: Boolean get() = false

    companion object {
        const val MIN_INSTALL_DAYS_FLOOR = 3
        const val MIN_INTERVAL_SEC_FLOOR = 480
        const val MAX_PER_SESSION_CEILING = 1
        const val MAX_PER_DAY_CEILING = 3

        val DEFAULTS = AdsConfig()

        /** Reads and clamps [values]; null (no fetch yet, or a failure) gives [DEFAULTS]. */
        fun from(values: RemoteValues?): AdsConfig {
            if (values == null) return DEFAULTS
            return AdsConfig(
                adsEnabled = values.bool(AdsConfigKeys.ADS_ENABLED),
                bannerEnabled = values.bool(AdsConfigKeys.BANNER_ENABLED),
                interstitialEnabled = values.bool(AdsConfigKeys.INTERSTITIAL_ENABLED),
                // false is ignored: the first session never shows an interstitial.
                interstitialBlockFirstSession = true,
                interstitialMinInstallDays = values.long(AdsConfigKeys.MIN_INSTALL_DAYS)
                    .coerceIn(MIN_INSTALL_DAYS_FLOOR.toLong(), Int.MAX_VALUE.toLong()).toInt(),
                interstitialMinIntervalSec = values.long(AdsConfigKeys.MIN_INTERVAL_SEC)
                    .coerceIn(MIN_INTERVAL_SEC_FLOOR.toLong(), Int.MAX_VALUE.toLong()).toInt(),
                interstitialMaxPerSession = values.long(AdsConfigKeys.MAX_PER_SESSION)
                    .coerceIn(0L, MAX_PER_SESSION_CEILING.toLong()).toInt(),
                interstitialMaxPerDay = values.long(AdsConfigKeys.MAX_PER_DAY)
                    .coerceIn(0L, MAX_PER_DAY_CEILING.toLong()).toInt(),
                maxContentRating = if (values.string(AdsConfigKeys.MAX_CONTENT_RATING) == "G") {
                    AdContentRating.G
                } else {
                    AdContentRating.PG
                },
            )
        }
    }
}

interface AdsConfigSource {
    /** Clamped config; [AdsConfig.DEFAULTS] until the first successful fetch and after any failure. */
    val config: StateFlow<AdsConfig>

    /** Loads cached values and fetches (at most every 12 h). Safe to call more than once. */
    fun start()
}

/** Firebase Remote Config backed source. Stays on defaults when Firebase isn't configured (no google-services.json). */
class RemoteAdsConfigSource(private val context: Context) : AdsConfigSource, ProPromptConfigSource {
    private val _config = MutableStateFlow(AdsConfig.DEFAULTS)
    override val config: StateFlow<AdsConfig> = _config.asStateFlow()

    private val _proPromptConfig = MutableStateFlow(ProPromptConfig.DEFAULTS)
    override val proPromptConfig: StateFlow<ProPromptConfig> = _proPromptConfig.asStateFlow()

    private var started = false

    override fun start() {
        if (started) return
        started = true
        if (FirebaseApp.getApps(context).isEmpty()) return
        val rc = FirebaseRemoteConfig.getInstance()
        rc.setConfigSettingsAsync(
            FirebaseRemoteConfigSettings.Builder().setMinimumFetchIntervalInSeconds(MIN_FETCH_INTERVAL_SEC).build(),
        )
        rc.setDefaultsAsync(R.xml.remote_config_defaults).addOnCompleteListener {
            // Anything activated by an earlier fetch (or the defaults) is available right away.
            publish(rc)
            rc.fetchAndActivate().addOnCompleteListener { fetch -> if (fetch.isSuccessful) publish(rc) }
        }
    }

    private fun publish(rc: FirebaseRemoteConfig) {
        val values = object : RemoteValues {
            override fun bool(key: String) = rc.getBoolean(key)
            override fun long(key: String) = rc.getLong(key)
            override fun string(key: String) = rc.getString(key)
        }
        _config.value = AdsConfig.from(values)
        _proPromptConfig.value = ProPromptConfig.from(values)
    }

    private companion object {
        const val MIN_FETCH_INTERVAL_SEC = 12L * 60 * 60
    }
}
