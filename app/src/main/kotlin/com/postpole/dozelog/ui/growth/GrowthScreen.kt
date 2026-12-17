package com.postpole.dozelog.ui.growth

import android.content.res.Resources
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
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
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.formatLength
import com.postpole.dozelog.domain.units.formatLengthDelta
import com.postpole.dozelog.domain.units.formatWeight
import com.postpole.dozelog.domain.units.formatWeightDelta
import com.postpole.dozelog.ui.common.EmptyState
import com.postpole.dozelog.ui.common.rowDescription
import com.postpole.dozelog.ui.common.rowSemantics
import com.postpole.dozelog.ui.quicklog.GrowthEntrySheet
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/**
 * Growth: the current baby's measurements as a raw log, newest first, in the preferred units. Tap a row to
 * edit it; swipe it or use its menu to delete, with "Deleted" and Undo. No percentiles, curves or advice.
 */
@Composable
fun GrowthScreen(
    contentPadding: PaddingValues = PaddingValues(),
    onOpenProForReport: () -> Unit = {},
    viewModel: GrowthViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalContext.current.resources
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<GrowthRow?>(null) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                GrowthEvent.UpdateFailed -> Unit
                is GrowthEvent.Deleted -> {
                    snackbar.currentSnackbarData?.dismiss()
                    val result = snackbar.showSnackbar(
                        message = resources.getString(R.string.history_deleted),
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
                ShareReportButton(onOpenPro = onOpenProForReport)
                GrowthContent(
                    state = state,
                    zone = viewModel.zoneId,
                    contentPadding = contentPadding,
                    onAdd = { adding = true },
                    onEdit = { editing = it },
                    onDelete = viewModel::delete,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = contentPadding.calculateBottomPadding() + FAB_SPACE)
                .padding(horizontal = Sizes.screenMargin),
        )
        if (adding) {
            val env = remember { viewModel.env() }
            GrowthEntrySheet(env, state.units, { adding = false }) { date, weight, length, head, note ->
                viewModel.add(date, weight, length, head, note)
            }
        }
        editing?.let { row ->
            val env = remember(row.entry.id) { viewModel.env() }
            GrowthEntrySheet(env, state.units, { editing = null }, row.entry) { date, weight, length, head, note ->
                viewModel.edit(row.entry, date, weight, length, head, note)
            }
        }
    }
}

private val FAB_SPACE = 72.dp

/** The list or the empty state, with the Add button. Stateless, so it can be shown without a view model. */
@Composable
fun GrowthContent(
    state: GrowthState,
    zone: ZoneId,
    contentPadding: PaddingValues,
    onAdd: () -> Unit,
    onEdit: (GrowthRow) -> Unit,
    onDelete: (GrowthRow) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize()) {
        if (state.rows.isEmpty()) {
            EmptyState(
                icon = Icons.Outlined.Straighten,
                title = stringResource(R.string.growth_empty_title),
                body = stringResource(R.string.growth_empty_body),
                contentPadding = contentPadding,
                actionLabel = stringResource(R.string.empty_action_add_measurement),
                onAction = onAdd,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = Spacing.s, bottom = contentPadding.calculateBottomPadding() + FAB_SPACE),
            ) {
                items(state.rows, key = { it.entry.id }) { row ->
                    GrowthRowItem(row, state.units, zone, onEdit, onDelete)
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = onAdd,
            icon = { Icon(Icons.Filled.Add, contentDescription = null) },
            text = { Text(stringResource(R.string.growth_add)) },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = Sizes.screenMargin, bottom = contentPadding.calculateBottomPadding() + Spacing.s),
        )
    }
}

@Composable
private fun GrowthRowItem(
    row: GrowthRow,
    units: UnitPrefs,
    zone: ZoneId,
    onEdit: (GrowthRow) -> Unit,
    onDelete: (GrowthRow) -> Unit,
) {
    val resources = LocalContext.current.resources
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { target ->
            if (target == SwipeToDismissBoxValue.EndToStart) {
                onDelete(row)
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
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = Sizes.screenMargin),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
            }
        },
    ) {
        var menu by remember { mutableStateOf(false) }
        val lines = growthLines(resources, row, units)
        val editLabel = stringResource(R.string.cd_row_edit)
        val deleteLabel = stringResource(R.string.history_delete)
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .rowSemantics(
                    rowDescription(growthDate(row, zone), lines.joinToString(" · ")),
                    listOf(editLabel to { onEdit(row) }, deleteLabel to { onDelete(row) }),
                )
                .clickable(role = Role.Button) { onEdit(row) }
                .heightIn(min = Sizes.listRowMin)
                .padding(start = Sizes.screenMargin, end = Spacing.xs, top = Spacing.xs, bottom = Spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                Text(
                    growthDate(row, zone),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                lines.forEach { line ->
                    Text(
                        line,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(Sizes.touchTargetMin)) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.cd_timer_more))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.history_delete)) },
                        onClick = {
                            menu = false
                            onDelete(row)
                        },
                    )
                }
            }
        }
    }
}

/** The measurement day in the device's date style. */
fun growthDate(row: GrowthRow, zone: ZoneId): String =
    Instant.ofEpochMilli(row.entry.measuredAt).atZone(zone).toLocalDate()
        .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

/**
 * The lines under the date: weight, length and head size in the preferred units, each followed by its change
 * since the previous measurement when there is one, then the note.
 */
fun growthLines(resources: Resources, row: GrowthRow, units: UnitPrefs, locale: Locale = Locale.getDefault()): List<String> {
    fun line(label: Int, value: String, delta: String?) =
        resources.getString(label) + " " + value + (delta?.let { " ($it)" } ?: "")
    val e = row.entry
    return listOfNotNull(
        e.weightG?.let {
            line(R.string.growth_weight, formatWeight(it, units.weight, locale), row.weightDeltaG?.let { d -> formatWeightDelta(d, units.weight, locale) })
        },
        e.lengthMm?.let {
            line(R.string.growth_length, formatLength(it, units.length, locale), row.lengthDeltaMm?.let { d -> formatLengthDelta(d, units.length, locale) })
        },
        e.headMm?.let {
            line(R.string.growth_head, formatLength(it, units.length, locale), row.headDeltaMm?.let { d -> formatLengthDelta(d, units.length, locale) })
        },
        e.note?.trim()?.takeIf { it.isNotEmpty() }?.replace('\n', ' '),
    )
}
