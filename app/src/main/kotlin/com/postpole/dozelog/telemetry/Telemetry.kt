package com.postpole.dozelog.telemetry

/** Custom Crashlytics keys. These are the only ones. */
enum class CrashKey(val wire: String) {
    SCREEN("screen"), DB_SCHEMA_VERSION("db_schema_version"), ENTITLEMENT("entitlement"), TIMER_RUNNING("timer_running");

    fun accepts(value: Any): Boolean = when (this) {
        SCREEN -> value is ScreenName
        DB_SCHEMA_VERSION -> value is Int
        ENTITLEMENT -> value is EntitlementParam
        TIMER_RUNNING -> value is Boolean
    }
}

/** The only lines that ever go to the Crashlytics log. */
enum class Breadcrumb(val wire: String) {
    APP_START("app_start"), DB_OPEN("db_open"), TIMER_START("timer_start"), TIMER_STOP("timer_stop"),
    EXPORT_START("export_start"), EXPORT_DONE("export_done"), BACKUP_START("backup_start"),
    RESTORE_START("restore_start"), PURCHASE_FLOW("purchase_flow"), CONSENT_FLOW("consent_flow"),
}

/**
 * The only analytics + crash reporting seam. Nothing else in the app talks to Firebase.
 * There is deliberately no setUserId and no free-form event, param, key or log line.
 */
interface Telemetry {
    /** Param values are [TelemetryValue] or Boolean only; anything else is rejected. */
    fun log(event: AllowedEvent, params: Map<AllowedParam, Any> = emptyMap())

    fun screen(screen: ScreenName)

    /** The only user property. */
    fun setEntitlement(value: EntitlementParam)

    fun crashKey(key: CrashKey, value: Any)

    fun breadcrumb(b: Breadcrumb)

    /** Records a [SanitizedThrowable]; the original message is never sent. */
    fun recordNonFatal(t: Throwable)
}

/** Raw destination, already reduced to wire strings, Booleans and Ints. */
interface TelemetrySink {
    fun event(name: String, params: Map<String, Any>)
    fun userProperty(name: String, value: String)
    fun crashKey(key: String, value: Any)
    fun breadcrumb(line: String)
    fun nonFatal(t: Throwable)
}

/**
 * Validates every call against the allowlist, then forwards to [sink]. With [debug] a violation
 * throws [IllegalArgumentException]; otherwise the offending param/key is dropped (the event is
 * still logged). Messages name the types only, never the values.
 */
class GuardedTelemetry(
    private val sink: TelemetrySink,
    private val debug: Boolean,
) : Telemetry {

    override fun log(event: AllowedEvent, params: Map<AllowedParam, Any>) {
        val wire = LinkedHashMap<String, Any>()
        for ((param, value) in params) {
            val problem = when {
                param !in event.params -> "Param ${param.wire} is not allowed on ${event.wire}"
                !param.accepts(value) -> "Value of type ${value.javaClass.simpleName} is not allowed for ${param.wire}"
                else -> null
            }
            if (problem != null) {
                if (debug) throw IllegalArgumentException(problem)
                continue
            }
            wire[param.wire] = if (value is TelemetryValue) value.wire else value
        }
        sink.event(event.wire, wire)
    }

    override fun screen(screen: ScreenName) {
        log(AllowedEvent.SCREEN_VIEW, mapOf(AllowedParam.SCREEN to screen))
        crashKey(CrashKey.SCREEN, screen)
    }

    override fun setEntitlement(value: EntitlementParam) {
        sink.userProperty("entitlement", value.wire)
        crashKey(CrashKey.ENTITLEMENT, value)
    }

    override fun crashKey(key: CrashKey, value: Any) {
        if (!key.accepts(value)) {
            if (debug) throw IllegalArgumentException("Value of type ${value.javaClass.simpleName} is not allowed for ${key.wire}")
            return
        }
        sink.crashKey(key.wire, if (value is TelemetryValue) value.wire else value)
    }

    override fun breadcrumb(b: Breadcrumb) = sink.breadcrumb(b.wire)

    override fun recordNonFatal(t: Throwable) = sink.nonFatal(SanitizedThrowable.of(t))
}
