package com.postpole.dozelog.ui.babies

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.pro.proCtaText
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing

/** Shown instead of saving a 3rd active baby. Get Pro and Archive a baby are equal options. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FreeLimitSheet(
    price: String?,
    onGetPro: () -> Unit,
    onArchive: () -> Unit,
    onNotNow: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onNotNow,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        FreeLimitContent(price, onGetPro, onArchive, onNotNow)
    }
}

@Composable
fun FreeLimitContent(
    price: String?,
    onGetPro: () -> Unit,
    onArchive: () -> Unit,
    onNotNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = Spacing.xl, end = Spacing.xl, bottom = Spacing.xl),
        verticalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        Text(stringResource(R.string.free_limit_babies_title), style = MaterialTheme.typography.titleLarge)
        Text(
            stringResource(R.string.free_limit_babies_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            Modifier.fillMaxWidth().padding(top = Spacing.m),
            horizontalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
            Button(onClick = onGetPro, modifier = Modifier.weight(1f).heightIn(min = Sizes.buttonHeight)) {
                Text(proCtaText(price), textAlign = TextAlign.Center)
            }
            OutlinedButton(onClick = onArchive, modifier = Modifier.weight(1f).heightIn(min = Sizes.buttonHeight)) {
                Text(stringResource(R.string.free_limit_archive), textAlign = TextAlign.Center)
            }
        }
        TextButton(onClick = onNotNow, modifier = Modifier.fillMaxWidth().heightIn(min = Sizes.touchTargetMin)) {
            Text(stringResource(R.string.pro_prompt_not_now))
        }
    }
}
