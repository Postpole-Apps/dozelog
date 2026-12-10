package com.postpole.dozelog.ads

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.postpole.dozelog.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Remote Config keys for the automatic Pro prompts. */
object ProPromptConfigKeys {
    const val ENABLED = "pro_auto_prompt_enabled"
    const val MIN_SESSION = "pro_auto_prompt_min_session"
    const val ENTRIES_THRESHOLD = "dz_auto_entries_threshold"
    const val GROWTH_MIN_DAYS = "dz_auto_growth_min_days"
}

/**
 * Pro prompt settings after clamping. Remote Config can only make the rules stricter or switch
 * the prompts off.
 */
data class ProPromptConfig(
    val enabled: Boolean = true,
    val minSession: Int = DEFAULT_MIN_SESSION,
    val entriesThreshold: Int = DEFAULT_ENTRIES_THRESHOLD,
    val growthMinDays: Int = DEFAULT_GROWTH_MIN_DAYS,
) {
    /** Sheets never show before session 3, whatever [minSession] says. */
    val sheetMinSession: Int get() = maxOf(SHEET_SESSION_FLOOR, minSession)

    companion object {
        const val DEFAULT_MIN_SESSION = 3
        const val MIN_SESSION_FLOOR = 2
        const val MIN_SESSION_CEILING = 10
        const val SHEET_SESSION_FLOOR = 3
        const val DEFAULT_ENTRIES_THRESHOLD = 50
        const val ENTRIES_THRESHOLD_MIN = 30
        const val ENTRIES_THRESHOLD_MAX = 100
        const val DEFAULT_GROWTH_MIN_DAYS = 14
        const val GROWTH_MIN_DAYS_MIN = 7
        const val GROWTH_MIN_DAYS_MAX = 30

        /** Distinct days with entries before the Trends card may show. Fixed, no Remote Config key. */
        const val TRENDS_WEEK_DAYS = 7

        val DEFAULTS = ProPromptConfig()

        /** Reads and clamps [values]; null (no fetch yet, or a failure) gives [DEFAULTS]. */
        fun from(values: RemoteValues?): ProPromptConfig {
            if (values == null) return DEFAULTS
            return ProPromptConfig(
                enabled = values.bool(ProPromptConfigKeys.ENABLED),
                minSession = values.long(ProPromptConfigKeys.MIN_SESSION)
                    .coerceIn(MIN_SESSION_FLOOR.toLong(), MIN_SESSION_CEILING.toLong()).toInt(),
                entriesThreshold = values.long(ProPromptConfigKeys.ENTRIES_THRESHOLD)
                    .coerceIn(ENTRIES_THRESHOLD_MIN.toLong(), ENTRIES_THRESHOLD_MAX.toLong()).toInt(),
                growthMinDays = values.long(ProPromptConfigKeys.GROWTH_MIN_DAYS)
                    .coerceIn(GROWTH_MIN_DAYS_MIN.toLong(), GROWTH_MIN_DAYS_MAX.toLong()).toInt(),
            )
        }
    }
}

interface ProPromptConfigSource {
    /** Clamped config; [ProPromptConfig.DEFAULTS] until the first successful fetch and after any failure. */
    val config: StateFlow<ProPromptConfig>

    /** Loads cached values. Safe to call more than once. */
    fun start()
}

/**
 * Reads the Pro prompt keys from Firebase Remote Config. Fetching is done by [RemoteAdsConfigSource];
 * this source only republishes after each activation it can see. Stays on defaults when Firebase
 * isn't configured (no google-services.json).
 */
class RemoteProPromptConfigSource(private val context: Context) : ProPromptConfigSource {
    private val _config = MutableStateFlow(ProPromptConfig.DEFAULTS)
    override val config: StateFlow<ProPromptConfig> = _config.asStateFlow()

    private var started = false

    override fun start() {
        if (started) return
        started = true
        if (FirebaseApp.getApps(context).isEmpty()) return
        val rc = FirebaseRemoteConfig.getInstance()
        rc.setDefaultsAsync(R.xml.remote_config_defaults).addOnCompleteListener {
            publish(rc)
            rc.fetchAndActivate().addOnCompleteListener { fetch -> if (fetch.isSuccessful) publish(rc) }
        }
    }

    private fun publish(rc: FirebaseRemoteConfig) {
        _config.value = ProPromptConfig.from(
            object : RemoteValues {
                override fun bool(key: String) = rc.getBoolean(key)
                override fun long(key: String) = rc.getLong(key)
                override fun string(key: String) = rc.getString(key)
            },
        )
    }
}
