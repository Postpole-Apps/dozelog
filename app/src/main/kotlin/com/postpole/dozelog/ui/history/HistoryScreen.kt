package com.postpole.dozelog.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.BottleContent
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.domain.format.formatClockTime
import com.postpole.dozelog.domain.format.formatDuration
import com.postpole.dozelog.domain.quicklog.BottleAmounts
import com.postpole.dozelog.domain.quicklog.StartTime
import com.postpole.dozelog.domain.totals.TotalsEngine
import com.postpole.dozelog.domain.units.formatLength
import com.postpole.dozelog.domain.units.formatVolume
import com.postpole.dozelog.domain.units.formatWeight
import com.postpole.dozelog.ui.common.EmptyState
import com.postpole.dozelog.ui.quicklog.BottleInitial
import com.postpole.dozelog.ui.quicklog.BottleSheet
import com.postpole.dozelog.ui.quicklog.DiaperInitial
import com.postpole.dozelog.ui.quicklog.DiaperSheet
import com.postpole.dozelog.ui.quicklog.GrowthEntrySheet
import com.postpole.dozelog.ui.quicklog.GrowthInitial
import com.postpole.dozelog.ui.quicklog.NoteInitial
import com.postpole.dozelog.ui.quicklog.NoteSheet
import com.postpole.dozelog.ui.quicklog.SolidsInitial
import com.postpole.dozelog.ui.quicklog.SolidsSheet
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import com.postpole.dozelog.ui.today.BabySwitcher
import com.postpole.dozelog.ui.today.QuickLog
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * History: the current baby's entries and growth measurements by local day, newest first. Tap a row to edit it
 * in its quick-log sheet; swipe it (or use its menu) to delete, with "Deleted" and Undo. No ads here.
 */
@Composable
fun HistoryScreen(
    contentPadding: PaddingValues = PaddingValues(),
    onManageBabies: () -> Unit = {},
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val deletedMessage = stringResource(R.string.history_deleted)
    val undoLabel = stringResource(R.string.undo)
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize()) {
        if (state.loaded) {
            HistoryContent(
                state = state,
                contentPadding = contentPadding,
                onOpen = { editingId = it.id },
                onDelete = { item ->
                    viewModel.delete(item)
                    scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        val result = snackbar.showSnackbar(
                            message = deletedMessage,
                            actionLabel = undoLabel,
                            withDismissAction = false,
                            duration = SnackbarDuration.Short,
                        )
                        if (result == SnackbarResult.ActionPerformed) viewModel.undoDelete(item)
                    }
                },
                onSelectBaby = viewModel::selectBaby,
                onManageBabies = onManageBabies,
            )
        }
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = contentPadding.calculateBottomPadding())
                .padding(horizontal = Sizes.screenMargin),
        )
        val editing = editingId?.let { id -> state.days.firstNotNullOfOrNull { day -> day.items.firstOrNull { it.id == id } } }
        if (editing != null) {
            val env = remember(editing.id) { viewModel.env() }
            val close = { editingId = null }
            when (editing) {
                is HistoryItem.Growth -> GrowthEntrySheet(
                    env, state.units, close,
                    onSave = { date, weight, length, head, note -> viewModel.editGrowth(editing.entry, date, weight, length, head, note) },
                    initial = GrowthInitial(
                        localDate(editing.at, state.zone), editing.entry.weightG, editing.entry.lengthMm,
                        editing.entry.headMm, editing.entry.note,
                    ),
                )
                is HistoryItem.Log -> {
                    val entry = editing.entry
                    val start = startOf(entry, state.zone)
                    when (entry.type) {
                        EntryType.BOTTLE -> BottleSheet(
                            env, state.units.volume, null, close,
                            onSave = { content, ml, time, note -> viewModel.editBottle(entry, content, ml, time, note) },
                            initial = BottleInitial(
                                entry.bottleContent ?: BottleContent.FORMULA,
                                entry.amountMl ?: BottleAmounts.defaultMl(state.units.volume, null),
                                start, entry.note,
                            ),
                        )
                        EntryType.DIAPER -> DiaperSheet(
                            env, close,
                            onSave = { kind, time, note -> viewModel.editDiaper(entry, kind, time, note) },
                            initial = DiaperInitial(start, entry.note),
                        )
                        EntryType.SOLIDS -> SolidsSheet(
                            env, close,
                            onSave = { food, amount, unit, time, note -> viewModel.editSolids(entry, food, amount, unit, time, note) },
                            initial = SolidsInitial(entry.solidsText.orEmpty(), entry.solidsAmount, entry.solidsUnit, start, entry.note),
                        )
                        EntryType.NOTE -> NoteSheet(
                            env, close,
                            onSave = { text, time -> viewModel.editNote(entry, text, time) },
                            initial = NoteInitial(entry.note.orEmpty(), start),
                        )
                        // Timers have no quick-log sheet.
                        EntryType.BREAST, EntryType.PUMP, EntryType.SLEEP -> Unit
                    }
                }
            }
        }
    }
}

