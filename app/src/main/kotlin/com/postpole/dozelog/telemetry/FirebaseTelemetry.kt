package com.postpole.dozelog.telemetry

import android.content.Context
import android.os.Bundle
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.postpole.dozelog.BuildConfig

/** Firebase-backed [Telemetry]: allowlist checks in [GuardedTelemetry], delivery in [FirebaseSink]. */
class FirebaseTelemetry(
    analytics: FirebaseAnalytics,
    crashlytics: FirebaseCrashlytics,
    debug: Boolean = BuildConfig.DEBUG,
) : Telemetry by GuardedTelemetry(FirebaseSink(analytics, crashlytics), debug)

private class FirebaseSink(
    private val analytics: FirebaseAnalytics,
    private val crashlytics: FirebaseCrashlytics,
) : TelemetrySink {

    override fun event(name: String, params: Map<String, Any>) {
        val bundle = Bundle()
        params.forEach { (key, value) ->
            when (value) {
                is Boolean -> bundle.putLong(key, if (value) 1L else 0L)
                is String -> bundle.putString(key, value)
            }
        }
        analytics.logEvent(name, bundle)
    }

    override fun userProperty(name: String, value: String) = analytics.setUserProperty(name, value)

    override fun crashKey(key: String, value: Any) {
        when (value) {
            is Boolean -> crashlytics.setCustomKey(key, value)
            is Int -> crashlytics.setCustomKey(key, value)
            is String -> crashlytics.setCustomKey(key, value)
        }
    }

    override fun breadcrumb(line: String) = crashlytics.log(line)

    override fun nonFatal(t: Throwable) = crashlytics.recordException(t)
}

/**
 * Returns the Firebase implementation when this app was built with a google-services.json
 * (the plugin then initialises [FirebaseApp] automatically), otherwise [NoOpTelemetry].
 */
fun createTelemetry(context: Context): Telemetry {
    val configured = runCatching { FirebaseApp.getApps(context).isNotEmpty() }.getOrDefault(false)
    if (!configured) return NoOpTelemetry
    return FirebaseTelemetry(FirebaseAnalytics.getInstance(context), FirebaseCrashlytics.getInstance())
}
