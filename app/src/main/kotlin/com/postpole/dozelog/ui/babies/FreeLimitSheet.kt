package com.postpole.dozelog.ui.babies

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.ui.pro.proCtaText

/** Shown instead of saving when a free user would have a third active baby. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FreeLimitSheet(
    price: String?,
    onGetPro: () -> Unit,
    onArchive: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        FreeLimitSheetContent(price, onGetPro, onArchive, onDismiss)
    }
}

/** Get Pro and Archive a baby are equal-width options; Not now sits below them. */
@Composable
fun FreeLimitSheetContent(price: String?, onGetPro: () -> Unit, onArchive: () -> Unit, onNotNow: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.free_limit_babies_title), style = MaterialTheme.typography.titleLarge)
        Text(
            stringResource(R.string.free_limit_babies_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = onGetPro, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                Text(proCtaText(price), textAlign = TextAlign.Center)
            }
            OutlinedButton(onClick = onArchive, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                Text(stringResource(R.string.free_limit_archive), textAlign = TextAlign.Center)
            }
        }
        TextButton(onClick = onNotNow, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.pro_prompt_not_now))
        }
    }
}

/** Radio list of the active babies; Archive confirms the choice. */
@Composable
fun ArchivePickDialog(active: List<Baby>, onArchive: (Baby) -> Unit, onDismiss: () -> Unit) {
    var pickedId by rememberSaveable { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.free_limit_archive_pick)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                active.forEach { baby ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .selectable(selected = pickedId == baby.id, role = Role.RadioButton, onClick = { pickedId = baby.id }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = pickedId == baby.id, onClick = null)
                        Text(
                            baby.name,
                            Modifier.padding(start = 12.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { active.firstOrNull { it.id == pickedId }?.let(onArchive) },
                enabled = pickedId != null,
            ) { Text(stringResource(R.string.babies_archive_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
