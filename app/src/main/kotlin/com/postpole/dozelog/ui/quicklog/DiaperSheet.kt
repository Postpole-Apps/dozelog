package com.postpole.dozelog.ui.quicklog

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Air
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Contrast
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing
import java.time.Instant
import java.time.ZoneId

private data class KindButton(val kind: DiaperKind, val label: Int, val icon: ImageVector)

private val KIND_BUTTONS = listOf(
    KindButton(DiaperKind.WET, R.string.diaper_wet, Icons.Outlined.WaterDrop),
    KindButton(DiaperKind.DIRTY, R.string.diaper_dirty, Icons.Outlined.Circle),
    KindButton(DiaperKind.MIXED, R.string.diaper_mixed, Icons.Outlined.Contrast),
    KindButton(DiaperKind.DRY, R.string.diaper_dry, Icons.Outlined.Air),
)

/**
 * One tap on a kind saves at the chosen time and closes the sheet (tile + kind = 2 taps). There is no
 * Save button. "Add note" opens an optional note first.
 */
@Composable
fun DiaperSheet(
    now: () -> Instant,
    zone: ZoneId,
    is24Hour: Boolean,
    onSave: (QuickLogRequest.Diaper) -> Unit,
    onDismiss: () -> Unit,
) {
    val time = rememberTimeChoice()
    var showNote by rememberSaveable { mutableStateOf(false) }
    var note by rememberSaveable { mutableStateOf("") }
    QuickLogSheet(title = stringResource(R.string.sheet_diaper), onDismiss = onDismiss, onSave = null) {
        KIND_BUTTONS.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                row.forEach { button ->
                    KindTile(button, Modifier.weight(1f)) {
                        onSave(QuickLogRequest.Diaper(button.kind, time.resolve(now(), zone), note))
                    }
                }
            }
        }
        TimeRow(time, is24Hour)
        if (showNote) {
            NoteField(note, { note = it })
        } else {
            TextButton(onClick = { showNote = true }, modifier = Modifier.height(Sizes.touchTargetMin)) {
                Text(stringResource(R.string.add_note))
            }
        }
    }
}

@Composable
private fun KindTile(button: KindButton, modifier: Modifier, onClick: () -> Unit) {
    val label = stringResource(button.label)
    Surface(
        modifier = modifier.heightIn(min = 96.dp).clickable(role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(button.icon, contentDescription = null, modifier = Modifier.size(30.dp), tint = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}
