package com.postpole.dozelog.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.LocalDrink
import androidx.compose.material.icons.outlined.RadioButtonChecked
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing

/** [timer] is the timer type a tile opens instead of a sheet; null for the sheet tiles. */
enum class QuickLog(val icon: ImageVector, val title: Int, val subtitle: Int, val timer: EntryType? = null) {
    BREAST(Icons.Outlined.RadioButtonChecked, R.string.tile_breastfeed, R.string.tile_breastfeed_sub, EntryType.BREAST),
    BOTTLE(Icons.Outlined.LocalDrink, R.string.tile_bottle, R.string.tile_bottle_sub),
    PUMP(Icons.Outlined.Compress, R.string.tile_pump, R.string.tile_pump_sub, EntryType.PUMP),
    SLEEP(Icons.Outlined.Bedtime, R.string.tile_sleep, R.string.tile_sleep_sub, EntryType.SLEEP),
    DIAPER(Icons.Outlined.WaterDrop, R.string.tile_diaper, R.string.tile_diaper_sub),
    SOLIDS(Icons.Outlined.Restaurant, R.string.tile_solids, R.string.tile_solids_sub),
    NOTE(Icons.Outlined.EditNote, R.string.tile_note, R.string.tile_note_sub),
    GROWTH(Icons.Outlined.Straighten, R.string.tile_growth, R.string.tile_growth_sub),
}

/** The tiles in grid order: Breastfeed, Bottle, Pump, Sleep, Diaper, Solids, Note, Growth. */
val QUICK_LOG_TILES = QuickLog.entries.toList()

/** The tile a timer type belongs to. */
fun quickLogFor(type: EntryType): QuickLog? = QuickLog.entries.firstOrNull { it.timer == type }

/**
 * A 2-column grid with 8 dp gaps. Each tile is one button and grows with the font. A tile in [running]
 * shows its elapsed text as the subtitle ("Running · 12m") on `primaryContainer`.
 */
@Composable
fun QuickLogGrid(
    tiles: List<QuickLog>,
    onTile: (QuickLog) -> Unit,
    modifier: Modifier = Modifier,
    running: Map<QuickLog, String> = emptyMap(),
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        tiles.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Spacing.s)) {
                row.forEach { tile -> QuickLogTile(tile, running[tile], Modifier.weight(1f).fillMaxHeight()) { onTile(tile) } }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun QuickLogTile(tile: QuickLog, elapsed: String?, modifier: Modifier, onClick: () -> Unit) {
    val active = elapsed != null
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = Sizes.quickTileMinHeight).semantics { role = Role.Button },
        shape = RoundedCornerShape(20.dp),
        color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        contentColor = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
    ) {
        Row(Modifier.padding(Spacing.m), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    tile.icon,
                    contentDescription = null,
                    tint = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Column(Modifier.padding(start = Spacing.m)) {
                Text(
                    stringResource(tile.title),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (elapsed != null) stringResource(R.string.tile_running, elapsed) else stringResource(tile.subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
