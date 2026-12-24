package com.postpole.dozelog.ui.history

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import com.postpole.dozelog.ui.settings.ShareReportButton
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import com.postpole.dozelog.domain.history.HistoryFilter
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.domain.format.formatClockTime
import com.postpole.dozelog.domain.format.formatDuration
import com.postpole.dozelog.domain.quicklog.REPEATABLE_TYPES
import com.postpole.dozelog.domain.totals.TotalsEngine
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.formatLength
import com.postpole.dozelog.domain.units.formatVolume
import com.postpole.dozelog.domain.units.formatWeight
import com.postpole.dozelog.ui.common.EmptyState
import com.postpole.dozelog.ui.common.rowDescription
import com.postpole.dozelog.ui.common.rowSemantics
import com.postpole.dozelog.ui.quicklog.BottleSheet
import com.postpole.dozelog.ui.quicklog.BreastEditSheet
import com.postpole.dozelog.ui.quicklog.PumpEditSheet
import com.postpole.dozelog.ui.quicklog.SleepEditSheet
import com.postpole.dozelog.ui.quicklog.DiaperSheet
import com.postpole.dozelog.ui.quicklog.EmptyStateLogSheet
import com.postpole.dozelog.ui.quicklog.GrowthEntrySheet
import com.postpole.dozelog.ui.quicklog.NoteSheet
import com.postpole.dozelog.ui.quicklog.SolidsSheet
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import com.postpole.dozelog.ui.today.QuickLog
import com.postpole.dozelog.ui.today.SavedType
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * History: the current baby's entries and measurements by local day, newest first. Tap a row to edit it in
 * its quick-log sheet; swipe it or use its menu to delete, with "Deleted" and Undo. No ads here.
 */
