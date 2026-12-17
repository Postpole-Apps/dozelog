package com.postpole.dozelog.ui.shell

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.theme.DozelogShape
import com.postpole.dozelog.ui.theme.Sizes

/** How the banner slot tells [DozelogScaffold] whether it currently takes space (LOADING or LOADED). */
val LocalAdSlotReservation = compositionLocalOf<(Boolean) -> Unit> { {} }

/**
 * App chrome: a top app bar, content, a floating toolbar at the bottom-left and an optional FAB
 * at the bottom-right. Content scrolls under the toolbar, which never moves.
 *
 * @param title top bar title, or null for no top bar.
 * @param selected the active toolbar destination, or null to hide the toolbar.
 * @param onBack shows a back arrow when non-null.
 * @param onOpenSettings shows the Settings action when non-null.
 * @param fab optional 56 dp FAB content.
 * @param bottomBar banner slot (`AdBannerSlot`); the toolbar and FAB sit at 91 dp while it is LOADING or
 *   LOADED, and at 40 dp when it is null, hidden or collapsed.
 * @param content receives the padding that keeps the last row clear of the toolbar.
 */
@Composable
fun DozelogScaffold(
    title: String?,
    selected: TopLevelDestination?,
    onSelect: (TopLevelDestination) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    fab: (@Composable () -> Unit)? = null,
    bottomBar: (@Composable () -> Unit)? = null,
    titleContent: (@Composable () -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    // The slot reports whether it is LOADING or LOADED; hidden or collapsed it takes no space.
    var adReserved by remember { mutableStateOf(false) }
    val lifted = if (bottomBar != null && adReserved) Sizes.liftedBottomWithAd else Sizes.liftedBottomNoAd
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomPadding = if (selected != null || fab != null) {
        lifted + Sizes.floatingToolbarHeight + Sizes.fabGap + navInset
    } else {
        navInset
    }

    Box(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxSize()) {
            if (title != null) {
                DozelogTopBar(title = title, onBack = onBack, onOpenSettings = onOpenSettings, titleContent = titleContent)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                content(PaddingValues(bottom = bottomPadding))
            }
        }

        if (bottomBar != null) {
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars)) {
                CompositionLocalProvider(LocalAdSlotReservation provides { adReserved = it }) { bottomBar() }
            }
        }

        if (selected != null) {
            FloatingToolbar(
                selected = selected,
                onSelect = onSelect,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(start = Sizes.screenMargin, bottom = lifted),
            )
        }

        if (fab != null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(end = Sizes.screenMargin, bottom = lifted)
                    .size(Sizes.fab),
                shape = DozelogShape.fab,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shadowElevation = 6.dp,
            ) {
                Box(contentAlignment = Alignment.Center) { fab() }
            }
        }
    }
}

@Composable
private fun DozelogTopBar(
    title: String,
    onBack: (() -> Unit)?,
    onOpenSettings: (() -> Unit)?,
    titleContent: (@Composable () -> Unit)?,
) {
    Row(
        modifier = Modifier
            .statusBarsPadding()
            .fillMaxWidth()
            .heightIn(min = Sizes.topAppBar)
            .padding(horizontal = if (onBack != null) 4.dp else Sizes.screenMargin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.size(Sizes.touchTargetMin)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.back),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.width(8.dp))
        }
        if (titleContent != null) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { titleContent() }
        } else {
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onOpenSettings != null) {
            IconButton(onClick = onOpenSettings, modifier = Modifier.size(Sizes.touchTargetMin)) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = stringResource(R.string.cd_settings),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
