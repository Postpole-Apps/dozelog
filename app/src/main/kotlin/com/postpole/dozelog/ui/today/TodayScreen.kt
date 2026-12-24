package com.postpole.dozelog.ui.today

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.TextButton
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.postpole.dozelog.R
import com.postpole.dozelog.ads.PromptScreen
import com.postpole.dozelog.ads.ScreenSignals
import com.postpole.dozelog.domain.format.formatDuration
import com.postpole.dozelog.domain.onboarding.ChecklistStep
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.domain.timer.TimerKind
import com.postpole.dozelog.domain.timer.TimerSnapshot
import com.postpole.dozelog.ui.timer.rememberNowMs
import java.time.Duration
import com.postpole.dozelog.telemetry.TriggerParam
import com.postpole.dozelog.ui.pro.ProPromptCardSlot
import com.postpole.dozelog.ui.pro.ProPromptSheetHost
import com.postpole.dozelog.ui.quicklog.BottleSheet
import com.postpole.dozelog.ui.quicklog.DiaperSheet
import com.postpole.dozelog.ui.quicklog.GrowthEntrySheet
import com.postpole.dozelog.ui.quicklog.NoteSheet
import com.postpole.dozelog.ui.quicklog.SolidsSheet
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Where the automatic Pro prompts show on Today. They are composed only at the rest point (see
 * [TodayScreen]), so a collected `promptFor` always means "a save finished and everything is quiet".
 */
class TodayPromptSlots(
    /** The inline card; sits below the totals card and above the Quick Log tiles. */
    val card: @Composable (modifier: Modifier, signals: ScreenSignals) -> Unit,
    /** Hosts the Pro sheet. */
    val sheet: @Composable (signals: ScreenSignals) -> Unit,
) {
    companion object {
        fun pro(onOpenPro: (TriggerParam) -> Unit) = TodayPromptSlots(
            card = { modifier, signals -> ProPromptCardSlot(PromptScreen.TODAY, onOpenPro, modifier, signals) },
            sheet = { signals -> ProPromptSheetHost(PromptScreen.TODAY, onOpenPro, signals = signals) },
        )
    }
}

/**
 * Today: since chips, totals with the day timeline, the quick-log tiles and their sheets. No ads, no FAB,
 * no banner. After a save it shows "<type> saved" with Undo; once the sheet is fully closed, the snackbar
 * is gone and the keyboard is hidden, it hands over to the Pro prompt slots. Opening Today with no save
 * in between never asks for a prompt.
 */
