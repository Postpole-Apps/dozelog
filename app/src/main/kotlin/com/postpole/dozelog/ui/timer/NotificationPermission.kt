package com.postpole.dozelog.ui.timer

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.postpole.dozelog.R
import com.postpole.dozelog.ui.theme.Sizes
import com.postpole.dozelog.ui.theme.Spacing

/** Whether the app may post notifications right now: re-read every time the screen resumes. */
@Composable
fun rememberNotificationsEnabled(): MutableState<Boolean> {
    val context = LocalContext.current
    val enabled = remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        enabled.value = NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
    return enabled
}

/** Opens this app's notification settings. */
fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
}

/** One short line of why, shown before the system prompt. "Not now" is not a refusal and is not counted as one. */
@Composable
fun NotificationRationaleDialog(onContinue: () -> Unit, onNotNow: () -> Unit) {
    AlertDialog(
        onDismissRequest = onNotNow,
        text = { Text(stringResource(R.string.notif_rationale)) },
        confirmButton = { TextButton(onClick = onContinue) { Text(stringResource(R.string.notif_rationale_continue)) } },
        dismissButton = { TextButton(onClick = onNotNow) { Text(stringResource(R.string.notif_rationale_not_now)) } },
    )
}

/** "Notifications are off": a dismissible card on the timer screen. The timer keeps running in the app either way. */
@Composable
fun NotificationDeniedCard(onOpenSettings: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(Modifier.padding(start = Sizes.cardPadding, top = Spacing.s, bottom = Sizes.cardPadding), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
                Text(
                    stringResource(R.string.notif_denied_body),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = Spacing.s),
                )
                FilledTonalButton(onClick = onOpenSettings) { Text(stringResource(R.string.notif_open_settings)) }
            }
            IconButton(onClick = onDismiss, modifier = Modifier.size(Sizes.touchTargetMin)) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.pro_prompt_close))
            }
        }
    }
}
