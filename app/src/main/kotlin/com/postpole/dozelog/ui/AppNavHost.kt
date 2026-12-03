package com.postpole.dozelog.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.growth.GrowthScreen
import com.postpole.dozelog.ui.history.HistoryScreen
import com.postpole.dozelog.ui.pro.ProScreen
import com.postpole.dozelog.ui.settings.SettingsScreen
import com.postpole.dozelog.ui.shell.DozelogScaffold
import com.postpole.dozelog.ui.shell.TopLevelDestination
import com.postpole.dozelog.ui.today.TodayScreen
import com.postpole.dozelog.ui.trends.TrendsScreen

object Routes {
    const val TODAY = "today"
    const val HISTORY = "history"
    const val TRENDS = "trends"
    const val GROWTH = "growth"
    const val SETTINGS = "settings"
    const val PRO = "pro"
}

@Composable
fun AppNavHost(onScreen: (String) -> Unit = {}) {
    val navController = rememberNavController()
    DisposableEffect(navController) {
        val listener = NavController.OnDestinationChangedListener { _, destination, _ ->
            destination.route?.let(onScreen)
        }
        navController.addOnDestinationChangedListener(listener)
        onDispose { navController.removeOnDestinationChangedListener(listener) }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val route = backStackEntry?.destination?.route
    val topLevel = TopLevelDestination.entries.firstOrNull { it.route == route }

    // One scaffold around the NavHost so the floating toolbar never moves between destinations.
    DozelogScaffold(
        title = when {
            topLevel != null -> stringResource(topLevel.label)
            route == Routes.SETTINGS -> stringResource(R.string.nav_settings)
            else -> null // Pro brings its own top bar.
        },
        selected = topLevel,
        onSelect = { destination ->
            if (destination.route != route) {
                navController.navigate(destination.route) {
                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        },
        onBack = if (route == Routes.SETTINGS) ({ navController.popBackStack() }) else null,
        onOpenSettings = if (topLevel != null) ({ navController.navigate(Routes.SETTINGS) }) else null,
    ) { padding ->
        NavHost(navController = navController, startDestination = Routes.TODAY) {
            composable(Routes.TODAY) { TodayScreen(padding) }
            composable(Routes.HISTORY) { HistoryScreen(padding) }
            composable(Routes.TRENDS) { TrendsScreen(padding) }
            composable(Routes.GROWTH) { GrowthScreen(padding) }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    contentPadding = padding,
                    onOpenPro = { navController.navigate(Routes.PRO) },
                )
            }
            composable(Routes.PRO) {
                ProScreen(onBack = { navController.popBackStack() })
            }
        }
    }
}
