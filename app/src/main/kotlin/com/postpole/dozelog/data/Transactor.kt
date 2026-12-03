package com.postpole.dozelog.data

import androidx.room.withTransaction
import java.time.Clock

/** A thin wrapper over [withTransaction] so repositories can group writes atomically. */
class Transactor(private val db: AppDatabase) {
    suspend fun <R> run(block: suspend () -> R): R = db.withTransaction { block() }
}

/** The one rule for `updatedAt`: strictly greater than [previous], even if the clock moved back. */
fun nextUpdatedAt(clock: Clock, previous: Long): Long = maxOf(clock.millis(), previous + 1)