@Composable
fun TodayScreen(
    contentPadding: PaddingValues,
    onOpenPro: (TriggerParam) -> Unit,
    showProPrompts: Boolean = true,
    onOpenTimer: (TimerKind, String) -> Unit = { _, _ -> },
    backupCard: (@Composable (Modifier) -> Unit)? = null,
    // The Getting started card. It gets the step handler; it is not drawn while the Undo snackbar is up.
    checklistCard: (@Composable (Modifier, (ChecklistStep) -> Unit) -> Unit)? = null,
    onOpenSettings: () -> Unit = {},
    viewModel: TodayViewModel = hiltViewModel(),
    slots: TodayPromptSlots = remember(onOpenPro) { TodayPromptSlots.pro(onOpenPro) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val resources = context.resources
    val currentHaptic by rememberUpdatedState(haptic)

    var sheet by rememberSaveable { mutableStateOf<QuickLog?>(null) }
    var pendingSaves by remember { mutableIntStateOf(0) }
    var savedThisVisit by remember { mutableStateOf(false) }
    var armed by remember { mutableStateOf(false) }
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val snackbarVisible = pendingSaves > 0 || snackbar.currentSnackbarData != null

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                TodayEvent.SaveFailed -> pendingSaves = (pendingSaves - 1).coerceAtLeast(0)
                is TodayEvent.Share -> {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, event.text)
                    }
                    val chooser = Intent.createChooser(send, resources.getString(R.string.share_summary_chooser))
                    try {
                        context.startActivity(chooser)
                    } catch (_: ActivityNotFoundException) {
                        // No app can take text: nothing to do.
                    }
                }
                TodayEvent.NothingToShare -> {
                    val message = resources.getString(R.string.share_nothing_logged)
                    scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        snackbar.showSnackbar(message = message, duration = SnackbarDuration.Short)
                    }
                }
                TodayEvent.ProRequired -> onOpenPro(TriggerParam.SETTINGS)
                is TodayEvent.OpenTimer -> onOpenTimer(event.kind, event.babyId)
                is TodayEvent.Saved -> {
                    savedThisVisit = true
                    currentHaptic.performHapticFeedback(
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackType.Confirm else HapticFeedbackType.LongPress,
                    )
                    val message = resources.getString(R.string.saved_format, resources.getString(event.type.labelRes))
                    val undo = resources.getString(R.string.undo)
                    scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        try {
                            val result = snackbar.showSnackbar(
                                message = message,
                                actionLabel = undo,
                                withDismissAction = false,
                                duration = SnackbarDuration.Short,
                            )
                            if (result == SnackbarResult.ActionPerformed) viewModel.undo(event)
                        } finally {
                            pendingSaves = (pendingSaves - 1).coerceAtLeast(0)
                        }
                    }
                }
            }
        }
    }

    // The rest point: a save finished, the sheet is fully closed, the snackbar is gone, the keyboard is hidden.
    // A new sheet turns it off again until the next save.
    val sheetOpen = sheet != null
    LaunchedEffect(sheetOpen, snackbarVisible, imeVisible, savedThisVisit) {
        if (sheetOpen) {
            armed = false
        } else if (savedThisVisit && !snackbarVisible && !imeVisible) {
            armed = true
        }
    }
    val promptsLive = armed && showProPrompts
    val signals = ScreenSignals(keyboardOpen = imeVisible, undoSnackbarVisible = snackbarVisible)

    Box(Modifier.fillMaxSize()) {
        if (state.loaded) {
            TodayContent(
                state = state,
                contentPadding = contentPadding,
                onTile = { tile ->
                    val kind = tile.timer
                    val babyId = state.baby?.id
                    if (kind != null) {
                        if (babyId != null) onOpenTimer(kind, babyId)
                    } else {
                        sheet = tile
                    }
                },
                onTimerOpen = { onOpenTimer(it.kind, it.babyId) },
                onTimerPause = { viewModel.toggleTimerPause(it.id) },
                onTimerStop = viewModel::stopTimer,
                onShareToday = {
                    viewModel.shareToday(resources.getString(R.string.app_name), resources.getString(R.string.default_baby_name))
                },
                onShareWeek = {
                    viewModel.shareWeek(resources.getString(R.string.app_name), resources.getString(R.string.default_baby_name))
                },
                backupCard = backupCard,
                checklistCard = if (checklistCard != null && !snackbarVisible) ({
                    checklistCard(Modifier) { step ->
                        when (step) {
                            ChecklistStep.FIRST_FEED -> sheet = QuickLog.BOTTLE
                            ChecklistStep.SLEEP_TIMER -> state.baby?.id?.let { onOpenTimer(TimerKind.SLEEP, it) }
                            ChecklistStep.FEED_REMINDER -> onOpenSettings()
                            ChecklistStep.WIDGET -> Unit // Handled by the card itself (Pro hint or Pro screen).
                        }
                    }
                }) else null,
                card =if (promptsLive) ({ slots.card(Modifier.padding(top = Spacing.s), signals) }) else null,
            )
        }
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = (contentPadding.calculateBottomPadding() - Sizes.fabGap / 2).coerceAtLeast(0.dp))
                .padding(horizontal = Sizes.screenMargin),
        )
        if (promptsLive) slots.sheet(signals)

        val env = remember(sheet) { viewModel.env() }
        val onDismiss = { sheet = null }
        val started = { pendingSaves += 1 }
        when (sheet) {
            // The timer tiles open their own screens; they never open a sheet.
            null, QuickLog.BREAST, QuickLog.PUMP, QuickLog.SLEEP -> Unit
            QuickLog.DIAPER -> DiaperSheet(env, onDismiss) { kind, start, note ->
                started()
                viewModel.saveDiaper(kind, start, note)
            }
            QuickLog.BOTTLE -> BottleSheet(
                env, state.units.volume, state.lastBottleMl, onDismiss, recentMl = state.recentBottleMl,
            ) { content, ml, start, note ->
                started()
                viewModel.saveBottle(content, ml, start, note)
            }
            QuickLog.SOLIDS -> SolidsSheet(env, onDismiss) { food, amount, unit, start, note ->
                started()
                viewModel.saveSolids(food, amount, unit, start, note)
            }
            QuickLog.NOTE -> NoteSheet(env, onDismiss) { text, start ->
                started()
                viewModel.saveNote(text, start)
            }
            QuickLog.GROWTH -> GrowthEntrySheet(env, state.units, onDismiss) { date, weight, length, head, note ->
                started()
                viewModel.saveGrowth(date, weight, length, head, note)
            }
        }
    }
}

