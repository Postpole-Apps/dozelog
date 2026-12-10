package com.postpole.dozelog.ads

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.postpole.dozelog.telemetry.SurfaceParam
import com.postpole.dozelog.telemetry.TriggerParam
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant

/** The four automatic prompts and nothing else. */
enum class ProTrigger(
    val surface: SurfaceParam,
    /** The value for `pro_prompt_*` events. */
    val param: TriggerParam,
    /** The value for the Pro funnel events (`pro_screen_view`, `purchase_started`, `purchase`). */
    val autoParam: TriggerParam,
) {
    ENTRIES_MILESTONE(SurfaceParam.SHEET, TriggerParam.ENTRIES_MILESTONE, TriggerParam.AUTO_ENTRIES_MILESTONE),
    TRENDS_WEEK_FULL(SurfaceParam.CARD, TriggerParam.TRENDS_WEEK_FULL, TriggerParam.AUTO_TRENDS_WEEK_FULL),
    GROWTH_LOGGED(SurfaceParam.CARD, TriggerParam.GROWTH_LOGGED, TriggerParam.AUTO_GROWTH_LOGGED),
    SECOND_BABY_ADDED(SurfaceParam.CARD, TriggerParam.SECOND_BABY_ADDED, TriggerParam.AUTO_SECOND_BABY_ADDED),
}

enum class PromptScreen { TODAY, TRENDS, GROWTH }

/** A prompt that has fired and is waiting for an allowed rest point on [screen]. */
data class PendingPrompt(
    val trigger: ProTrigger,
    val firedAt: Instant,
    val firedInSession: Int,
    val screen: PromptScreen,
)

/** App state for the prompt caps. This is not baby data. */
data class ProPromptState(
    val lastSheetShown: Instant? = null,
    val lastCardShown: Instant? = null,
    val sheetDismissals: Int = 0,
    val cardDismissals: Map<ProTrigger, Int> = emptyMap(),
    /** When each card trigger was last dismissed or its CTA tapped. */
    val cardLastDismissed: Map<ProTrigger, Instant> = emptyMap(),
    val lastHardGate: Instant? = null,
    val entriesMilestoneDone: Boolean = false,
    val pending: List<PendingPrompt> = emptyList(),
)

/** Persists [ProPromptState] in the `settings` DataStore. */
class ProPromptStore(private val dataStore: DataStore<Preferences>) {
    val state: Flow<ProPromptState> = dataStore.data.map(::read)

    /** Applies [transform] atomically and returns the new state. */
    suspend fun update(transform: (ProPromptState) -> ProPromptState): ProPromptState {
        var result = ProPromptState()
        dataStore.edit {
            result = transform(read(it))
            write(it, result)
        }
        return result
    }

    private fun read(p: Preferences): ProPromptState = ProPromptState(
        lastSheetShown = p[LAST_SHEET]?.let(Instant::ofEpochMilli),
        lastCardShown = p[LAST_CARD]?.let(Instant::ofEpochMilli),
        sheetDismissals = p[SHEET_DISMISSALS] ?: 0,
        cardDismissals = ProTrigger.entries.mapNotNull { t -> p[cardDismissalKey(t)]?.let { t to it } }.toMap(),
        cardLastDismissed = ProTrigger.entries
            .mapNotNull { t -> p[cardLastDismissedKey(t)]?.let { t to Instant.ofEpochMilli(it) } }.toMap(),
        lastHardGate = p[LAST_HARD_GATE]?.let(Instant::ofEpochMilli),
        entriesMilestoneDone = p[MILESTONE_DONE] ?: false,
        pending = parsePending(p[PENDING]),
    )

    private fun write(p: MutablePreferences, s: ProPromptState) {
        setOrRemove(p, LAST_SHEET, s.lastSheetShown?.toEpochMilli())
        setOrRemove(p, LAST_CARD, s.lastCardShown?.toEpochMilli())
        p[SHEET_DISMISSALS] = s.sheetDismissals
        ProTrigger.entries.forEach { t ->
            setOrRemove(p, cardDismissalKey(t), s.cardDismissals[t])
            setOrRemove(p, cardLastDismissedKey(t), s.cardLastDismissed[t]?.toEpochMilli())
        }
        setOrRemove(p, LAST_HARD_GATE, s.lastHardGate?.toEpochMilli())
        p[MILESTONE_DONE] = s.entriesMilestoneDone
        p[PENDING] = s.pending.joinToString(";") {
            listOf(it.trigger.name, it.firedAt.toEpochMilli(), it.firedInSession, it.screen.name).joinToString("|")
        }
    }

    private fun <T> setOrRemove(p: MutablePreferences, key: Preferences.Key<T>, value: T?) {
        if (value == null) p.remove(key) else p[key] = value
    }

    private fun parsePending(raw: String?): List<PendingPrompt> = raw.orEmpty().split(';').mapNotNull { item ->
        val f = item.split('|')
        if (f.size != 4) return@mapNotNull null
        PendingPrompt(
            trigger = ProTrigger.entries.firstOrNull { it.name == f[0] } ?: return@mapNotNull null,
            firedAt = Instant.ofEpochMilli(f[1].toLongOrNull() ?: return@mapNotNull null),
            firedInSession = f[2].toIntOrNull() ?: return@mapNotNull null,
            screen = PromptScreen.entries.firstOrNull { it.name == f[3] } ?: return@mapNotNull null,
        )
    }

    private companion object {
        val LAST_SHEET = longPreferencesKey("pp_last_sheet_ms")
        val LAST_CARD = longPreferencesKey("pp_last_card_ms")
        val SHEET_DISMISSALS = intPreferencesKey("pp_sheet_dismissals")
        val LAST_HARD_GATE = longPreferencesKey("pp_last_hard_gate_ms")
        val MILESTONE_DONE = booleanPreferencesKey("pp_entries_milestone_done")
        val PENDING = stringPreferencesKey("pp_pending")

        fun cardDismissalKey(t: ProTrigger) = intPreferencesKey("pp_card_dismissals_${t.name.lowercase()}")
        fun cardLastDismissedKey(t: ProTrigger) = longPreferencesKey("pp_card_last_dismissed_${t.name.lowercase()}")
    }
}
