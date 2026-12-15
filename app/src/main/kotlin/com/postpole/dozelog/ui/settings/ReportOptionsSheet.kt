package com.postpole.dozelog.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.domain.report.ReportAccess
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
import com.postpole.dozelog.domain.report.ReportRange
import com.postpole.dozelog.report.ReportSharer
import com.postpole.dozelog.ui.theme.Spacing

/**
 * The "Share report" action of History and Growth. A free user goes to the Pro prompt through [onOpenPro] and no
 * file is made; a Pro user gets the options sheet, then the share sheet.
 */
@Composable
fun ShareReportButton(onOpenPro: () -> Unit, modifier: Modifier = Modifier, viewModel: ReportViewModel = hiltViewModel()) {
    var showOptions by rememberSaveable { mutableStateOf(false) }
    Row(modifier.fillMaxWidth().padding(horizontal = Spacing.s), horizontalArrangement = Arrangement.End) {
        TextButton(
            onClick = {
                when (viewModel.onShareReportTapped()) {
                    ReportAccess.OPEN_OPTIONS -> showOptions = true
                    ReportAccess.OPEN_PRO -> onOpenPro()
                }
            },
        ) {
            Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Spacing.xs))
            Text(stringResource(R.string.report_share_title))
        }
    }
    if (showOptions) ReportOptionsSheet(onDismiss = { showOptions = false })
}

/** Pro only. Choose a baby and a range, then the finished PDF opens in the system share sheet. */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ReportOptionsSheet(onDismiss: () -> Unit, viewModel: ReportViewModel = hiltViewModel()) {
    val babies by viewModel.activeBabies.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var babyId by rememberSaveable { mutableStateOf<String?>(null) }
    var rangeName by rememberSaveable { mutableStateOf(ReportRange.D30.name) }
    var noApp by remember { mutableStateOf(false) }
    val range = ReportRange.valueOf(rangeName)
    val chooserTitle = stringResource(R.string.report_share_title)

    LaunchedEffect(Unit) { if (babyId == null) babyId = viewModel.defaultBabyId() }
    LaunchedEffect(state) {
        val ready = state as? ReportUiState.Ready ?: return@LaunchedEffect
        noApp = !ReportSharer.share(context, ready.file, chooserTitle)
        viewModel.consumed()
    }
    // A new choice clears the "nothing logged" message from the last try.
    LaunchedEffect(babyId, rangeName) { if (state == ReportUiState.Empty) viewModel.consumed() }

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
            Text(stringResource(R.string.report_options_title), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(R.string.report_options_body),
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
                ReportRange.entries.forEach { option ->
                    FilterChip(
                        selected = option == range,
                        onClick = { rangeName = option.name },
                        label = { Text(stringResource(R.string.report_range_days, option.days)) },
                    )
                }
            }
            if (state == ReportUiState.Empty) {
                Text(stringResource(R.string.report_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (state == ReportUiState.Failed) {
                Text(stringResource(R.string.report_failed), color = MaterialTheme.colorScheme.error)
            }
            if (noApp) {
                Text(stringResource(R.string.report_no_app), color = MaterialTheme.colorScheme.error)
            }
            Button(
                onClick = {
                    noApp = false
                    selected?.let { viewModel.generate(it, range) }
                },
                enabled = selected != null && state != ReportUiState.Working,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(
                        if (state == ReportUiState.Working) R.string.report_working else R.string.report_generate,
                    ),
                )
            }
        }
    }
}
