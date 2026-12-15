package com.postpole.dozelog.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.postpole.dozelog.R
import com.postpole.dozelog.domain.export.ExportRange
import com.postpole.dozelog.export.CsvExportService
import com.postpole.dozelog.report.ReportSharer
import com.postpole.dozelog.ui.pro.ProGate
import com.postpole.dozelog.ui.theme.Spacing

/** Export data as CSV. Free users see the Pro gate; Pro users pick a baby and a range, then share the file. */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ExportSheet(isPro: Boolean, onUpgrade: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        ProGate(isPro = isPro, onUpgrade = onUpgrade) { ExportOptions() }
    }
}

/** Only composed for Pro users, so the view model (and the writer behind it) is never created for a free user. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ExportOptions(viewModel: ExportViewModel = hiltViewModel()) {
    val babies by viewModel.activeBabies.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var babyId by rememberSaveable { mutableStateOf<String?>(null) }
    var rangeName by rememberSaveable { mutableStateOf(ExportRange.D30.name) }
    var noApp by remember { mutableStateOf(false) }
    val range = ExportRange.valueOf(rangeName)
    val chooserTitle = stringResource(R.string.export_share_title)

    LaunchedEffect(Unit) { if (babyId == null) babyId = viewModel.defaultBabyId() }
    LaunchedEffect(state) {
        val ready = (state as? ExportUiState.Ready)?.outcome ?: return@LaunchedEffect
        val shared = ReportSharer.share(context, ready.file, chooserTitle, CsvExportService.MIME_TYPE)
        if (shared) viewModel.onShared(ready.range) else noApp = true
        viewModel.consumed()
    }

    val selected = babyId?.takeIf { id -> babies.any { it.id == id } } ?: babies.firstOrNull()?.id

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = Spacing.xl, end = Spacing.xl, bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Text(stringResource(R.string.export_title), style = MaterialTheme.typography.titleLarge)
        Text(
            stringResource(R.string.export_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(stringResource(R.string.report_baby), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            babies.forEach { baby ->
                FilterChip(
                    selected = baby.id == selected,
                    onClick = { babyId = baby.id },
                    label = { Text(baby.name, maxLines = 1) },
                )
            }
        }
        Text(stringResource(R.string.report_range), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
            ExportRange.entries.forEach { option ->
                FilterChip(
                    selected = option == range,
                    onClick = { rangeName = option.name },
                    label = { Text(option.label()) },
                )
            }
        }
        if (state == ExportUiState.Empty) {
            Text(stringResource(R.string.export_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (state == ExportUiState.Failed) {
            Text(stringResource(R.string.export_failed), color = MaterialTheme.colorScheme.error)
        }
        if (noApp) {
            Text(stringResource(R.string.export_no_app), color = MaterialTheme.colorScheme.error)
        }
        Button(
            onClick = {
                noApp = false
                selected?.let { viewModel.export(it, range) }
            },
            enabled = selected != null && state != ExportUiState.Working,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                stringResource(if (state == ExportUiState.Working) R.string.report_working else R.string.export_action),
            )
        }
    }
}

@Composable
private fun ExportRange.label(): String = when (this) {
    ExportRange.D7 -> stringResource(R.string.report_range_days, 7)
    ExportRange.D30 -> stringResource(R.string.report_range_days, 30)
    ExportRange.ALL -> stringResource(R.string.export_range_all)
}
