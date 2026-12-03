package com.postpole.dozelog.ui.today

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Today
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.common.EmptyState

/** Stub: the Today issue replaces this. */
@Composable
fun TodayScreen(contentPadding: PaddingValues = PaddingValues()) {
    EmptyState(
        icon = Icons.Outlined.Today,
        title = stringResource(R.string.today_empty_title),
        body = stringResource(R.string.today_empty_body),
        contentPadding = contentPadding,
    )
}
