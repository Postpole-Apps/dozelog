package com.postpole.dozelog.ui.timer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Brightness4
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.domain.format.formatDuration
import com.postpole.dozelog.domain.format.formatTimerClock
import com.postpole.dozelog.domain.timer.TimerEngine
import com.postpole.dozelog.domain.timer.TimerSnapshot
import com.postpole.dozelog.ui.theme.NumberStyles
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import java.time.Duration

/** Test tags for the timer controls. */
object TimerTags {
    const val NIGHT_DIM = "timer_night_dim"
    const val SIDE_LEFT = "timer_side_left"
    const val SIDE_RIGHT = "timer_side_right"
    const val PAUSE = "timer_pause"
    const val STOP_SAVE = "timer_stop_save"
    const val START = "timer_start"
    const val HERO = "timer_hero"
}

private val ControlShape = RoundedCornerShape(28.dp)
private const val HERO_FLOOR_SP = 40f
private const val HERO_SHRINK = 0.92f
private const val MS_PER_MINUTE = 60_000L

/**
 * The shared timer screen: no toolbar, no ads, no Pro prompts. The top half holds the back arrow, title, Night
 * dim, the overflow menu and the elapsed time; every control sits in the bottom half, within a thumb's reach.
 */
@Composable
fun TimerFrame(
    title: String,
    nightDim: Boolean,
    onNightDimChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier,
    notice: (@Composable () -> Unit)? = null,
    hero: @Composable ColumnScope.() -> Unit,
    controls: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Column(Modifier.weight(1f).fillMaxWidth()) {
            TimerTopBar(title, nightDim, onNightDimChange, onBack, onDiscard)
            if (notice != null) Box(Modifier.padding(horizontal = Sizes.screenMargin)) { notice() }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Sizes.screenMargin),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { hero() }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = Sizes.screenMargin, vertical = Spacing.l),
                verticalArrangement = Arrangement.spacedBy(Spacing.m),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { controls() }
        }
    }
}

@Composable
private fun TimerTopBar(
    title: String,
    nightDim: Boolean,
    onNightDimChange: (Boolean) -> Unit,
    onBack: () -> Unit,
    onDiscard: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        Modifier.statusBarsPadding().fillMaxWidth().heightIn(min = Sizes.topAppBar).padding(horizontal = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.size(Sizes.touchTargetMin)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
        }
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = Spacing.s),
        )
        val stateText = stringResource(if (nightDim) R.string.state_on else R.string.state_off)
        IconButton(
            onClick = { onNightDimChange(!nightDim) },
            modifier = Modifier
                .size(Sizes.touchTargetMin)
                .testTag(TimerTags.NIGHT_DIM)
                .semantics { stateDescription = stateText },
        ) {
            Icon(
                Icons.Outlined.Brightness4,
                contentDescription = stringResource(R.string.cd_night_dim),
                tint = if (nightDim) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box {
            IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(Sizes.touchTargetMin)) {
                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.cd_timer_more))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.timer_discard)) },
                    onClick = {
                        menuOpen = false
                        onDiscard()
                    },
                )
            }
        }
    }
}

/**
 * The elapsed time, 76/80 sp with tabular figures, on one line and shrunk to a 40 sp floor when it does not fit.
 * TalkBack gets it on demand with a description that changes once a minute (never a live region).
 */
@Composable
fun TimerHero(elapsedMs: Long, modifier: Modifier = Modifier) {
    val text = formatTimerClock(elapsedMs)
    val wholeMinutes = elapsedMs.coerceAtLeast(0) / MS_PER_MINUTE
    val description = stringResource(R.string.cd_timer_elapsed, formatDuration(Duration.ofMinutes(wholeMinutes)))
    val base = NumberStyles.timerHero
    var size by remember(text.length) { mutableStateOf(base.fontSize) }
    Text(
        text = text,
        style = base.copy(fontSize = size, lineHeight = (size.value * base.lineHeight.value / base.fontSize.value).sp),
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
        maxLines = 1,
        softWrap = false,
        onTextLayout = { layout ->
            if (layout.didOverflowWidth && size.value > HERO_FLOOR_SP) size = maxOf(HERO_FLOOR_SP, size.value * HERO_SHRINK).sp
        },
        modifier = modifier.fillMaxWidth().testTag(TimerTags.HERO).semantics { contentDescription = description },
    )
}

/** What the Left and Right circles show. */
enum class SideState { RUNNING, PAUSED, STOPPED }

fun sideState(s: TimerSnapshot?, side: Side): SideState = when {
    s == null -> SideState.STOPPED
    TimerEngine.runningSide(s) == side -> SideState.RUNNING
    TimerEngine.isPaused(s) && TimerEngine.lastSide(s) == side -> SideState.PAUSED
    else -> SideState.STOPPED
}

/** A 148 dp circle. The running side is `primaryContainer` with a 3 dp inset `primary` ring. */
@Composable
fun SideButton(
    label: String,
    state: SideState,
    sideMs: Long,
    onClick: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
) {
    val running = state == SideState.RUNNING
    val stateText = stringResource(
        when (state) {
            SideState.RUNNING -> R.string.state_running
            SideState.PAUSED -> R.string.state_paused
            SideState.STOPPED -> R.string.state_stopped
        },
    )
    val minutes = (sideMs.coerceAtLeast(0) / MS_PER_MINUTE).toInt()
    val description = stringResource(
        R.string.cd_side_state, label, stateText, pluralStringResource(R.plurals.minutes_spoken, minutes, minutes),
    )
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (running) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (running) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        border = if (running) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = modifier
            .size(Sizes.timerSideButton)
            .testTag(tag)
            .semantics { contentDescription = description; role = Role.Button },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Pause or Resume: 96 × 96 dp, `surfaceContainerHigh`, radius 28, icon over label. */
@Composable
fun PauseButton(paused: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(if (paused) R.string.timer_resume else R.string.timer_pause)
    val description = stringResource(if (paused) R.string.cd_resume_timer else R.string.cd_pause_timer)
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = ControlShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.size(Sizes.timerControl).testTag(TimerTags.PAUSE).semantics { contentDescription = description; role = Role.Button },
    ) {
        Column(Modifier.padding(Spacing.xs), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, contentDescription = null)
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Stop & save or Start: 96 dp high, as wide as the row allows, `tertiaryContainer`. */
@Composable
fun BigActionButton(label: String, enabled: Boolean, onClick: () -> Unit, tag: String, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = ControlShape,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = modifier.heightIn(min = Sizes.timerControl).testTag(tag).semantics { role = Role.Button },
    ) {
        Box(Modifier.heightIn(min = Sizes.timerControl).padding(horizontal = Spacing.l), contentAlignment = Alignment.Center) {
            Text(label, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Pause (when it applies) next to the big Stop & save / Start button. */
@Composable
fun ControlRow(
    modifier: Modifier = Modifier,
    pause: (@Composable () -> Unit)?,
    action: @Composable (Modifier) -> Unit,
) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.m), verticalAlignment = Alignment.CenterVertically) {
        pause?.invoke()
        action(Modifier.weight(1f))
    }
}
