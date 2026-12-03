package com.postpole.dozelog.telemetry

import java.util.concurrent.CopyOnWriteArrayList

/** Thread-safe fake sink that records what would have been handed to Firebase. */
class RecordingSink : TelemetrySink {
    val events = CopyOnWriteArrayList<Pair<String, Map<String, Any>>>()
    val userProperties = CopyOnWriteArrayList<Pair<String, String>>()
    val crashKeys = CopyOnWriteArrayList<Pair<String, Any>>()
    val breadcrumbs = CopyOnWriteArrayList<String>()
    val nonFatals = CopyOnWriteArrayList<Throwable>()

    override fun event(name: String, params: Map<String, Any>) { events += name to params }
    override fun userProperty(name: String, value: String) { userProperties += name to value }
    override fun crashKey(key: String, value: Any) { crashKeys += key to value }
    override fun breadcrumb(line: String) { breadcrumbs += line }
    override fun nonFatal(t: Throwable) { nonFatals += t }
}
