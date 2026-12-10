package com.postpole.dozelog.ui.timer

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.PumpMode
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.data.db.SleepPlace
import com.postpole.dozelog.domain.format.formatTimer
import com.postpole.dozelog.domain.format.spokenMinutes
import com.postpole.dozelog.ui.theme.NumberStyles
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import kotlinx.coroutines.delay
import java.time.Clock

const val TAG_SIDE_LEFT = "timer_side_left"
const val TAG_SIDE_RIGHT = "timer_side_right"
const val TAG_PAUSE = "timer_pause"
const val TAG_STOP = "timer_stop"
const val TAG_START = "timer_start"
const val TAG_HERO = "timer_hero"
const val TAG_PUMP_MODES = "timer_pump_modes"

private const val HERO_FLOOR_SP = 40f
private const val HERO_STEP_SP = 4f
private const val TICK_MS = 1_000L

/** What the timer screens can do. The host wires these to [TimerViewModel]; a test passes no-ops. */
class TimerHandlers(
    val onBack: () -> Unit = {},
    val onTapSide: (Side) -> Unit = {},
    val onStart: () -> Unit = {},
    val onPauseResume: () -> Unit = {},
    val onStop: () -> Unit = {},
    val onPumpMode: (PumpMode) -> Unit = {},
    val onPlace: (SleepPlace?) -> Unit = {},
    val onNote: (String) -> Unit = {},
    val onDiscard: () -> Unit = {},
    val onOpenNotificationSettings: () -> Unit = {},
    val onDismissNotificationCard: () -> Unit = {},
)

/** A request to open a timer screen, from a notification tap. */
data class TimerLaunch(val type: EntryType, val babyId: String)

/** Opens the timer screen for a type and baby. Provided by the nav host; Today's tiles and cards call it. */
val LocalOpenTimer = androidx.compose.runtime.staticCompositionLocalOf<(EntryType, String) -> Unit> { { _, _ -> } }

/** The wall clock, so a test can supply its own. */
val LocalTimerClock = androidx.compose.runtime.staticCompositionLocalOf<Clock> { Clock.systemUTC() }

/** Wall-clock milliseconds, refreshed on the second. Elapsed time is computed from it, never stored. */
@Composable
fun rememberNowMs(): State<Long> {
    val clock = LocalTimerClock.current
    val now = remember { mutableLongStateOf(clock.millis()) }
    LaunchedEffect(clock) {
        while (true) {
            now.longValue = clock.millis()
            delay(TICK_MS - now.longValue % TICK_MS)
        }
    }
    return now
}

/**
 * Owns what the three timer screens share: the clock tick, the permission request, the replace and
 * discard dialogs and the stop sheets. [body] draws the screen. No ad slot and no Pro prompt live here.
 */
@Composable
fun TimerHost(
    type: EntryType,
    onBack: () -> Unit,
    viewModel: TimerViewModel = hiltViewModel(),
    body: @Composable (state: TimerScreenState, nowMs: Long, handlers: TimerHandlers) -> Unit,
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val now by rememberNowMs()
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val currentBack by rememberUpdatedState(onBack)

    LaunchedEffect(viewModel, type) { viewModel.bind(type) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onNotificationsEnabled(NotificationManagerCompat.from(context).areNotificationsEnabled())
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.onNotificationsEnabled(NotificationManagerCompat.from(context).areNotificationsEnabled())
    }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                TimerEvent.Saved -> {
                    haptic.performHapticFeedback(
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackType.Confirm else HapticFeedbackType.LongPress,
                    )
                    currentBack()
                }
                TimerEvent.Closed -> currentBack()
                TimerEvent.RequestNotificationPermission ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    val handlers = TimerHandlers(
        onBack = onBack,
        onTapSide = viewModel::tapSide,
        onStart = viewModel::start,
        onPauseResume = viewModel::pauseResume,
        onStop = viewModel::requestStop,
        onPumpMode = viewModel::setPumpMode,
        onPlace = viewModel::setSleepPlace,
        onNote = viewModel::setSleepNote,
        onDiscard = { confirmDiscard = true },
        onOpenNotificationSettings = { openNotificationSettings(context) },
        onDismissNotificationCard = viewModel::dismissNotificationCard,
    )
    body(state, now, handlers)

    if (state.replace != null) {
        AlertDialog(
            onDismissRequest = viewModel::cancelReplace,
            title = { Text(stringResource(R.string.timer_replace_title)) },
            text = { Text(stringResource(R.string.timer_replace_body)) },
            confirmButton = { TextButton(onClick = viewModel::confirmReplace) { Text(stringResource(R.string.timer_stop_save)) } },
            dismissButton = { TextButton(onClick = viewModel::cancelReplace) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            text = { Text(stringResource(R.string.timer_discard_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    viewModel.discard()
                }) { Text(stringResource(R.string.timer_discard_action)) }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    when (val sheet = state.sheet) {
        null -> Unit
        StopSheet.EndTime -> state.timer?.let { timer ->
            EndTimeSheet(
                startAt = timer.entry.startAt,
                nowMs = viewModel.nowMs(),
                zone = viewModel.zone(),
                env = viewModel.env(),
                onConfirm = viewModel::confirmEndTime,
                onDismiss = viewModel::dismissSheet,
            )
        }
        is StopSheet.PumpVolume -> PumpVolumeSheet(
            unit = state.volumeUnit,
            onSave = { left, right, total -> viewModel.savePump(sheet.endAt, left, right, total) },
            onDismiss = viewModel::dismissSheet,
        )
    }
}

private fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}

/**
 * The shared screen: top bar (back, title, Night dim, overflow), the elapsed time in the top half and
 * [controls] in the bottom half. There is no toolbar, no ad slot and no Pro prompt.
 */
@Composable
fun TimerFrame(
    title: String,
    state: TimerScreenState,
    handlers: TimerHandlers,
    hero: @Composable ColumnScope.() -> Unit,
    controls: @Composable ColumnScope.() -> Unit,
) {
    var dim by rememberSaveable { mutableStateOf(false) }
    NightDimEffect(dim)
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        TimerTopBar(title, dim, { dim = !dim }, state.timer != null, handlers)
        if (state.notificationCard) {
            NotificationDeniedCard(
                handlers.onOpenNotificationSettings,
                handlers.onDismissNotificationCard,
                Modifier.padding(horizontal = Sizes.screenMargin, vertical = Spacing.s),
            )
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = Sizes.screenMargin),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            content = hero,
        )
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = Sizes.screenMargin).padding(bottom = Spacing.l),
            verticalArrangement = Arrangement.spacedBy(Spacing.l, Alignment.Bottom),
            content = controls,
        )
    }
}

