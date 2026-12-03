package com.postpole.dozelog.ui.shell

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.Routes
import com.postpole.dozelog.ui.theme.DozelogShape
import com.postpole.dozelog.ui.theme.Sizes

/** The four destinations reachable from the floating toolbar. */
enum class TopLevelDestination(
    val route: String,
    @param:StringRes val label: Int,
    val filledIcon: ImageVector,
    val outlinedIcon: ImageVector,
) {
    Today(Routes.TODAY, R.string.nav_today, Icons.Filled.Today, Icons.Outlined.Today),
    History(Routes.HISTORY, R.string.nav_history, Icons.Filled.History, Icons.Outlined.History),
    Trends(Routes.TRENDS, R.string.nav_trends, Icons.Filled.BarChart, Icons.Outlined.BarChart),
    Growth(Routes.GROWTH, R.string.nav_growth, Icons.Filled.Straighten, Icons.Outlined.Straighten),
}

/** From this font scale up, the toolbar drops its labels and shows icons only. */
const val ICONS_ONLY_FONT_SCALE = 1.5f

private val ItemWidth = 60.dp

@Composable
fun FloatingToolbar(
    selected: TopLevelDestination,
    onSelect: (TopLevelDestination) -> Unit,
    modifier: Modifier = Modifier,
) {
    val iconsOnly = LocalDensity.current.fontScale >= ICONS_ONLY_FONT_SCALE
    Surface(
        modifier = modifier.size(Sizes.floatingToolbarWidth, Sizes.floatingToolbarHeight),
        shape = DozelogShape.floatingToolbar,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shadowElevation = 6.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TopLevelDestination.entries.forEach { destination ->
                ToolbarItem(
                    destination = destination,
                    active = destination == selected,
                    iconsOnly = iconsOnly,
                    onClick = { onSelect(destination) },
                )
            }
        }
    }
}

@Composable
private fun ToolbarItem(
    destination: TopLevelDestination,
    active: Boolean,
    iconsOnly: Boolean,
    onClick: () -> Unit,
) {
    val label = stringResource(destination.label)
    val scheme = MaterialTheme.colorScheme
    val contentColor = if (active) scheme.onSecondaryContainer else scheme.onSurfaceVariant
    val background = if (active) scheme.secondaryContainer else Color.Transparent
    Box(
        modifier = Modifier
            .size(ItemWidth, Sizes.toolbarItem)
            .clip(DozelogShape.toolbarItemActive)
            .background(background)
            .selectable(selected = active, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = if (active) destination.filledIcon else destination.outlinedIcon,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = contentColor,
            )
            if (!iconsOnly) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                )
            }
        }
    }
}
