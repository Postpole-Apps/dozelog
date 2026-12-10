package com.postpole.dozelog.ui.today

import android.os.Build
import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.postpole.dozelog.R
import com.postpole.dozelog.ads.PromptScreen
import com.postpole.dozelog.ads.ScreenSignals
import com.postpole.dozelog.telemetry.TriggerParam
import com.postpole.dozelog.ui.pro.ProPromptCardSlot
import com.postpole.dozelog.ui.pro.ProPromptSheetHost
import com.postpole.dozelog.ui.pro.ProPromptViewModel
import com.postpole.dozelog.ui.quicklog.BottleSheet
import com.postpole.dozelog.ui.quicklog.DiaperSheet
import com.postpole.dozelog.ui.quicklog.GrowthEntrySheet
import com.postpole.dozelog.ui.quicklog.NoteSheet
import com.postpole.dozelog.ui.quicklog.QuickLogKind
import com.postpole.dozelog.ui.quicklog.QuickLogRequest
import com.postpole.dozelog.ui.quicklog.SavedRow
import com.postpole.dozelog.ui.quicklog.SolidsSheet
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import kotlinx.coroutines.launch
import java.time.ZoneId

/** Test tags, so tests can check the order of the blocks on Today. */
const val TODAY_TOTALS_TAG = "today_totals"
const val TODAY_CARD_SLOT_TAG = "today_card_slot"
const val TODAY_FIRST_RUN_TAG = "today_first_run"

/**
 * Today: the baby switcher, since chips, totals, the Pro card slot and the quick-log tiles. There is
 * no FAB and no ad here, and none on a sheet.
 *
 * The Pro prompt only gets a say at a rest point: after a save, once the sheet is closed, the Undo
 * snackbar is gone and the keyboard is hidden. Until a save has happened here, `promptFor` is not
 * even collected, so opening Today never asks for a prompt.
 */
@Composable
fun TodayScreen(
    contentPadding: PaddingValues,
    onOpenSettings: () -> Unit,
    onOpenBabies: () -> Unit,
    onOpenPro: (TriggerParam) -> Unit,
    modifier: Modifier = Modifier,
    showProPrompts: Boolean = true,
    viewModel: TodayViewModel = hiltViewModel(),
    promptViewModel: ProPromptViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val is24Hour = DateFormat.is24HourFormat(context)
    val zone = viewModel.zoneId

    var sheet by rememberSaveable { mutableStateOf<QuickLogKind?>(null) }
    // True once something was saved on this visit. Reset when Today leaves the screen.
    var armed by remember { mutableStateOf(false) }
    // Snackbars that are queued or showing. Counted from the moment of the save, with no gap.
    var snackbars by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    val snackbarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    fun afterSave(row: SavedRow) {
        saving = false
        armed = true
        sheet = null
        snackbars++
        haptics.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) HapticFeedbackType.Confirm else HapticFeedbackType.LongPress,
        )
        val message = context.getString(R.string.saved_format, context.getString(entryTypeLabel(row.kind)))
        val undo = context.getString(R.string.undo)
        scope.launch {
            try {
                snackbarHost.currentSnackbarData?.dismiss()
                val result = snackbarHost.showSnackbar(message, undo, duration = SnackbarDuration.Short)
                if (result == SnackbarResult.ActionPerformed) viewModel.undo(row)
            } finally {
                snackbars--
            }
        }
    }

    fun submit(request: QuickLogRequest) {
        if (saving) return
        saving = true
        viewModel.save(request, ::afterSave)
    }

    val signals = ScreenSignals(keyboardOpen = imeVisible || sheet != null, undoSnackbarVisible = snackbars > 0)

    Box(modifier.fillMaxSize()) {
        TodayContent(
            state = state,
            zone = zone,
            is24Hour = is24Hour,
            bottomPadding = contentPadding.calculateBottomPadding(),
            onOpenSettings = onOpenSettings,
            onSelectBaby = viewModel::selectBaby,
            onManageBabies = onOpenBabies,
            onOpenSheet = { sheet = it },
            cardSlot = {
                if (showProPrompts && armed) {
                    ProPromptCardSlot(
                        screen = PromptScreen.TODAY,
                        onOpenPro = onOpenPro,
                        modifier = Modifier.testTag(TODAY_CARD_SLOT_TAG).padding(bottom = Spacing.m),
                        signals = signals,
                        viewModel = promptViewModel,
                    )
                }
            },
        )
        // 8 dp above the floating toolbar, which sits 16 dp below the content's bottom padding.
        SnackbarHost(
            snackbarHost,
            Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = Sizes.screenMargin)
                .padding(bottom = (contentPadding.calculateBottomPadding() - SNACKBAR_LIFT).coerceAtLeast(0.dp)),
        )
    }

    if (showProPrompts && armed) {
        ProPromptSheetHost(
            screen = PromptScreen.TODAY,
            onOpenPro = onOpenPro,
            signals = signals,
            viewModel = promptViewModel,
        )
    }

    val dismiss = { sheet = null }
    when (sheet) {
        QuickLogKind.DIAPER -> DiaperSheet(viewModel::now, zone, is24Hour, ::submit, dismiss)
        QuickLogKind.BOTTLE -> BottleSheet(state.units.volume, state.lastBottleMl, viewModel::now, zone, is24Hour, ::submit, dismiss)
        QuickLogKind.SOLIDS -> SolidsSheet(viewModel::now, zone, is24Hour, ::submit, dismiss)
        QuickLogKind.NOTE -> NoteSheet(viewModel::now, zone, is24Hour, ::submit, dismiss)
        QuickLogKind.GROWTH -> GrowthEntrySheet(state.units, state.today, zone, ::submit, dismiss)
        null -> Unit
    }
}

