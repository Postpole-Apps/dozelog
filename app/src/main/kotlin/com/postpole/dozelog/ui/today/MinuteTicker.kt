package com.postpole.dozelog.ui.today

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.time.Clock
import java.time.Instant

/** Emits the current instant at the start of every minute, never every second. */
interface MinuteTicker {
    val ticks: Flow<Instant>
}

class ClockMinuteTicker(private val clock: Clock) : MinuteTicker {
    override val ticks: Flow<Instant> = flow {
        while (true) {
            val now = clock.instant()
            emit(now)
            delay(MS_PER_MINUTE - now.toEpochMilli() % MS_PER_MINUTE)
        }
    }

    private companion object {
        const val MS_PER_MINUTE = 60_000L
    }
}
