package com.postpole.dozelog.ui.timer

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext

/** The window brightness while Night dim is on. Needs no permission: it only affects this window. */
const val NIGHT_DIM_BRIGHTNESS = 0.05f

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Sets the window brightness to [NIGHT_DIM_BRIGHTNESS] while [enabled], and restores the system value on leave. */
@Composable
fun NightDimEffect(enabled: Boolean) {
    val window = LocalContext.current.findActivity()?.window
    DisposableEffect(window, enabled) {
        if (window != null && enabled) {
            window.attributes = window.attributes.apply { screenBrightness = NIGHT_DIM_BRIGHTNESS }
        }
        onDispose {
            if (window != null) {
                window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
            }
        }
    }
}