@Composable
fun HistoryScreen(
    contentPadding: PaddingValues = PaddingValues(),
    onOpenProForReport: () -> Unit = {},
    viewModel: HistoryViewModel = hiltViewModel(),
    /** The share-report entry point; a parameter only so tests can run the screen without Hilt. */
    reportButton: @Composable () -> Unit = { ShareReportButton(onOpenPro = onOpenProForReport) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalContext.current.resources
    var editing by remember { mutableStateOf<HistoryItem?>(null) }
    var logging by rememberSaveable { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                HistoryEvent.UpdateFailed -> Unit
                is HistoryEvent.Deleted -> {
                    snackbar.currentSnackbarData?.dismiss()
                    val result = snackbar.showSnackbar(
                        message = resources.getString(R.string.history_deleted),
                        actionLabel = resources.getString(R.string.undo),
                        withDismissAction = false,
                        duration = SnackbarDuration.Short,
                    )
                    if (result == SnackbarResult.ActionPerformed) viewModel.undo(event)
                }
                is HistoryEvent.Edited -> {
                    snackbar.currentSnackbarData?.dismiss()
                    val result = snackbar.showSnackbar(
                        message = resources.getString(R.string.history_saved),
                        actionLabel = resources.getString(R.string.undo),
                        withDismissAction = false,
                        duration = SnackbarDuration.Short,
                    )
                    if (result == SnackbarResult.ActionPerformed) viewModel.undo(event)
                }
                is HistoryEvent.LoggedAgain -> {
                    snackbar.currentSnackbarData?.dismiss()
                    val result = snackbar.showSnackbar(
                        message = resources.getString(
                            R.string.saved_format,
                            resources.getString(SavedType.valueOf(event.type.name).labelRes),
                        ),
                        actionLabel = resources.getString(R.string.undo),
                        withDismissAction = false,
                        duration = SnackbarDuration.Short,
                    )
                    if (result == SnackbarResult.ActionPerformed) viewModel.undo(event)
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (state.loaded) {
            Column(Modifier.fillMaxSize()) {
                if (state.hasAnyItems) {
                    HistoryFilterBar(
                        filter = state.filter,
                        query = state.query,
                        searchOpen = searchOpen || state.query.isNotEmpty(),
                        onFilter = viewModel::setFilter,
                        onQuery = viewModel::setQuery,
                        onSearchOpen = {
                            searchOpen = it
                            if (!it) viewModel.setQuery("")
                        },
                    )
                }
                if (state.days.isNotEmpty()) reportButton()
                HistoryContent(
                    onClearFilters = viewModel::clearFilters,
                    onOpenPro = onOpenProForReport,
                    state = state,
                    zone = viewModel.zoneId,
                    contentPadding = contentPadding,
                    onEdit = { editing = it },
                    onDelete = viewModel::delete,
                    onLogAgain = viewModel::logAgain,
                    onLogFirst = { logging = true },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = (contentPadding.calculateBottomPadding() - Sizes.fabGap / 2).coerceAtLeast(0.dp))
                .padding(horizontal = Sizes.screenMargin),
        )
        if (logging) EmptyStateLogSheet(onDismiss = { logging = false })
        editing?.let { item ->
            val env = remember(item.id) { viewModel.env() }
            val dismiss = { editing = null }
            when (item) {
                is HistoryItem.Growth -> GrowthEntrySheet(env, state.units, dismiss, item.entry) { date, weight, length, head, note ->
                    viewModel.editGrowth(item.entry, date, weight, length, head, note)
                }
                is HistoryItem.Log -> when (item.entry.type) {
                    EntryType.BOTTLE -> BottleSheet(env, state.units.volume, null, dismiss, item.entry) { content, ml, start, note ->
                        viewModel.editBottle(item.entry, content, ml, start, note)
                    }
                    EntryType.DIAPER -> DiaperSheet(env, dismiss, item.entry) { kind, start, note ->
                        viewModel.editDiaper(item.entry, kind, start, note)
                    }
                    EntryType.SOLIDS -> SolidsSheet(env, dismiss, item.entry) { food, amount, unit, start, note ->
                        viewModel.editSolids(item.entry, food, amount, unit, start, note)
                    }
                    EntryType.NOTE -> NoteSheet(env, dismiss, item.entry) { text, start ->
                        viewModel.editNote(item.entry, text, start)
                    }
                    EntryType.SLEEP -> SleepEditSheet(env, item.entry, dismiss) { start, end, place, note ->
                        viewModel.editSleep(item, start, end, place, note)
                    }
                    EntryType.BREAST -> BreastEditSheet(env, item.entry, item.segments, dismiss) { start, leftMs, rightMs ->
                        viewModel.editBreast(item, start, leftMs, rightMs)
                    }
                    EntryType.PUMP -> PumpEditSheet(env, item.entry, state.units.volume, dismiss) { start, end, left, right, mode, note ->
                        viewModel.editPump(item, start, end, left, right, mode, note)
                    }
                }
            }
        }
    }
}

/** True when tapping the row opens an edit sheet. Running timers are not editable here; finished ones are. */
fun HistoryItem.editable(): Boolean = when (this) {
    is HistoryItem.Growth -> true
    is HistoryItem.Log -> !running && entry.type in EDITABLE_TYPES
}

/** True when a long-press logs the row again: bottle, diaper, solids and note rows that are not running. */
fun HistoryItem.repeatable(): Boolean = this is HistoryItem.Log && !running && entry.type in REPEATABLE_TYPES

private val EDITABLE_TYPES = setOf(
    EntryType.BOTTLE, EntryType.DIAPER, EntryType.SOLIDS, EntryType.NOTE,
    EntryType.SLEEP, EntryType.BREAST, EntryType.PUMP,
)

/** The list, or the empty state without entries. Stateless, so it can be shown without a view model. */
@Composable
fun HistoryContent(
    state: HistoryState,
    zone: ZoneId,
    contentPadding: PaddingValues,
    onEdit: (HistoryItem) -> Unit,
    onDelete: (HistoryItem) -> Unit,
    modifier: Modifier = Modifier,
    onLogAgain: (HistoryItem) -> Unit = {},
    onLogFirst: () -> Unit = {},
    onClearFilters: () -> Unit = {},
    onOpenPro: () -> Unit = {},
) {
    if (state.days.isEmpty() && state.narrowed) {
        NoMatches(state, onClearFilters, onOpenPro, modifier)
        return
    }
    if (state.days.isEmpty()) {
        EmptyState(
            icon = Icons.Outlined.History,
            title = stringResource(R.string.history_empty_title),
            body = stringResource(R.string.history_empty_body),
            contentPadding = contentPadding,
            modifier = modifier,
            actionLabel = stringResource(R.string.empty_action_log_diaper),
            onAction = onLogFirst,
        )
        return
    }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = Spacing.s, bottom = contentPadding.calculateBottomPadding()),
    ) {
        if (state.olderMatchesHidden) item(key = "older-pro") { OlderWithPro(onOpenPro) }
        state.days.forEach { day ->
            item(key = "day-${day.day}") { DayHeader(day) }
            items(day.items, key = { it.id }) { item ->
                HistoryRow(item, state.units, state.is24Hour, zone, onEdit, onDelete, onLogAgain)
            }
        }
    }
}

/** The one line a free user sees when a search hides older matches. It opens Pro; it never blocks. */
@Composable
private fun OlderWithPro(onOpenPro: () -> Unit) {
    TextButton(onClick = onOpenPro, modifier = Modifier.padding(horizontal = Spacing.xs)) {
        Text(stringResource(R.string.history_search_older_pro))
    }
}

/** An empty list while a filter or search is on: "No matching entries" and a way back. */
@Composable
private fun NoMatches(state: HistoryState, onClearFilters: () -> Unit, onOpenPro: () -> Unit, modifier: Modifier) {
    Column(
        modifier.fillMaxSize().padding(Sizes.screenMargin),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(stringResource(R.string.history_no_matches), style = MaterialTheme.typography.titleMedium)
        if (state.olderMatchesHidden) OlderWithPro(onOpenPro)
        TextButton(onClick = onClearFilters) { Text(stringResource(R.string.history_clear_filters)) }
    }
}

/** The filter chips, one selected at a time, and the search field behind a search icon. Stateless. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryFilterBar(
    filter: HistoryFilter,
    query: String,
    searchOpen: Boolean,
    onFilter: (HistoryFilter) -> Unit,
    onQuery: (String) -> Unit,
    onSearchOpen: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = Sizes.screenMargin),
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                HistoryFilter.entries.forEach { option ->
                    FilterChip(
                        selected = option == filter,
                        onClick = { onFilter(option) },
                        label = { Text(stringResource(filterLabel(option))) },
                    )
                }
            }
            IconButton(onClick = { onSearchOpen(!searchOpen) }, modifier = Modifier.size(Sizes.touchTargetMin)) {
                Icon(
                    Icons.Outlined.Search,
                    contentDescription = stringResource(if (searchOpen) R.string.history_search_close else R.string.history_search),
                )
            }
        }
        if (searchOpen) {
            OutlinedTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                placeholder = { Text(stringResource(R.string.history_search_hint)) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQuery("") }) {
                            Icon(Icons.Outlined.Close, contentDescription = stringResource(R.string.history_search_clear_text))
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = Sizes.screenMargin, vertical = Spacing.xs),
            )
        }
    }
}

private fun filterLabel(filter: HistoryFilter): Int = when (filter) {
    HistoryFilter.ALL -> R.string.history_filter_all
    HistoryFilter.FEEDS -> R.string.history_filter_feeds
    HistoryFilter.SLEEP -> R.string.history_filter_sleep
    HistoryFilter.DIAPERS -> R.string.history_filter_diapers
    HistoryFilter.SOLIDS -> R.string.history_filter_solids
    HistoryFilter.PUMPING -> R.string.history_filter_pumping
    HistoryFilter.NOTES -> R.string.history_filter_notes
}

@Composable
private fun DayHeader(day: HistoryDay) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Sizes.screenMargin).padding(top = Spacing.m, bottom = Spacing.xs)) {
        Text(
            day.day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)),
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            stringResource(R.string.history_day_totals, day.totals.feeds, formatDuration(Duration.ofMillis(day.totals.sleepMs))),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun HistoryRow(
    item: HistoryItem,
    units: UnitPrefs,
    is24Hour: Boolean,
    zone: ZoneId,
    onEdit: (HistoryItem) -> Unit,
    onDelete: (HistoryItem) -> Unit,
    onLogAgain: (HistoryItem) -> Unit,
) {
    val resources = LocalContext.current.resources
    val running = (item as? HistoryItem.Log)?.running == true
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { target ->
            if (target == SwipeToDismissBoxValue.EndToStart) {
                onDelete(item)
                true
            } else {
                false
            }
        },
    )
    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = !running,
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = Sizes.screenMargin),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
            }
        },
    ) {
        RowContent(
            item = item,
            title = resources.getString(typeLabel(item)),
            summary = historySummary(resources, item, units, is24Hour, zone),
            onEdit = onEdit,
            onDelete = onDelete,
            onLogAgain = onLogAgain,
            running = running,
        )
    }
}

@Composable
private fun RowContent(
    item: HistoryItem,
    title: String,
    summary: String,
    onEdit: (HistoryItem) -> Unit,
    onDelete: (HistoryItem) -> Unit,
    onLogAgain: (HistoryItem) -> Unit,
    running: Boolean,
) {
    var menu by remember { mutableStateOf(false) }
    val editLabel = stringResource(R.string.cd_row_edit)
    val deleteLabel = stringResource(R.string.history_delete)
    val logAgainLabel = stringResource(R.string.history_log_again)
    val actions = buildList<Pair<String, () -> Unit>> {
        if (item.editable()) add(editLabel to { onEdit(item) })
        if (item.repeatable()) add(logAgainLabel to { onLogAgain(item) })
        if (!running) add(deleteLabel to { onDelete(item) })
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .rowSemantics(rowDescription(title, summary), actions)
            .then(
                if (item.editable()) {
                    Modifier.combinedClickable(
                        role = Role.Button,
                        onLongClickLabel = if (item.repeatable()) stringResource(R.string.history_log_again) else null,
                        onLongClick = if (item.repeatable()) ({ onLogAgain(item) }) else null,
                        onClick = { onEdit(item) },
                    )
                } else {
                    Modifier
                },
            )
            .heightIn(min = Sizes.listRowMin)
            .padding(start = Sizes.screenMargin, end = Spacing.xs, top = Spacing.xs, bottom = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(typeIcon(item), contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Column(Modifier.weight(1f).padding(horizontal = Spacing.m), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!running) {
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(Sizes.touchTargetMin)) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.cd_timer_more))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.history_delete)) },
                        onClick = {
                            menu = false
                            onDelete(item)
                        },
                    )
                }
            }
        }
    }
}

private fun typeLabel(item: HistoryItem): Int = when (item) {
    is HistoryItem.Growth -> SavedType.GROWTH.labelRes
    is HistoryItem.Log -> SavedType.valueOf(item.entry.type.name).labelRes
}

private fun typeIcon(item: HistoryItem) = when (item) {
    is HistoryItem.Growth -> QuickLog.GROWTH.icon
    is HistoryItem.Log -> QuickLog.valueOf(item.entry.type.name).icon
}

/**
 * The one-line summary of a row: time or time range, duration, amount in the preferred unit, diaper kind and a
 * note preview, joined by " · ". Built from the existing formatters.
 */
fun historySummary(resources: Resources, item: HistoryItem, units: UnitPrefs, is24Hour: Boolean, zone: ZoneId): String {
    val locale = Locale.getDefault()
    fun clock(ms: Long) = formatClockTime(Instant.ofEpochMilli(ms), zone, is24Hour, locale)
    return when (item) {
        is HistoryItem.Growth -> listOfNotNull(
            clock(item.entry.measuredAt),
            item.entry.weightG?.let { formatWeight(it, units.weight, locale) },
            item.entry.lengthMm?.let { resources.getString(R.string.growth_length) + " " + formatLength(it, units.length, locale) },
            item.entry.headMm?.let { resources.getString(R.string.growth_head) + " " + formatLength(it, units.length, locale) },
            item.entry.note.preview(),
        )
        is HistoryItem.Log -> logParts(resources, item, units, is24Hour, zone, locale)
    }.joinToString(" · ")
}

private fun logParts(
    resources: Resources,
    item: HistoryItem.Log,
    units: UnitPrefs,
    is24Hour: Boolean,
    zone: ZoneId,
    locale: Locale,
): List<String> {
    val e = item.entry
    fun clock(ms: Long) = formatClockTime(Instant.ofEpochMilli(ms), zone, is24Hour, locale)
    val end = e.endAt
    val time = when {
        end == null -> clock(e.startAt) + " – " + resources.getString(R.string.history_running)
        end == e.startAt -> clock(e.startAt)
        else -> clock(e.startAt) + "–" + clock(end)
    }
    val duration = if (end == null || end == e.startAt) null else formatDuration(Duration.ofMillis(durationMs(item)))
    val detail = when (e.type) {
        EntryType.BOTTLE -> e.amountMl?.let { formatVolume(it, units.volume, locale) }
        EntryType.PUMP -> TotalsEngine.pumpVolumeMl(e).takeIf { it > 0 }?.let { formatVolume(it, units.volume, locale) }
        EntryType.DIAPER -> e.diaperKind?.let { resources.getString(diaperLabel(it)) }
        EntryType.SOLIDS -> solidsText(e)
        else -> null
    }
    // A note row is its note; other rows add a short preview after the rest.
    return listOfNotNull(time, duration, detail, e.note.preview())
}

private fun durationMs(item: HistoryItem.Log): Long {
    val e = item.entry
    return when (e.type) {
        EntryType.BREAST -> TotalsEngine.breastDuration(e, item.segments).totalMs.takeIf { it > 0 } ?: (e.endAt!! - e.startAt)
        EntryType.PUMP -> TotalsEngine.pumpDurationMs(e)
        else -> e.endAt!! - e.startAt
    }
}

private fun solidsText(e: LogEntry): String? {
    val food = e.solidsText?.takeIf { it.isNotBlank() } ?: return null
    val amount = e.solidsAmount ?: return food
    val shown = if (amount % 1.0 == 0.0) amount.toLong().toString() else amount.toString()
    return "$food, $shown ${e.solidsUnit.orEmpty()}".trim()
}

private fun diaperLabel(kind: com.postpole.dozelog.data.db.DiaperKind): Int = when (kind) {
    com.postpole.dozelog.data.db.DiaperKind.WET -> R.string.diaper_wet
    com.postpole.dozelog.data.db.DiaperKind.DIRTY -> R.string.diaper_dirty
    com.postpole.dozelog.data.db.DiaperKind.MIXED -> R.string.diaper_mixed
    com.postpole.dozelog.data.db.DiaperKind.DRY -> R.string.diaper_dry
}

private fun String?.preview(): String? = this?.trim()?.takeIf { it.isNotEmpty() }?.replace('\n', ' ')
