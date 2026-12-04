package com.postpole.dozelog.ads

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [ProPromptState] in the `settings` DataStore. It is app state (timestamps, counters and trigger
 * names), never baby data.
 */
@Singleton
class ProPromptStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    val state: Flow<ProPromptState> = dataStore.data.map(::read).distinctUntilChanged()

    /** Reads, transforms and writes the state in one DataStore transaction. */
    suspend fun update(transform: (ProPromptState) -> ProPromptState) {
        dataStore.edit { prefs -> write(prefs, transform(read(prefs))) }
    }

    private fun read(prefs: Preferences): ProPromptState = ProPromptState(
        lastSheetShown = prefs[LAST_SHEET]?.let(Instant::ofEpochMilli),
        lastCardShown = prefs[LAST_CARD]?.let(Instant::ofEpochMilli),
        sheetDismissals = prefs[SHEET_DISMISSALS] ?: 0,
        cardDismissals = ProTrigger.entries.mapNotNull { t ->
            prefs[intPreferencesKey("$PREFIX${t.key}_dismissals")]?.let { t to it }
        }.toMap(),
        cardLastDismissal = ProTrigger.entries.mapNotNull { t ->
            prefs[longPreferencesKey("$PREFIX${t.key}_last_dismissal_ms")]?.let { t to Instant.ofEpochMilli(it) }
        }.toMap(),
        lastHardGate = prefs[LAST_HARD_GATE]?.let(Instant::ofEpochMilli),
        entriesMilestoneDone = prefs[MILESTONE_DONE] ?: false,
        pending = parsePending(prefs[PENDING]),
    )

    private fun write(prefs: androidx.datastore.preferences.core.MutablePreferences, state: ProPromptState) {
        prefs.putOrRemove(LAST_SHEET, state.lastSheetShown?.toEpochMilli())
        prefs.putOrRemove(LAST_CARD, state.lastCardShown?.toEpochMilli())
        prefs[SHEET_DISMISSALS] = state.sheetDismissals
        ProTrigger.entries.forEach { t ->
            prefs.putOrRemove(intPreferencesKey("$PREFIX${t.key}_dismissals"), state.cardDismissals[t])
            prefs.putOrRemove(
                longPreferencesKey("$PREFIX${t.key}_last_dismissal_ms"),
                state.cardLastDismissal[t]?.toEpochMilli(),
            )
        }
        prefs.putOrRemove(LAST_HARD_GATE, state.lastHardGate?.toEpochMilli())
        prefs[MILESTONE_DONE] = state.entriesMilestoneDone
        prefs[PENDING] = state.pending.joinToString(";") {
            "${it.trigger.key}|${it.firedAt.toEpochMilli()}|${it.firedInSession}|${it.screen.name}"
        }
    }

    private fun <T> androidx.datastore.preferences.core.MutablePreferences.putOrRemove(
        key: Preferences.Key<T>,
        value: T?,
    ) {
        if (value == null) remove(key) else this[key] = value
    }

    private fun parsePending(raw: String?): List<PendingPrompt> =
        raw.orEmpty().split(';').filter { it.isNotBlank() }.mapNotNull { item ->
            val parts = item.split('|')
            if (parts.size != 4) return@mapNotNull null
            val trigger = ProTrigger.entries.firstOrNull { it.key == parts[0] } ?: return@mapNotNull null
            val firedAt = parts[1].toLongOrNull()?.let(Instant::ofEpochMilli) ?: return@mapNotNull null
            val session = parts[2].toIntOrNull() ?: return@mapNotNull null
            val screen = PromptScreen.entries.firstOrNull { it.name == parts[3] } ?: return@mapNotNull null
            PendingPrompt(trigger, firedAt, session, screen)
        }

    private companion object {
        const val PREFIX = "pro_prompt_"
        val LAST_SHEET = longPreferencesKey("${PREFIX}last_sheet_ms")
        val LAST_CARD = longPreferencesKey("${PREFIX}last_card_ms")
        val SHEET_DISMISSALS = intPreferencesKey("${PREFIX}sheet_dismissals")
        val LAST_HARD_GATE = longPreferencesKey("${PREFIX}last_hard_gate_ms")
        val MILESTONE_DONE = booleanPreferencesKey("${PREFIX}entries_milestone_done")
        val PENDING = stringPreferencesKey("${PREFIX}pending")
    }
}
