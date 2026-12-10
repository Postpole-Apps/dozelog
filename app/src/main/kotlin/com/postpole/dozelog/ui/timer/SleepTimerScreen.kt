package com.postpole.dozelog.ui.timer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.SleepPlace
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.ui.quicklog.MAX_NOTE_CHARS
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing

/** The sleep timer for one baby: route `timer/sleep/{babyId}`. Start and Stop only, no pause. */
@Composable
fun SleepTimerScreen(onBack: () -> Unit, viewModel: TimerViewModel = androidx.hilt.navigation.compose.hiltViewModel()) {
    TimerHost(EntryType.SLEEP, onBack, viewModel) { state, now, handlers -> SleepTimerContent(state, now, handlers) }
}

private val PLACES = listOf(
    SleepPlace.CRIB to R.string.sleep_place_crib,
    SleepPlace.PRAM to R.string.sleep_place_pram,
    SleepPlace.CARRIER to R.string.sleep_place_carrier,
    SleepPlace.BED to R.string.sleep_place_bed,
    SleepPlace.OTHER to R.string.sleep_place_other,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SleepTimerContent(state: TimerScreenState, nowMs: Long, handlers: TimerHandlers) {
    val timer = state.timer
    val snapshot = timer?.let { TimerEngine.snapshot(it, nowMs) }
    var noteOpen by rememberSaveable { mutableStateOf(false) }
    TimerFrame(
        title = stringResource(R.string.tile_sleep),
        state = state,
        handlers = handlers,
        hero = {
            TimerHero(snapshot?.elapsedMs ?: 0L)
            if (snapshot?.hint == true) {
                Text(stringResource(R.string.timer_still_running), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
        },
        controls = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                PLACES.forEach { (place, label) ->
                    FilterChip(
                        selected = state.sleepPlace == place,
                        onClick = { handlers.onPlace(if (state.sleepPlace == place) null else place) },
                        label = { Text(stringResource(label)) },
                        modifier = Modifier.heightIn(min = Sizes.touchTargetMin),
                    )
                }
            }
            if (noteOpen) {
                OutlinedTextField(
                    value = state.sleepNote,
                    onValueChange = { handlers.onNote(it.take(MAX_NOTE_CHARS)) },
                    label = { Text(stringResource(R.string.note_label)) },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                TextButton(onClick = { noteOpen = true }, modifier = Modifier.heightIn(min = Sizes.touchTargetMin)) {
                    Text(stringResource(R.string.add_note))
                }
            }
            if (timer == null) {
                BigActionButton(stringResource(R.string.timer_start), true, TAG_START, handlers.onStart, Modifier.fillMaxWidth())
            } else {
                BigActionButton(stringResource(R.string.timer_stop_save), true, TAG_STOP, handlers.onStop, Modifier.fillMaxWidth())
            }
        },
    )
}
