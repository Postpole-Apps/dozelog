package com.postpole.dozelog.ui.quicklog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.domain.quicklog.StartTime
import com.postpole.dozelog.ui.theme.Spacing

private data class KindButtonSpec(val kind: DiaperKind, val icon: ImageVector, val label: Int)

private val KINDS = listOf(
    KindButtonSpec(DiaperKind.WET, Icons.Outlined.WaterDrop, R.string.diaper_wet),
    KindButtonSpec(DiaperKind.DIRTY, Icons.Outlined.Circle, R.string.diaper_dirty),
    KindButtonSpec(DiaperKind.MIXED, Icons.Outlined.Contrast, R.string.diaper_mixed),
    KindButtonSpec(DiaperKind.DRY, Icons.Outlined.Air, R.string.diaper_dry),
)

/**
 * One tap on a kind saves at the chosen time (default now) and closes the sheet, so tile plus kind is
 * two taps. There is no Save button. "Add note" opens an optional note first. Kinds are icon plus label.
 */
@Composable
fun DiaperSheet(
    env: QuickLogEnv,
    onDismiss: () -> Unit,
    initial: LogEntry? = null,
    onSave: (kind: DiaperKind, start: StartTime, note: String?) -> Unit,
) {
    QuickLogSheet(title = stringResource(R.string.sheet_diaper), onDismiss = onDismiss) { close ->
        var start by remember { mutableStateOf<StartTime>(initial?.let { editStart(it.startAt, env.zone) } ?: StartTime.Now) }
        var noteOpen by rememberSaveable { mutableStateOf(!initial?.note.isNullOrEmpty()) }
        var note by rememberSaveable { mutableStateOf(initial?.note.orEmpty()) }

        TimeRow(selected = start, onSelect = { start = it }, env = env)
        if (noteOpen) {
            NoteField(note, { note = it })
        } else {
            TextButton(onClick = { noteOpen = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.add_note))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.s), modifier = Modifier.padding(bottom = Spacing.l)) {
            KINDS.chunked(2).forEach { rowKinds ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                    rowKinds.forEach { spec ->
                        KindButton(spec, initial?.diaperKind == spec.kind, Modifier.weight(1f)) {
                            onSave(spec.kind, start, note.takeIf { noteOpen })
                            close()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun KindButton(spec: KindButtonSpec, current: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 96.dp).semantics { role = Role.Button },
        shape = RoundedCornerShape(20.dp),
        color = if (current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(Spacing.s),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(spec.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(30.dp))
            Text(
                stringResource(spec.label),
                style = MaterialTheme.typography.titleSmall,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