private fun localDate(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

/** The entry's start as a minute-precise local date and time, so the sheet's time row opens on it. */
private fun startOf(entry: LogEntry, zone: ZoneId): StartTime {
    val local = Instant.ofEpochMilli(entry.startAt).atZone(zone)
    return StartTime.OnDate(local.toLocalDate(), local.toLocalTime().withSecond(0).withNano(0))
}

/** The list, stateless: the baby switcher, then a header and rows per day, or the empty state. */
@Composable
fun HistoryContent(
    state: HistoryState,
    contentPadding: PaddingValues,
    onOpen: (HistoryItem) -> Unit,
    onDelete: (HistoryItem) -> Unit,
    onSelectBaby: (String) -> Unit = {},
    onManageBabies: () -> Unit = {},
) {
    if (state.days.isEmpty()) {
        EmptyState(
            icon = Icons.Outlined.History,
            title = stringResource(R.string.history_empty_title),
            body = stringResource(R.string.history_empty_body),
            contentPadding = contentPadding,
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = Spacing.s, bottom = contentPadding.calculateBottomPadding() + Spacing.l),
    ) {
        state.baby?.let { baby ->
            item(key = "baby") {
                BabySwitcher(
                    current = baby,
                    active = state.babies,
                    today = LocalDate.now(state.zone),
                    onSelect = onSelectBaby,
                    onManageBabies = onManageBabies,
                    modifier = Modifier.padding(horizontal = Sizes.screenMargin),
                )
            }
        }
        state.days.forEach { day ->
            item(key = "day-${day.day}") { DayHeader(day, state) }
            items(day.items, key = { it.id }) { item ->
                HistoryRow(item, state, onOpen = { onOpen(item) }, onDelete = { onDelete(item) })
            }
        }
    }
}

@Composable
private fun DayHeader(day: HistoryDay, state: HistoryState) {
    val totals = stringResource(
        R.string.history_day_totals,
        day.totals.feeds.toString(),
        formatDuration(Duration.ofMillis(day.totals.sleepMs)),
    )
    Column(Modifier.fillMaxWidth().padding(horizontal = Sizes.screenMargin).padding(top = Spacing.l, bottom = Spacing.xs)) {
        Text(
            day.day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)),
            style = MaterialTheme.typography.titleSmall,
        )
        Text(totals, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistoryRow(item: HistoryItem, state: HistoryState, onOpen: () -> Unit, onDelete: () -> Unit) {
    val running = item is HistoryItem.Log && item.running
    val title = stringResource(rowTitle(item))
    val summary = rowSummary(item, state)
    val content = @Composable {
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .then(if (running || !isEditable(item)) Modifier else Modifier.clickable(role = Role.Button, onClick = onOpen))
                .heightIn(min = Sizes.listRowMin)
                .padding(start = Sizes.screenMargin, end = Spacing.xs, top = Spacing.xs, bottom = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(rowIcon(item), contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f).padding(horizontal = Spacing.l)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!running) RowMenu(title, editable = isEditable(item), onEdit = onOpen, onDelete = onDelete)
        }
    }
    if (running) {
        content()
        return
    }
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) {
                onDelete()
                true
            } else {
                false
            }
        },
    )
    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(end = Spacing.l),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(Icons.Outlined.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
            }
        },
    ) { content() }
}

