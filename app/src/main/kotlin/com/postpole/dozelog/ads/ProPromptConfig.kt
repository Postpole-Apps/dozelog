package com.postpole.dozelog.ads

import kotlinx.coroutines.flow.StateFlow

/** Remote Config keys for the automatic Pro prompts. */
object ProPromptConfigKeys {
    const val ENABLED = "pro_auto_prompt_enabled"
    const val MIN_SESSION = "pro_auto_prompt_min_session"
    const val ENTRIES_THRESHOLD = "dz_auto_entries_threshold"
    const val GROWTH_MIN_DAYS = "dz_auto_growth_min_days"
}

/**
 * Pro prompt settings after clamping. Remote Config can only make the rules stricter or switch
 * the prompts off, never looser than the hard-coded floors.
 */
data class ProPromptConfig(
    val enabled: Boolean = true,
    /** Clamped to 2..10; sheets additionally never show before [SHEET_SESSION_FLOOR]. */
    val minSession: Int = DEFAULT_MIN_SESSION,
    val entriesThreshold: Int = DEFAULT_ENTRIES_THRESHOLD,
    val growthMinDays: Int = DEFAULT_GROWTH_MIN_DAYS,
) {
    /** Earliest session in which a sheet may show. */
    val sheetMinSession: Int get() = maxOf(SHEET_SESSION_FLOOR, minSession)

    companion object {
        const val CARD_SESSION_FLOOR = 2
        const val SHEET_SESSION_FLOOR = 3
        const val DEFAULT_MIN_SESSION = 3
        const val DEFAULT_ENTRIES_THRESHOLD = 50
        const val DEFAULT_GROWTH_MIN_DAYS = 14

        val DEFAULTS = ProPromptConfig()

        /** Reads and clamps [values]; null (no fetch yet, or a failure) gives [DEFAULTS]. */
        fun from(values: RemoteValues?): ProPromptConfig {
            if (values == null) return DEFAULTS
            return ProPromptConfig(
                enabled = values.bool(ProPromptConfigKeys.ENABLED),
                minSession = values.long(ProPromptConfigKeys.MIN_SESSION).coerceIn(2L, 10L).toInt(),
                entriesThreshold = values.long(ProPromptConfigKeys.ENTRIES_THRESHOLD).coerceIn(30L, 100L).toInt(),
                growthMinDays = values.long(ProPromptConfigKeys.GROWTH_MIN_DAYS).coerceIn(7L, 30L).toInt(),
            )
        }
    }
}

/** Clamped Pro prompt settings; [ProPromptConfig.DEFAULTS] until the first successful fetch. */
interface ProPromptConfigSource {
    val proPromptConfig: StateFlow<ProPromptConfig>
}
