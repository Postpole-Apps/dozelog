package com.postpole.dozelog.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun updater(): WidgetUpdater
}

/**
 * The home-screen widget (Pro). Android calls [onUpdate] when a widget is added and every 30 minutes; the
 * [WidgetUpdater] also re-renders on data changes while the app process is alive. Not exported beyond the
 * system's widget host.
 */
class DozelogWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        try {
            val updater = EntryPointAccessors.fromApplication(context.applicationContext, WidgetEntryPoint::class.java).updater()
            CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
                try {
                    withTimeout(BOUND_MS) { updater.refresh() }
                } catch (_: Exception) {
                    // Timeout or anything uncaught: the next update or data change renders again.
                } finally {
                    pending?.finish()
                }
            }
        } catch (_: Exception) {
            pending?.finish()
        }
    }

    private companion object {
        const val BOUND_MS = 8_000L
    }
}
