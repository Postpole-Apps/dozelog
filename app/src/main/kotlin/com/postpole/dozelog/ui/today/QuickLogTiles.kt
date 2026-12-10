package com.postpole.dozelog.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.LocalDrink
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.quicklog.QuickLogKind
import com.postpole.dozelog.ui.theme.DozelogShape
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing

private data class Tile(val kind: QuickLogKind, val icon: ImageVector, val title: Int, val subtitle: Int)

/** In this order. The timer issue inserts Breastfeed, Pump and Sleep to make the final order. */
private val TILES = listOf(
    Tile(QuickLogKind.BOTTLE, Icons.Outlined.LocalDrink, R.string.tile_bottle, R.string.tile_bottle_sub),
    Tile(QuickLogKind.DIAPER, Icons.Outlined.WaterDrop, R.string.tile_diaper, R.string.tile_diaper_sub),
    Tile(QuickLogKind.SOLIDS, Icons.Outlined.Restaurant, R.string.tile_solids, R.string.tile_solids_sub),
    Tile(QuickLogKind.NOTE, Icons.Outlined.EditNote, R.string.tile_note, R.string.tile_note_sub),
    Tile(QuickLogKind.GROWTH, Icons.Outlined.Straighten, R.string.tile_growth, R.string.tile_growth_sub),
)

/** The 2-column grid of quick-log tiles as rows, for a [androidx.compose.foundation.lazy.LazyColumn]. */
fun androidx.compose.foundation.lazy.LazyListScope.quickLogTileRows(enabled: Boolean, onOpen: (QuickLogKind) -> Unit) {
    TILES.chunked(2).forEachIndexed { index, row ->
        item(key = "tiles-$index") {
            Row(
                Modifier
                    .padding(horizontal = Sizes.screenMargin)
                    .padding(bottom = Spacing.s)
                    .fillMaxWidth()
                    .height(IntrinsicSize.Max),
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            ) {
                row.forEach { tile ->
                    QuickTile(tile, enabled, Modifier.weight(1f).fillMaxHeight()) { onOpen(tile.kind) }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun QuickTile(tile: Tile, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val title = stringResource(tile.title)
    val subtitle = stringResource(tile.subtitle)
    Row(
        modifier
            .heightIn(min = Sizes.quickTileMinHeight)
            .clip(DozelogShape.quickTile)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = "$title, $subtitle" }
            .padding(Spacing.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(tile.icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.padding(start = Spacing.m)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
