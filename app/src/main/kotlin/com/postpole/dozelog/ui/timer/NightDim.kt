package com.postpole.dozelog.ui.timer

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Brightness4
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.theme.Sizes

/** The screen brightness while Night dim is on. No permission is needed: it only touches this window. */
const val NIGHT_DIM_BRIGHTNESS = 0.05f

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

/** Dims this window to 5 % while [enabled], and gives the brightness back to the system on leave. */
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

/** The 48 dp Night dim toggle: Brightness4, with an on/off state for TalkBack. */
@Composable
fun NightDimButton(on: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val state = stringResource(if (on) R.string.state_on else R.string.state_off)
    IconButton(
        onClick = onToggle,
        modifier = modifier.size(Sizes.touchTargetMin).testTag(TAG_NIGHT_DIM).semantics { stateDescription = state },
    ) {
        Icon(Icons.Outlined.Brightness4, contentDescription = stringResource(R.string.cd_night_dim))
    }
}

const val TAG_NIGHT_DIM = "night_dim"
