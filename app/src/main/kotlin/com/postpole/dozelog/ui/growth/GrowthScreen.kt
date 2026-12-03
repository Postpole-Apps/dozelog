package com.postpole.dozelog.ui.growth

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.common.EmptyState

/** Stub: the Growth issue replaces this. */
@Composable
fun GrowthScreen(contentPadding: PaddingValues = PaddingValues()) {
    EmptyState(
        icon = Icons.Outlined.Straighten,
        title = stringResource(R.string.growth_empty_title),
        body = stringResource(R.string.growth_empty_body),
        contentPadding = contentPadding,
    )
}
