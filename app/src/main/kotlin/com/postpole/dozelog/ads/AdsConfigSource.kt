package com.postpole.dozelog.ads

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.FirebaseRemoteConfigSettings
import com.postpole.dozelog.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** The most mature rating an ad may have. The app never allows more than PG. */
enum class AdContentRating(val wire: String) { G("G"), PG("PG") }

/**
 * Ad rules after Remote Config has been clamped. Remote Config can only make the app stricter than
 * the floors written here, never looser.
 */
data class AdsConfig(
    val adsEnabled: Boolean = true,
    val bannerEnabled: Boolean = true,
    val interstitialEnabled: Boolean = true,
    val blockFirstSession: Boolean = true,
    val minInstallDays: Int = MIN_INSTALL_DAYS,
    val minIntervalSec: Int = MIN_INTERVAL_SEC,
    val maxPerSession: Int = MAX_PER_SESSION,
    val maxPerDay: Int = MAX_PER_DAY,
    val maxContentRating: AdContentRating = AdContentRating.PG,
) {
    companion object {
        const val KEY_ADS_ENABLED = "ads_enabled"
        const val KEY_BANNER_ENABLED = "ads_banner_enabled"
        const val KEY_INTERSTITIAL_ENABLED = "ads_interstitial_enabled"
        const val KEY_BLOCK_FIRST_SESSION = "ads_interstitial_block_first_session"
        const val KEY_MIN_INSTALL_DAYS = "ads_interstitial_min_install_days"
        const val KEY_MIN_INTERVAL_SEC = "ads_interstitial_min_interval_sec"
        const val KEY_MAX_PER_SESSION = "ads_interstitial_max_per_session"
        const val KEY_MAX_PER_DAY = "ads_interstitial_max_per_day"
        const val KEY_MAX_CONTENT_RATING = "ads_max_content_rating"

        const val MIN_INSTALL_DAYS = 3
        const val MIN_INTERVAL_SEC = 480
        const val MAX_PER_SESSION = 1
        const val MAX_PER_DAY = 3

        /**
         * Reads [values] and clamps every key. `ads_rewarded_enabled`, `ads_native_enabled` and
         * `ads_app_open_enabled` are deliberately not read: those formats are unused and always off.
         */
        fun from(values: RemoteValues) = AdsConfig(
            adsEnabled = values.bool(KEY_ADS_ENABLED),
            bannerEnabled = values.bool(KEY_BANNER_ENABLED),
            interstitialEnabled = values.bool(KEY_INTERSTITIAL_ENABLED),
            blockFirstSession = true, // false is ignored
            minInstallDays = values.long(KEY_MIN_INSTALL_DAYS).coerceIn(MIN_INSTALL_DAYS.toLong(), MAX_DAYS).toInt(),
            minIntervalSec = values.long(KEY_MIN_INTERVAL_SEC).coerceIn(MIN_INTERVAL_SEC.toLong(), MAX_DAYS).toInt(),
            maxPerSession = values.long(KEY_MAX_PER_SESSION).coerceIn(0, MAX_PER_SESSION.toLong()).toInt(),
            maxPerDay = values.long(KEY_MAX_PER_DAY).coerceIn(0, MAX_PER_DAY.toLong()).toInt(),
            maxContentRating = if (values.string(KEY_MAX_CONTENT_RATING).trim().uppercase() == AdContentRating.G.wire) {
                AdContentRating.G
            } else {
                AdContentRating.PG
            },
        )

        // Upper bound that keeps the Int conversions safe.
        private const val MAX_DAYS = 1_000_000L
    }
}

/** Raw Remote Config values. Unfetched keys return the in-app default. */
interface RemoteValues {
    fun bool(key: String): Boolean
    fun long(key: String): Long
    fun string(key: String): String

    /** Fetches (respecting the minimum interval) and activates; false if nothing new was activated. */
    suspend fun fetchAndActivate(): Boolean
}

/** Used when this build has no google-services.json: the in-app defaults, never fetched. */
object DefaultRemoteValues : RemoteValues {
    private val defaults = mapOf<String, Any>(
        AdsConfig.KEY_ADS_ENABLED to true,
        AdsConfig.KEY_BANNER_ENABLED to true,
        AdsConfig.KEY_INTERSTITIAL_ENABLED to true,
        AdsConfig.KEY_BLOCK_FIRST_SESSION to true,
        AdsConfig.KEY_MIN_INSTALL_DAYS to AdsConfig.MIN_INSTALL_DAYS.toLong(),
        AdsConfig.KEY_MIN_INTERVAL_SEC to AdsConfig.MIN_INTERVAL_SEC.toLong(),
        AdsConfig.KEY_MAX_PER_SESSION to AdsConfig.MAX_PER_SESSION.toLong(),
        AdsConfig.KEY_MAX_PER_DAY to AdsConfig.MAX_PER_DAY.toLong(),
        AdsConfig.KEY_MAX_CONTENT_RATING to AdContentRating.PG.wire,
    )

    override fun bool(key: String) = defaults[key] as? Boolean ?: false
    override fun long(key: String) = defaults[key] as? Long ?: 0L
    override fun string(key: String) = defaults[key] as? String ?: ""
    override suspend fun fetchAndActivate() = false
}

/** Firebase Remote Config with a 12 h minimum fetch interval and defaults from `remote_config_defaults.xml`. */
class FirebaseRemoteValues(private val config: FirebaseRemoteConfig) : RemoteValues {
    init {
        config.setConfigSettingsAsync(
            FirebaseRemoteConfigSettings.Builder().setMinimumFetchIntervalInSeconds(FETCH_INTERVAL_SEC).build(),
        )
        config.setDefaultsAsync(R.xml.remote_config_defaults)
    }

    override fun bool(key: String) = config.getBoolean(key)
    override fun long(key: String) = config.getLong(key)
    override fun string(key: String) = config.getString(key)

    override suspend fun fetchAndActivate(): Boolean = suspendCancellableCoroutine { cont ->
        config.fetchAndActivate().addOnCompleteListener { task ->
            // A failed fetch keeps the previously activated values (or the defaults).
            if (cont.isActive) cont.resume(task.isSuccessful && task.result == true)
        }
    }

    private companion object {
        const val FETCH_INTERVAL_SEC = 12L * 60 * 60
    }
}

fun createRemoteValues(context: Context): RemoteValues {
    val configured = runCatching { FirebaseApp.getApps(context).isNotEmpty() }.getOrDefault(false)
    return if (configured) FirebaseRemoteValues(FirebaseRemoteConfig.getInstance()) else DefaultRemoteValues
}

/** The current clamped [AdsConfig]: defaults until the first fetch, and again on any fetch failure. */
class AdsConfigSource(
    private val values: RemoteValues,
    private val scope: CoroutineScope,
) {
    private val _config = MutableStateFlow(AdsConfig.from(values))
    val config: StateFlow<AdsConfig> = _config.asStateFlow()

    private var started = false

    /** Fetches once per process; the SDK itself enforces the 12 h minimum interval. */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            try {
                if (values.fetchAndActivate()) _config.value = AdsConfig.from(values)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep the current values.
            }
        }
    }
}
