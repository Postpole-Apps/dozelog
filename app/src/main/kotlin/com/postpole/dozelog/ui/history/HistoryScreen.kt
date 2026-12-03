package com.postpole.dozelog.ui.history

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.common.EmptyState

/** Stub: the History issue replaces this. */
@Composable
fun HistoryScreen(contentPadding: PaddingValues = PaddingValues()) {
    EmptyState(
        icon = Icons.Outlined.History,
        title = stringResource(R.string.history_empty_title),
        body = stringResource(R.string.history_empty_body),
        contentPadding = contentPadding,
    )
}