private val SNACKBAR_LIFT: Dp = 8.dp

private fun entryTypeLabel(kind: QuickLogKind): Int = when (kind) {
    QuickLogKind.DIAPER -> R.string.entry_type_diaper
    QuickLogKind.BOTTLE -> R.string.entry_type_bottle
    QuickLogKind.SOLIDS -> R.string.entry_type_solids
    QuickLogKind.NOTE -> R.string.entry_type_note
    QuickLogKind.GROWTH -> R.string.entry_type_growth
}

/** The stateless Today screen. [cardSlot] is where the inline Pro card goes, above the tiles. */
@Composable
fun TodayContent(
    state: TodayUiState,
    zone: ZoneId,
    is24Hour: Boolean,
    bottomPadding: Dp,
    onOpenSettings: () -> Unit,
    onSelectBaby: (String) -> Unit,
    onManageBabies: () -> Unit,
    onOpenSheet: (QuickLogKind) -> Unit,
    cardSlot: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize()) {
        TodayTopBar(state, onOpenSettings, onSelectBaby, onManageBabies)
        if (state.loading) return@Column
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(bottom = maxOf(bottomPadding, MIN_BOTTOM_PADDING)),
        ) {
            // Running timer cards go here. They are added with the timers.
            item(key = "chips") {
                SinceChips(state, zone, is24Hour, Modifier.padding(horizontal = Sizes.screenMargin).padding(bottom = Spacing.m))
            }
            item(key = "totals") {
                TotalsCard(state, Modifier.padding(horizontal = Sizes.screenMargin).padding(bottom = Spacing.m).testTag(TODAY_TOTALS_TAG))
            }
            item(key = "pro-card") { cardSlot() }
            if (state.firstRun) {
                item(key = "first-run") { FirstRunCard(Modifier.padding(horizontal = Sizes.screenMargin).padding(bottom = Spacing.m)) }
            }
            item(key = "quick-log-label") {
                Text(
                    stringResource(R.string.quick_log_label).uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Sizes.screenMargin).padding(bottom = Spacing.s),
                )
            }
            quickLogTileRows(enabled = state.baby != null, onOpen = onOpenSheet)
        }
    }
}

/** The last tile row scrolls clear of the toolbar: at least 112 dp. */
private val MIN_BOTTOM_PADDING: Dp = 112.dp

@Composable
private fun TodayTopBar(
    state: TodayUiState,
    onOpenSettings: () -> Unit,
    onSelectBaby: (String) -> Unit,
    onManageBabies: () -> Unit,
) {
    Row(
        Modifier.statusBarsPadding().fillMaxWidth().height(Sizes.topAppBar).padding(horizontal = Sizes.screenMargin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        state.baby?.let { BabySwitcher(it, state.babies, state.today, onSelectBaby, onManageBabies) }
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onOpenSettings, modifier = Modifier.size(Sizes.touchTargetMin)) {
            Icon(
                Icons.Outlined.Settings,
                contentDescription = stringResource(R.string.cd_settings),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun FirstRunCard(modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .testTag(TODAY_FIRST_RUN_TAG)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(Sizes.cardPadding),
        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Text(stringResource(R.string.today_empty_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Text(stringResource(R.string.today_empty_body), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(R.string.privacy_line), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            stringResource(R.string.disclaimer, stringResource(R.string.app_name)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