@Composable
private fun TimerTopBar(title: String, dim: Boolean, onToggleDim: () -> Unit, hasTimer: Boolean, handlers: TimerHandlers) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().height(Sizes.topAppBar).padding(horizontal = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = handlers.onBack, modifier = Modifier.size(Sizes.touchTargetMin)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
        }
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = Spacing.s),
        )
        NightDimButton(on = dim, onToggle = onToggleDim)
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.size(Sizes.touchTargetMin)) {
                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.cd_timer_more))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.timer_discard)) },
                    enabled = hasTimer,
                    onClick = {
                        menu = false
                        handlers.onDiscard()
                    },
                )
            }
        }
    }
}

/** The elapsed time: one line, 76 sp shrinking to a 40 sp floor, tabular figures, read aloud once a minute. */
@Composable
fun TimerHero(elapsedMs: Long, modifier: Modifier = Modifier) {
    val text = formatTimer(elapsedMs)
    val minutes = spokenMinutes(elapsedMs)
    val resources = LocalContext.current.resources
    val spoken = remember(minutes) {
        resources.getString(R.string.cd_timer_elapsed, resources.getQuantityString(R.plurals.spoken_minutes, minutes, minutes))
    }
    var size by remember(text.length) { mutableStateOf(NumberStyles.timerHero.fontSize.value) }
    Text(
        text = text,
        style = NumberStyles.timerHero.copy(fontSize = size.sp, lineHeight = TextStyle.Default.lineHeight),
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
        maxLines = 1,
        softWrap = false,
        onTextLayout = { if (it.hasVisualOverflow && size > HERO_FLOOR_SP) size = (size - HERO_STEP_SP).coerceAtLeast(HERO_FLOOR_SP) },
        modifier = modifier.fillMaxWidth().testTag(TAG_HERO).clearAndSetSemantics { contentDescription = spoken },
    )
}

/** Pause or Resume: 96 x 96 dp, radius 28, icon and label. */
@Composable
fun PauseButton(paused: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.size(Sizes.timerControl).testTag(TAG_PAUSE),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(Spacing.xs), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, contentDescription = null)
            Text(
                stringResource(if (paused) R.string.timer_resume else R.string.timer_pause),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Stop & save, or Start before the timer runs: 96 dp high, flexible width, tertiary container. */
@Composable
fun BigActionButton(label: String, enabled: Boolean, tag: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = Sizes.timerControl).testTag(tag),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Box(Modifier.padding(horizontal = Spacing.l), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
    }
}

/** "Notifications are off, so the timer only shows inside the app." Dismissal is remembered for 30 days. */
@Composable
fun NotificationDeniedCard(onOpenSettings: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(Sizes.cardPadding), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
            Text(stringResource(R.string.notif_denied_body), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.s), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = onOpenSettings, modifier = Modifier.heightIn(min = Sizes.touchTargetMin)) {
                    Text(stringResource(R.string.notif_open_settings), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = Sizes.touchTargetMin)) {
                    Text(stringResource(R.string.notif_dismiss))
                }
            }
        }
    }
}
