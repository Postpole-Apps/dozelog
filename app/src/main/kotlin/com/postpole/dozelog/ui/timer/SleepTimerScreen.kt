package com.postpole.dozelog.ui.timer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.SleepPlace
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.ui.quicklog.NoteField
import com.postpole.dozelog.ui.theme.Spacing

/** Sleep: Start and Stop & save only (no pause), with optional location chips and a note saved on Stop. */
@Composable
fun SleepTimerScreen(onBack: () -> Unit, viewModel: TimerViewModel = hiltViewModel()) {
    TimerHost(viewModel, onBack) { state, nowMs, nightDim, callbacks, notice ->
        SleepTimerContent(state, nowMs, nightDim, callbacks, notice = notice)
    }
}

private fun placeLabel(place: SleepPlace): Int = when (place) {
    SleepPlace.CRIB -> R.string.sleep_place_crib
    SleepPlace.PRAM -> R.string.sleep_place_pram
    SleepPlace.CARRIER -> R.string.sleep_place_carrier
    SleepPlace.BED -> R.string.sleep_place_bed
    SleepPlace.OTHER -> R.string.sleep_place_other
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SleepTimerContent(
    state: TimerUiState,
    nowMs: Long,
    nightDim: Boolean,
    callbacks: TimerCallbacks,
    modifier: Modifier = Modifier,
    notice: (@Composable () -> Unit)? = null,
) {
    val snapshot = state.snapshot
    var editingNote by rememberSaveable { mutableStateOf(false) }
    TimerFrame(
        title = stringResource(R.string.tile_sleep),
        nightDim = nightDim,
        onNightDimChange = callbacks.onNightDimChange,
        onBack = callbacks.onBack,
        onDiscard = callbacks.onDiscard,
        modifier = modifier,
        notice = notice,
        hero = {
            TimerHero(if (snapshot != null) TimerEngine.elapsedMs(snapshot, nowMs) else 0L)
            if (snapshot != null && TimerEngine.isForgotten(snapshot, nowMs)) StillRunningHint()
        },
        controls = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s), itemVerticalAlignment = Alignment.CenterVertically) {
                SleepPlace.entries.forEach { place ->
                    FilterChip(
                        selected = state.sleepPlace == place,
                        onClick = { callbacks.onSleepPlace(if (state.sleepPlace == place) null else place) },
                        label = { Text(stringResource(placeLabel(place))) },
                    )
                }
            }
            TextButton(onClick = { editingNote = true }) { Text(stringResource(R.string.add_note)) }
            if (snapshot == null) {
                BigActionButton(stringResource(R.string.timer_start), true, callbacks.onStart, TimerTags.START, Modifier.fillMaxWidth())
            } else {
                BigActionButton(stringResource(R.string.timer_stop_save), true, callbacks.onStop, TimerTags.STOP_SAVE, Modifier.fillMaxWidth())
            }
        },
    )
    if (editingNote) {
        AlertDialog(
            onDismissRequest = { editingNote = false },
            title = { Text(stringResource(R.string.sheet_note)) },
            text = { NoteField(state.sleepNote, callbacks.onSleepNote) },
            confirmButton = { TextButton(onClick = { editingNote = false }) { Text(stringResource(R.string.ok)) } },
        )
    }
}
