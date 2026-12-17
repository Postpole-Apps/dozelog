package com.postpole.dozelog.telemetry

import kotlinx.coroutines.CancellationException

/**
 * Runs [block] and never lets a failure out: a non-cancellation exception is reported once as a
 * [SanitizedThrowable] (class name and stack only, never the message) and the call returns null.
 * Reporting itself can never throw. For code that runs without a screen.
 */
inline fun <T> Telemetry.runGuarded(block: () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    reportQuietly(e)
    null
}

/** Runs every start-up step in order; a failing step is reported once and never blocks the ones after it. */
fun Telemetry.runInitSteps(vararg steps: () -> Unit) {
    steps.forEach { step -> runGuarded { step() } }
}

/** Reports [e] without ever throwing. */
fun Telemetry.reportQuietly(e: Throwable) {
    try {
        recordNonFatal(e)
    } catch (_: Exception) {
        // Reporting must never be the thing that crashes.
    }
}
