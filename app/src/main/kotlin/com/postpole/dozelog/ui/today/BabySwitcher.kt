package com.postpole.dozelog.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.Baby
import com.postpole.dozelog.domain.ageLabel
import com.postpole.dozelog.domain.initialOf
import com.postpole.dozelog.ui.babies.BabyTags
import com.postpole.dozelog.ui.babies.ageText
import com.postpole.dozelog.ui.theme.LocalDozelogColors
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import java.time.LocalDate

/**
 * The pill at the left of the top bar: a 32 dp colour-tag circle with the initial, the name and the
 * age. With two or more active babies it has an arrow and opens a menu of them plus "Manage babies";
 * with one baby it does nothing when tapped.
 */
@Composable
fun BabySwitcher(
    baby: Baby,
    babies: List<Baby>,
    today: LocalDate,
    onSelect: (String) -> Unit,
    onManage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val canSwitch = babies.size >= 2
    val colors = LocalDozelogColors.current
    val context = LocalContext.current
    val age = ageLabel(baby.birthDate, today)?.let { ageText(context, it) }
    val description = stringResource(R.string.cd_baby_switcher, baby.name)
    Box(modifier) {
        Row(
            Modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .then(
                    if (canSwitch) {
                        Modifier.clickable(role = Role.Button) { open = true }.semantics { contentDescription = description }
                    } else {
                        Modifier
                    },
                )
                .padding(start = Spacing.s, end = if (canSwitch) Spacing.xs else Spacing.l),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(BabyTags.color(baby.colorTag, colors)), contentAlignment = Alignment.Center) {
                Text(initialOf(baby.name), style = MaterialTheme.typography.titleSmall, color = colors.onBabyTag, maxLines = 1)
            }
            Column(Modifier.padding(start = Spacing.s).widthIn(max = 140.dp)) {
                Text(baby.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                age?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (canSwitch) {
                Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        DropdownMenu(expanded = open && canSwitch, onDismissRequest = { open = false }) {
            babies.forEach { item ->
                DropdownMenuItem(
                    text = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    onClick = {
                        open = false
                        onSelect(item.id)
                    },
                    modifier = Modifier.heightIn(min = Sizes.touchTargetMin),
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.today_manage_babies)) },
                onClick = {
                    open = false
                    onManage()
                },
                modifier = Modifier.heightIn(min = Sizes.touchTargetMin),
            )
        }
    }
}
