package com.postpole.dozelog

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.postpole.dozelog.ads.ConsentManager
import com.postpole.dozelog.data.ThemeMode
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.timers.TimerIntents
import com.postpole.dozelog.timers.TimerNotifier
import com.postpole.dozelog.ui.timer.TimerLaunch
import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.ui.AppNavHost
import com.postpole.dozelog.ui.MainViewModel
import com.postpole.dozelog.ui.theme.DozelogTheme
import com.postpole.dozelog.update.InAppUpdate
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    @Inject lateinit var telemetry: Telemetry
    @Inject lateinit var consent: ConsentManager

    private lateinit var update: InAppUpdate

    /** The timer a notification tap asked for; cleared once the nav host has opened it. */
    private var launchTimer by mutableStateOf<TimerLaunch?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        launchTimer = timerFrom(intent)
    }

    private fun timerFrom(intent: Intent?): TimerLaunch? {
        if (intent?.action != TimerNotifier.ACTION_OPEN) return null
        val type = intent.getStringExtra(TimerIntents.EXTRA_TIMER_TYPE)?.let { name -> EntryType.entries.firstOrNull { it.name == name } }
        val baby = intent.getStringExtra(TimerIntents.EXTRA_BABY_ID)
        return if (type != null && baby != null) TimerLaunch(type, baby) else null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) launchTimer = timerFrom(intent)
        update = InAppUpdate(this, onError = telemetry::recordNonFatal)
        if (savedInstanceState == null) update.check()
        setContent {
            val theme by viewModel.theme.collectAsStateWithLifecycle()
            val updateReady by update.readyToInstall.collectAsStateWithLifecycle()
            var dismissed by rememberSaveable { mutableStateOf(false) }
            val dark = when (theme.mode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            DozelogTheme(darkTheme = dark, dynamicColor = theme.dynamicColor) {
                // Blank for the instant it takes to read the two setup flags.
                val start by viewModel.startRoute.collectAsStateWithLifecycle()
                start?.let {
                    AppNavHost(
                        startDestination = it,
                        onScreen = viewModel::onScreen,
                        launchTimer = launchTimer,
                        onLaunchHandled = { launchTimer = null },
                    )
                }
                if (updateReady && !dismissed) {
                    AlertDialog(
                        onDismissRequest = { dismissed = true },
                        title = { Text(stringResource(R.string.update_ready_title)) },
                        text = { Text(stringResource(R.string.update_ready_message)) },
                        confirmButton = {
                            TextButton(onClick = update::completeUpdate) { Text(stringResource(R.string.update_restart)) }
                        },
                        dismissButton = {
                            TextButton(onClick = { dismissed = true }) { Text(stringResource(R.string.update_later)) }
                        },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // UMP consent runs on the first resume of each process; the SDK starts only after canRequestAds().
        consent.onActivityResumed(this)
    }

    override fun onDestroy() {
        update.release()
        super.onDestroy()
    }
}
