package com.postpole.dozelog.ui.quicklog

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.hilt.navigation.compose.hiltViewModel
import com.postpole.dozelog.ui.today.TodayViewModel

/**
 * The quick-log sheet an empty state opens (History, Trends). It saves through the same path as Today's tile, so
 * the entry is the same row. Only composed while open, so the view model is not created for a screen that never needs it.
 */
@Composable
fun EmptyStateLogSheet(onDismiss: () -> Unit, viewModel: TodayViewModel = hiltViewModel()) {
    val env = remember { viewModel.env() }
    DiaperSheet(env, onDismiss) { kind, start, note -> viewModel.saveDiaper(kind, start, note) }
}
