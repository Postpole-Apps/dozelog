package com.postpole.dozelog.ui.timer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.delay
import java.time.Clock

/** The clock the timer UI reads. Tests provide their own; the app uses the system clock. */
val LocalTimerClock = staticCompositionLocalOf<Clock> { Clock.systemUTC() }

/** The wall time in epoch ms, refreshed at the top of every [periodMs]. Nothing is stored per tick. */
@Composable
fun rememberNowMs(periodMs: Long = ONE_SECOND_MS): State<Long> {
    val clock = LocalTimerClock.current
    val now = remember(clock) { mutableLongStateOf(clock.millis()) }
    LaunchedEffect(clock, periodMs) {
        while (true) {
            val at = clock.millis()
            now.longValue = at
            delay(periodMs - at % periodMs)
        }
    }
    return now
}

private const val ONE_SECOND_MS = 1000L
