package com.postpole.dozelog.data

import androidx.room.withTransaction
import javax.inject.Inject
import javax.inject.Singleton

/** Thin wrapper over Room's `withTransaction`, so repositories don't depend on the database. */
@Singleton
class Transactor @Inject constructor(private val db: AppDatabase) {
    suspend fun <R> inTransaction(block: suspend () -> R): R = db.withTransaction(block)
}

/**
 * `updatedAt` for a write: `max(clock, previous + 1)`, so it strictly increases even when the clock
 * stands still or goes backwards. Written by the repository layer only. [previous] is the highest
 * `updatedAt` the write must beat; null on first insert.
 */
internal fun nextUpdatedAt(nowMs: Long, vararg previous: Long): Long =
    previous.maxOrNull()?.let { maxOf(nowMs, it + 1) } ?: nowMs
