package com.postpole.dozelog.ui

import com.postpole.dozelog.telemetry.Telemetry
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch

/**
 * A screen flow must never crash the app. On any failure (cancellation never reaches `catch`) this records
 * one sanitised non-fatal through [Telemetry] and emits [fallback], the screen's existing loaded/empty
 * state. The flow then completes and the screen keeps showing the fallback.
 */
fun <T> Flow<T>.recoverTo(telemetry: Telemetry, fallback: () -> T): Flow<T> = catch { e ->
    try {
        telemetry.recordNonFatal(e)
    } catch (_: Exception) {
        // Reporting must never be the thing that crashes.
    }
    emit(fallback())
}
