package com.postpole.dozelog.ui.babies

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.ui.common.BabyNameField
import com.postpole.dozelog.ui.common.BirthDateField
import com.postpole.dozelog.ui.theme.DozelogExtendedColors
import com.postpole.dozelog.ui.theme.LocalDozelogColors
import java.text.BreakIterator
import java.time.LocalDate

val BABY_TAG_NAMES = listOf(R.string.tag_sage, R.string.tag_clay, R.string.tag_slate, R.string.tag_sand, R.string.tag_heather, R.string.tag_moss)

fun DozelogExtendedColors.babyTag(tag: Int): Color = when (tag) {
    1 -> babyTagClay
    2 -> babyTagSlate
    3 -> babyTagSand
    4 -> babyTagHeather
    5 -> babyTagMoss
    else -> babyTagSage
}

/** The first grapheme (so an emoji stays whole), upper-cased. */
fun initialOf(name: String): String {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return ""
    val it = BreakIterator.getCharacterInstance()
    it.setText(trimmed)
    return trimmed.substring(0, it.next()).uppercase()
}

/** Add (baby == null) or edit sheet. Delete is offered for an existing baby only. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BabyEditSheet(
    baby: Baby?,
    today: LocalDate,
    onSave: (BabyDraft) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        var name by rememberSaveable(baby?.id) { mutableStateOf(baby?.name.orEmpty()) }
        var birthEpochDay by rememberSaveable(baby?.id) { mutableStateOf(baby?.birthDate?.toEpochDay()) }
        var tag by rememberSaveable(baby?.id) { mutableStateOf(baby?.colorTag ?: 0) }
        var archived by rememberSaveable(baby?.id) { mutableStateOf(baby?.archived ?: false) }
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(if (baby == null) R.string.babies_add else R.string.babies_edit),
                style = MaterialTheme.typography.titleLarge,
            )
            BabyNameField(name, { name = it })
            BirthDateField(birthEpochDay?.let(LocalDate::ofEpochDay), today, { birthEpochDay = it?.toEpochDay() })
            ColorTagPicker(selected = tag, onSelect = { tag = it })
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .toggleable(value = archived, role = Role.Switch, onValueChange = { archived = it }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.babies_archive), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(checked = archived, onCheckedChange = null)
            }
            Button(
                onClick = {
                    onSave(BabyDraft(baby?.id, name, birthEpochDay?.let(LocalDate::ofEpochDay), tag, archived))
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
            ) { Text(stringResource(R.string.babies_save)) }
            if (baby != null) {
                TextButton(
                    onClick = onDelete,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.babies_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

/** Six swatches: a 48 dp target around a 36 dp circle, ringed and checked when selected. */
@Composable
fun ColorTagPicker(selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalDozelogColors.current
    val selectedLabel = stringResource(R.string.state_selected)
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        BABY_TAG_NAMES.forEachIndexed { tag, nameRes ->
            val description = stringResource(R.string.cd_color_tag, stringResource(nameRes))
            val isSelected = tag == selected
            Box(
                Modifier
                    .size(48.dp)
                    .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(tag) })
                    .semantics {
                        contentDescription = description
                        if (isSelected) stateDescription = selectedLabel
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(colors.babyTag(tag))
                        .then(
                            if (isSelected) {
                                Modifier.border(BorderStroke(3.dp, MaterialTheme.colorScheme.primary), CircleShape)
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) Icon(Icons.Filled.Check, contentDescription = null, tint = colors.onBabyTag)
                }
            }
        }
    }
}

/** Type the baby's name to enable Delete. */
@Composable
fun DeleteBabyDialog(name: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.babies_delete_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.babies_delete_body, name))
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    label = { Text(stringResource(R.string.babies_delete_type_hint, name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = deleteConfirmed(name, typed)) {
                Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
