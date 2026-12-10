package com.postpole.dozelog.telemetry

/**
 * Sanitises uncaught (fatal) crashes the same way non-fatal reports are: the throwable and its
 * cause chain become [SanitizedThrowable]s (class name only, original stack kept), then the
 * previous default handler, which is Crashlytics', records it.
 */
class FatalCrashSanitizer private constructor(
    private val previous: Thread.UncaughtExceptionHandler?,
) : Thread.UncaughtExceptionHandler {

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        val safe = try {
            SanitizedThrowable.of(throwable)
        } catch (_: Throwable) {
            // Never forward the raw throwable: it may carry a message.
            SanitizedThrowable.unknown()
        }
        previous?.uncaughtException(thread, safe)
    }

    companion object {
        /** Wraps the current default handler. Call early, after Crashlytics has installed its own. */
        fun install() {
            val current = Thread.getDefaultUncaughtExceptionHandler()
            if (current is FatalCrashSanitizer) return
            Thread.setDefaultUncaughtExceptionHandler(FatalCrashSanitizer(current))
        }
    }
}