@Composable
private fun RowMenu(title: String, editable: Boolean, onEdit: () -> Unit, onDelete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(Sizes.touchTargetMin)) {
            Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.cd_history_options, title))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (editable) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.history_edit)) },
                    onClick = {
                        open = false
                        onEdit()
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.history_delete)) },
                onClick = {
                    open = false
                    onDelete()
                },
            )
        }
    }
}

/** Bottle, diaper, solids, note and growth have a sheet; timers (breast, pump, sleep) do not. */
private fun isEditable(item: HistoryItem): Boolean = when (item) {
    is HistoryItem.Growth -> true
    is HistoryItem.Log -> item.entry.type in setOf(EntryType.BOTTLE, EntryType.DIAPER, EntryType.SOLIDS, EntryType.NOTE)
}

private fun rowTitle(item: HistoryItem): Int = when (item) {
    is HistoryItem.Growth -> R.string.entry_type_growth
    is HistoryItem.Log -> when (item.entry.type) {
        EntryType.BREAST -> R.string.entry_type_breast
        EntryType.BOTTLE -> R.string.entry_type_bottle
        EntryType.PUMP -> R.string.entry_type_pump
        EntryType.SLEEP -> R.string.entry_type_sleep
        EntryType.DIAPER -> R.string.entry_type_diaper
        EntryType.SOLIDS -> R.string.entry_type_solids
        EntryType.NOTE -> R.string.entry_type_note
    }
}

private fun rowIcon(item: HistoryItem) = when (item) {
    is HistoryItem.Growth -> QuickLog.GROWTH.icon
    is HistoryItem.Log -> QuickLog.valueOf(item.entry.type.name).icon
}

/** "Time or range · duration · amount · kind · note", whichever apply to the row. */
@Composable
private fun rowSummary(item: HistoryItem, state: HistoryState): String {
    val context = LocalContext.current
    fun clock(ms: Long) = formatClockTime(Instant.ofEpochMilli(ms), state.zone, state.is24Hour)
    val parts = mutableListOf<String>()
    when (item) {
        is HistoryItem.Growth -> {
            parts += clock(item.entry.measuredAt)
            item.entry.weightG?.let { parts += formatWeight(it, state.units.weight) }
            item.entry.lengthMm?.let { parts += formatLength(it, state.units.length) }
            item.entry.headMm?.let { parts += formatLength(it, state.units.length) }
            item.entry.note?.let { parts += it.preview() }
        }
        is HistoryItem.Log -> {
            val entry = item.entry
            val end = entry.endAt
            when {
                end == null -> {
                    parts += clock(entry.startAt)
                    parts += context.getString(R.string.history_running)
                }
                end > entry.startAt -> {
                    parts += "${clock(entry.startAt)} – ${clock(end)}"
                    parts += formatDuration(Duration.ofMillis((end - entry.startAt - entry.pausedMs).coerceAtLeast(0)))
                }
                else -> parts += clock(entry.startAt)
            }
            when (entry.type) {
                EntryType.BOTTLE -> entry.amountMl?.let { parts += formatVolume(it, state.units.volume) }
                EntryType.PUMP -> TotalsEngine.pumpVolumeMl(entry).takeIf { it > 0 }?.let { parts += formatVolume(it, state.units.volume) }
                EntryType.DIAPER -> entry.diaperKind?.let { parts += context.getString(diaperLabel(it)) }
                EntryType.SOLIDS -> {
                    entry.solidsText?.takeIf { it.isNotBlank() }?.let { parts += it }
                    entry.solidsAmount?.let { parts += "${trim(it)} ${entry.solidsUnit.orEmpty()}".trim() }
                }
                EntryType.BREAST, EntryType.SLEEP, EntryType.NOTE -> Unit
            }
            entry.note?.let { parts += it.preview() }
        }
    }
    return parts.joinToString(" · ")
}

private fun diaperLabel(kind: DiaperKind): Int = when (kind) {
    DiaperKind.WET -> R.string.diaper_wet
    DiaperKind.DIRTY -> R.string.diaper_dirty
    DiaperKind.MIXED -> R.string.diaper_mixed
    DiaperKind.DRY -> R.string.diaper_dry
}

private fun trim(value: Double): String = if (value == Math.rint(value)) value.toLong().toString() else value.toString()

private fun String.preview(): String = lineSequence().first().take(NOTE_PREVIEW_CHARS)

private const val NOTE_PREVIEW_CHARS = 60
