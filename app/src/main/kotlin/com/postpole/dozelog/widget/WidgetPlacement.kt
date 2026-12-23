package com.postpole.dozelog.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** Whether a home-screen widget is placed. A seam so tests control it. */
fun interface WidgetPlacement {
    fun isPlaced(): Boolean
}

/** Asks the system for the placed widget ids. Any failure reads as "not placed". */
class SystemWidgetPlacement @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : WidgetPlacement {
    override fun isPlaced(): Boolean = try {
        AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, DozelogWidgetProvider::class.java))
            .isNotEmpty()
    } catch (_: Exception) {
        false
    }
}
