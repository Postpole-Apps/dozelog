package com.postpole.dozelog.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.postpole.dozelog.R
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.ui.babies.BabiesScreen
import com.postpole.dozelog.ui.timer.BreastTimerScreen
import com.postpole.dozelog.ui.timer.LocalOpenTimer
import com.postpole.dozelog.ui.timer.PumpTimerScreen
import com.postpole.dozelog.ui.timer.SleepTimerScreen
import com.postpole.dozelog.ui.timer.TimerLaunch
import com.postpole.dozelog.ui.timer.TimerViewModel
import com.postpole.dozelog.ui.growth.GrowthScreen
import com.postpole.dozelog.ui.history.HistoryScreen
import com.postpole.dozelog.telemetry.TriggerParam
import com.postpole.dozelog.ui.pro.ProScreen
import com.postpole.dozelog.ui.pro.ProViewModel
import com.postpole.dozelog.ui.settings.SettingsScreen
import com.postpole.dozelog.ui.setup.SetupScreen
import com.postpole.dozelog.ui.shell.DozelogScaffold
import com.postpole.dozelog.ui.shell.TopLevelDestination
import com.postpole.dozelog.ui.today.BabySwitcherHost
import com.postpole.dozelog.ui.today.TodayScreen
import com.postpole.dozelog.ui.trends.TrendsScreen

object Routes {
    const val TODAY = "today"
    const val HISTORY = "history"
    const val TRENDS = "trends"
    const val GROWTH = "growth"
    const val SETTINGS = "settings"
    const val PRO = "pro"
    const val SETUP = "setup"
    const val BABIES = "babies"

    /** The timer routes. The nav argument is the baby; the type is in the route. */
    const val TIMER_BREAST_PATTERN = "timer/breast/{babyId}"
    const val TIMER_PUMP_PATTERN = "timer/pump/{babyId}"
    const val TIMER_SLEEP_PATTERN = "timer/sleep/{babyId}"

    /** The route for a timer type, or null for an entry type that has no timer. */
    fun timer(type: EntryType, babyId: String): String? = when (type) {
        EntryType.BREAST -> "timer/breast/$babyId"
        EntryType.PUMP -> "timer/pump/$babyId"
        EntryType.SLEEP -> "timer/sleep/$babyId"
        else -> null
    }

    /** The Pro route pattern; `trigger` is `settings`, `babies` or an `auto_*` value. */
    const val PRO_PATTERN = "pro?trigger={trigger}"

    fun pro(trigger: String) = "$PRO?trigger=$trigger"

    /** Setup until both flags are set; Today on every launch after that. */
    fun startDestination(setupComplete: Boolean, adultConfirmed: Boolean): String =
        if (setupComplete && adultConfirmed) TODAY else SETUP
}

@Composable
fun AppNavHost(
    startDestination: String,
    onScreen: (String) -> Unit = {},
    showProPrompts: Boolean = true,
    // Today's content and its top-bar baby switcher need Hilt; tests that only exercise the shell replace them.
    today: @Composable (PaddingValues, (TriggerParam) -> Unit) -> Unit = { padding, onOpenPro ->
        TodayScreen(padding, onOpenPro, showProPrompts)
    },
    todayTitle: (@Composable (onManageBabies: () -> Unit) -> Unit)? = { BabySwitcherHost(it) },
    // A tap on a timer notification: open that timer once, then report it handled.
    launchTimer: TimerLaunch? = null,
    onLaunchHandled: () -> Unit = {},
) {
    val navController = rememberNavController()
    val openTimer: (EntryType, String) -> Unit = { type, babyId ->
        Routes.timer(type, babyId)?.let { navController.navigate(it) }
    }
    val timerArgs = listOf(navArgument(TimerViewModel.BABY_ARG) { type = NavType.StringType })
    LaunchedEffect(launchTimer) {
        if (launchTimer != null) {
            if (startDestination == Routes.TODAY) openTimer(launchTimer.type, launchTimer.babyId)
            onLaunchHandled()
        }
    }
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
                    popUpTo(Routes.TODAY) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            }
        },
        onBack = if (route == Routes.SETTINGS) ({ navController.popBackStack() }) else null,
        onOpenSettings = if (topLevel != null) ({ navController.navigate(Routes.SETTINGS) }) else null,
        titleContent = if (route == Routes.TODAY && todayTitle != null) {
            { todayTitle { navController.navigate(Routes.BABIES) } }
        } else {
            null
        },
    ) { padding ->
        CompositionLocalProvider(LocalOpenTimer provides openTimer) {
        NavHost(navController = navController, startDestination = startDestination) {
            composable(Routes.TIMER_BREAST_PATTERN, arguments = timerArgs) {
                BreastTimerScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.TIMER_PUMP_PATTERN, arguments = timerArgs) {
                PumpTimerScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.TIMER_SLEEP_PATTERN, arguments = timerArgs) {
                SleepTimerScreen(onBack = { navController.popBackStack() })
            }
            composable(Routes.SETUP) {
                SetupScreen(
                    onDone = {
                        navController.navigate(Routes.TODAY) { popUpTo(Routes.SETUP) { inclusive = true } }
                    },
                )
            }
            composable(Routes.TODAY) {
                // Today hosts the Pro sheet and card itself, and only at its rest point.
                today(padding) { navController.navigate(Routes.pro(it.wire)) }
            }
            composable(Routes.HISTORY) { HistoryScreen(padding) }
            composable(Routes.TRENDS) { TrendsScreen(padding) }
            composable(Routes.GROWTH) { GrowthScreen(padding) }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    contentPadding = padding,
                    onOpenPro = { navController.navigate(Routes.pro(TriggerParam.SETTINGS.wire)) },
                    onOpenBabies = { navController.navigate(Routes.BABIES) },
                )
            }
            composable(Routes.BABIES) {
                BabiesScreen(
                    onBack = { navController.popBackStack() },
                    onOpenPro = { navController.navigate(Routes.pro(TriggerParam.BABIES.wire)) },
                )
            }
            composable(
                Routes.PRO_PATTERN,
                arguments = listOf(
                    navArgument(ProViewModel.TRIGGER_ARG) {
                        type = NavType.StringType
                        defaultValue = TriggerParam.SETTINGS.wire
                    },
                ),
            ) {
                ProScreen(onBack = { navController.popBackStack() })
            }
        }
        }
    }
}
