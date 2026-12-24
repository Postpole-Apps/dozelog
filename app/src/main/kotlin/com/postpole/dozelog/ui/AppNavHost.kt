package com.postpole.dozelog.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.babies.BabiesScreen
import com.postpole.dozelog.ui.growth.GrowthScreen
import com.postpole.dozelog.ui.history.HistoryScreen
import com.postpole.dozelog.telemetry.TriggerParam
import com.postpole.dozelog.ui.pro.ProScreen
import com.postpole.dozelog.ui.pro.ProViewModel
import com.postpole.dozelog.domain.timer.TimerKind
import com.postpole.dozelog.ui.timer.BreastTimerScreen
import com.postpole.dozelog.ui.timer.PumpTimerScreen
import com.postpole.dozelog.ui.timer.SleepTimerScreen
import com.postpole.dozelog.ui.timer.TimerViewModel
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

    /** The Pro route pattern; `trigger` is `settings`, `babies` or an `auto_*` value. */
    const val PRO_PATTERN = "pro?trigger={trigger}"

    fun pro(trigger: String) = "$PRO?trigger=$trigger"

    /** The three timer screens. They have no toolbar, no ads and no Pro prompts. */
    const val TIMER_BREAST = "timer/breast/{babyId}"
    const val TIMER_PUMP = "timer/pump/{babyId}"
    const val TIMER_SLEEP = "timer/sleep/{babyId}"
    val TIMER_PATTERNS = setOf(TIMER_BREAST, TIMER_PUMP, TIMER_SLEEP)

    fun timer(kind: TimerKind, babyId: String) = "timer/${kind.name.lowercase()}/$babyId"

    /** Setup until both flags are set; Today on every launch after that. */
    fun startDestination(setupComplete: Boolean, adultConfirmed: Boolean): String =
        if (setupComplete && adultConfirmed) TODAY else SETUP
}

/** A timer route: `babyId` from the path, and the timer `kind` as a default argument for the view model. */
private fun NavGraphBuilder.timerDestination(
    route: String,
    kind: TimerKind,
    navController: NavController,
    content: @Composable (onBack: () -> Unit) -> Unit,
) {
    composable(
        route,
        arguments = listOf(
            navArgument(TimerViewModel.ARG_BABY_ID) { type = NavType.StringType },
            navArgument(TimerViewModel.ARG_KIND) {
                type = NavType.StringType
                defaultValue = kind.name
            },
        ),
    ) {
        content { navController.popBackStack() }
    }
}

@Composable
fun AppNavHost(
    startDestination: String,
    onScreen: (String) -> Unit = {},
    showProPrompts: Boolean = true,
    // Today's content and its top-bar baby switcher need Hilt; tests that only exercise the shell replace them.
    today: (@Composable (PaddingValues, (TriggerParam) -> Unit) -> Unit)? = null,
    // The baby switcher is the title of Today and History.
    todayTitle: (@Composable (onManageBabies: () -> Unit) -> Unit)? = { BabySwitcherHost(it) },
    // History needs Hilt too; tests that only exercise the shell replace it.
    history: (@Composable (PaddingValues) -> Unit)? = null,
    // A timer screen to open once (a notification tap); onRouteOpened clears it.
    openRoute: String? = null,
    onRouteOpened: () -> Unit = {},
) {
    val navController = rememberNavController()
    LaunchedEffect(openRoute) {
        if (openRoute != null) {
            if (startDestination == Routes.TODAY) {
                navController.navigate(openRoute) {
                    launchSingleTop = true
                    // Opening Today itself (a widget tap) clears whatever sits above it.
                    if (openRoute == Routes.TODAY) popUpTo(Routes.TODAY)
                }
            }
            onRouteOpened()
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
        titleContent = if ((route == Routes.TODAY || route == Routes.HISTORY) && todayTitle != null) {
            { todayTitle { navController.navigate(Routes.BABIES) } }
        } else {
            null
        },
    ) { padding ->
        NavHost(navController = navController, startDestination = startDestination) {
            composable(Routes.SETUP) {
                SetupScreen(
                    onDone = {
                        navController.navigate(Routes.TODAY) { popUpTo(Routes.SETUP) { inclusive = true } }
                    },
                )
            }
            composable(Routes.TODAY) {
                // Today hosts the Pro sheet and card itself, and only at its rest point.
                val onOpenPro = { trigger: TriggerParam -> navController.navigate(Routes.pro(trigger.wire)) }
                if (today != null) {
                    today(padding) { onOpenPro(it) }
                } else {
                    TodayScreen(
                        padding,
                        { onOpenPro(it) },
                        showProPrompts,
                        onOpenTimer = { kind, babyId -> navController.navigate(Routes.timer(kind, babyId)) },
                        backupCard = { com.postpole.dozelog.ui.today.BackupNudgeCard(it) },
                        checklistCard = { modifier, onStep ->
                            com.postpole.dozelog.ui.today.GettingStartedHost(
                                modifier,
                                onStep,
                                onOpenPro = { onOpenPro(TriggerParam.WIDGETS) },
                            )
                        },
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                    )
                }
            }
            timerDestination(Routes.TIMER_BREAST, TimerKind.BREAST, navController) { onBack -> BreastTimerScreen(onBack) }
            timerDestination(Routes.TIMER_PUMP, TimerKind.PUMP, navController) { onBack -> PumpTimerScreen(onBack) }
            timerDestination(Routes.TIMER_SLEEP, TimerKind.SLEEP, navController) { onBack -> SleepTimerScreen(onBack) }
            composable(Routes.HISTORY) {
                if (history != null) {
                    history(padding)
                } else {
                    HistoryScreen(padding, onOpenProForReport = { navController.navigate(Routes.pro(TriggerParam.PDF.wire)) })
                }
            }
            composable(Routes.TRENDS) {
                TrendsScreen(padding, onOpenPro = { navController.navigate(Routes.pro(TriggerParam.TRENDS_RANGE.wire)) })
            }
            composable(Routes.GROWTH) {
                GrowthScreen(padding, onOpenProForReport = { navController.navigate(Routes.pro(TriggerParam.PDF.wire)) })
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    contentPadding = padding,
                    onOpenPro = { navController.navigate(Routes.pro(TriggerParam.SETTINGS.wire)) },
                    onOpenBabies = { navController.navigate(Routes.BABIES) },
                    onOpenProForPdf = { navController.navigate(Routes.pro(TriggerParam.PDF.wire)) },
                    onDataDeleted = {
                        navController.navigate(Routes.SETUP) { popUpTo(navController.graph.id) { inclusive = true } }
                    },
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
