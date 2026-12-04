package com.postpole.dozelog.telemetry

/** Used when Firebase isn't configured: every call is safe and does nothing. */
object NoOpTelemetry : Telemetry {
    override fun log(event: AllowedEvent, params: Map<AllowedParam, Any>) = Unit
    override fun screen(screen: ScreenName) = Unit
    override fun setEntitlement(value: EntitlementParam) = Unit
    override fun crashKey(key: CrashKey, value: Any) = Unit
    override fun breadcrumb(b: Breadcrumb) = Unit
    override fun recordNonFatal(t: Throwable) = Unit
}
