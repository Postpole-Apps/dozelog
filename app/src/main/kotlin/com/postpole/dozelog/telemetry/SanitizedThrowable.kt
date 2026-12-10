package com.postpole.dozelog.telemetry

/**
 * What Crashlytics receives instead of the original exception: the original class name as the
 * message (the original message may hold a note, an amount or a name), the original stack trace
 * and a sanitised cause chain.
 */
class SanitizedThrowable private constructor(
    className: String,
    cause: Throwable?,
) : Throwable(className, cause) {

    companion object {
        private const val MAX_DEPTH = 10

        fun of(original: Throwable): SanitizedThrowable = build(original, 0)

        /** Fallback when sanitising itself fails. */
        fun unknown(): SanitizedThrowable = SanitizedThrowable("unknown", null)

        private fun build(t: Throwable, depth: Int): SanitizedThrowable {
            val cause = t.cause?.takeIf { it !== t && depth < MAX_DEPTH }?.let { build(it, depth + 1) }
            return SanitizedThrowable(t.javaClass.name, cause).also { it.stackTrace = t.stackTrace }
        }
    }
}
