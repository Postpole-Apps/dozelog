package com.postpole.dozelog.ui.babies

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.domain.babyName
import com.postpole.dozelog.ui.common.BabyNameField
import com.postpole.dozelog.ui.common.BirthDateField
import com.postpole.dozelog.ui.theme.LocalDozelogColors
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import java.time.LocalDate

/** Add ([baby] null) or edit a baby. Save hands back a [BabyDraft]; the cap check is not done here. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BabyEditSheet(
    baby: Baby?,
    defaultColorTag: Int,
    today: LocalDate,
    onSave: (BabyDraft) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val defaultName = stringResource(R.string.default_baby_name)
    var name by rememberSaveable { mutableStateOf(baby?.name.orEmpty()) }
    var birthEpochDay by rememberSaveable { mutableStateOf(baby?.birthDate?.toEpochDay()) }
    var colorTag by rememberSaveable { mutableIntStateOf(baby?.colorTag ?: defaultColorTag) }
    var archived by rememberSaveable { mutableStateOf(baby?.archived ?: false) }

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
            BabyNameField(name, { name = it })
            BirthDateField(birthEpochDay?.let(LocalDate::ofEpochDay), today, { birthEpochDay = it?.toEpochDay() })
            ColorTagPicker(selected = colorTag, onSelect = { colorTag = it })
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = Sizes.listRowMin)
                    .toggleable(value = archived, role = Role.Switch, onValueChange = { archived = it }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.babies_archive),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
                Switch(checked = archived, onCheckedChange = null)
            }
            Button(
                onClick = {
                    onSave(
                        BabyDraft(
                            id = baby?.id,
                            name = babyName(name, defaultName),
                            birthDate = birthEpochDay?.let(LocalDate::ofEpochDay),
                            colorTag = colorTag,
                            archived = archived,
                        ),
                    )
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = Sizes.buttonHeight),
            ) {
                Text(stringResource(R.string.save))
            }
            if (baby != null) {
                TextButton(
                    onClick = onDelete,
                    modifier = Modifier.fillMaxWidth().heightIn(min = Sizes.touchTargetMin),
                ) {
                    Text(stringResource(R.string.babies_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

/** Six swatches: 48 dp targets, 36 dp circles, the selected one has a 3 dp primary ring and a check. */
@Composable
private fun ColorTagPicker(selected: Int, onSelect: (Int) -> Unit) {
    val colors = LocalDozelogColors.current
    val selectedLabel = stringResource(R.string.selected)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        for (tag in 0 until BabyTags.COUNT) {
            val tagName = stringResource(BabyTags.nameRes(tag))
            val description = stringResource(R.string.cd_color_tag, tagName)
            val isSelected = tag == selected
            Box(
                Modifier
                    .size(Sizes.touchTargetMin)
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
                        .background(BabyTags.color(tag, colors))
                        .then(
                            if (isSelected) Modifier.border(BorderStroke(3.dp, MaterialTheme.colorScheme.primary), CircleShape) else Modifier,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(20.dp), tint = colors.onBabyTag)
                    }
                }
            }
        }
    }
}
