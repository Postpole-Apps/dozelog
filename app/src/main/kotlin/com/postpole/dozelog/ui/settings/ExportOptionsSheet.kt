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
import com.postpole.dozelog.export.ExportSharer
import com.postpole.dozelog.ui.theme.Spacing

/** Pro only. Choose a baby and a range, then the CSV opens in the system share sheet. */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ExportOptionsSheet(onDismiss: () -> Unit, viewModel: ExportViewModel = hiltViewModel()) {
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
        val ready = state as? ExportUiState.Ready ?: return@LaunchedEffect
        noApp = !ExportSharer.share(context, ready.file, chooserTitle)
        if (!noApp) viewModel.onShared(ready.range)
        viewModel.consumed()
    }

    val selected = babyId?.takeIf { id -> babies.any { it.id == id } } ?: babies.firstOrNull()?.id

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = Spacing.xl, end = Spacing.xl, bottom = Spacing.xl),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            Text(stringResource(R.string.export_options_title), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.export_options_body),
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
                        label = { Text(stringResource(option.label())) },
                    )
                }
            }
            when (state) {
                ExportUiState.Failed -> Text(stringResource(R.string.export_failed), color = MaterialTheme.colorScheme.error)
                ExportUiState.Empty -> Text(stringResource(R.string.export_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> Unit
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
                    stringResource(
                        if (state == ExportUiState.Working) R.string.report_working else R.string.report_generate,
                    ),
                )
            }
        }
    }
}

private fun ExportRange.label(): Int = when (this) {
    ExportRange.D7 -> R.string.export_range_7
    ExportRange.D30 -> R.string.export_range_30
    ExportRange.ALL -> R.string.export_range_all
}