/** The scrolling content. [card] is the Pro card slot, or null while prompts are not allowed. */
@Composable
fun TodayContent(
    state: TodayState,
    contentPadding: PaddingValues,
    onTile: (QuickLog) -> Unit,
    card: (@Composable () -> Unit)?,
    modifier: Modifier = Modifier,
    onTimerOpen: (TimerSnapshot) -> Unit = {},
    onTimerPause: (TimerSnapshot) -> Unit = {},
    onTimerStop: (TimerSnapshot) -> Unit = {},
    onShareToday: () -> Unit = {},
    onShareWeek: () -> Unit = {},
    backupCard: (@Composable (Modifier) -> Unit)? = null,
    checklistCard: (@Composable () -> Unit)? = null,
) {
    val margin = Modifier.padding(horizontal = Sizes.screenMargin)
    // Only ticks while a timer runs, so a quiet Today never wakes every second.
    val nowMs = if (state.timers.isEmpty()) 0L else rememberNowMs().value
    val runningTiles = state.timers.mapNotNull { timer ->
        QuickLog.entries.firstOrNull { it.timer == timer.kind }?.let { it to formatDuration(Duration.ofMillis(TimerEngine.elapsedMs(timer, nowMs))) }
    }.toMap()
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = Spacing.s, bottom = contentPadding.calculateBottomPadding()),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Spacing.s),
    ) {
        // One card per running timer, above everything else.
        items(state.timers, key = { "timer-${it.id}" }) { timer ->
            TimerCard(
                timer = timer,
                nowMs = nowMs,
                onOpen = { onTimerOpen(timer) },
                onTogglePause = { onTimerPause(timer) },
                onStop = { onTimerStop(timer) },
                modifier = margin,
            )
        }
        // The backup card hides itself (policy and running timers are decided by its view model).
        if (backupCard != null) {
            item(key = "backup-nudge") { backupCard(Modifier) }
        }
        item(key = "chips") { SinceChipsRow(state.chips, margin) }
        item(key = "totals") {
            Column(Modifier.fillMaxWidth()) {
                TotalsCard(state.totals, state.timeline, state.showTimeline, state.units.volume, margin)
                Row(margin, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    TextButton(onClick = onShareToday) { Text(stringResource(R.string.share_today)) }
                    TextButton(onClick = onShareWeek) { Text(stringResource(R.string.share_week)) }
                }
                card?.invoke()
            }
        }
        if (state.firstRun) {
            item(key = "first-run") { FirstRunCard(margin, onLogFirst = { onTile(QuickLog.DIAPER) }) }
        }
        item(key = "quick-log-label") {
            Text(
                stringResource(R.string.quick_log_label).uppercase(Locale.getDefault()),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = margin.padding(top = Spacing.s),
            )
        }
        item(key = "tiles") { QuickLogGrid(QUICK_LOG_TILES, onTile, margin, runningTiles) }
        // Last, so it hiding under the Undo snackbar never moves the tiles above it. It hides itself while a timer runs.
        if (checklistCard != null) {
            item(key = "getting-started") { checklistCard() }
        }
    }
}

@Composable
private fun FirstRunCard(modifier: Modifier, onLogFirst: () -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(Sizes.cardPadding),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(Spacing.xs),
    ) {
        Text(stringResource(R.string.today_empty_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.today_empty_body), style = MaterialTheme.typography.bodyMedium)
        androidx.compose.material3.Button(
            onClick = onLogFirst,
            modifier = Modifier.padding(top = Spacing.s).heightIn(min = Sizes.buttonHeight),
        ) {
            Text(stringResource(R.string.empty_action_log_diaper))
        }
        Text(
            stringResource(R.string.privacy_line),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.s),
        )
        Text(
            stringResource(R.string.disclaimer, stringResource(R.string.app_name)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
