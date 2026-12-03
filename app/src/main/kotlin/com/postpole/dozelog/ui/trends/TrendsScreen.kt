package com.postpole.dozelog.ui.trends

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.common.EmptyState

/** Stub: the Trends issue replaces this. */
@Composable
fun TrendsScreen(contentPadding: PaddingValues = PaddingValues()) {
    EmptyState(
        icon = Icons.Outlined.BarChart,
        title = stringResource(R.string.trends_empty_title),
        body = stringResource(R.string.trends_empty_body),
        contentPadding = contentPadding,
    )
}
