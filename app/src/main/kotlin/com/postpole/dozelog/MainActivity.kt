package com.postpole.dozelog

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.postpole.dozelog.ads.ConsentManager
import com.postpole.dozelog.applock.AppLockViewModel
import com.postpole.dozelog.applock.AppLockWindow
import com.postpole.dozelog.applock.BiometricAuthenticator
import com.postpole.dozelog.applock.LockGate
import com.postpole.dozelog.ui.applock.AppLockScreen
import com.postpole.dozelog.data.DatabaseState
import com.postpole.dozelog.data.ThemeMode
import com.postpole.dozelog.ui.recovery.RecoveryHost
import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.telemetry.TriggerParam
import com.postpole.dozelog.domain.timer.TimerKind
import com.postpole.dozelog.ui.AppNavHost
import com.postpole.dozelog.ui.MainViewModel
import com.postpole.dozelog.ui.Routes
import com.postpole.dozelog.ui.theme.DozelogTheme
import com.postpole.dozelog.update.InAppUpdate
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private val lockViewModel: AppLockViewModel by viewModels()

    @Inject lateinit var telemetry: Telemetry
    @Inject lateinit var consent: ConsentManager
    @Inject lateinit var authenticator: BiometricAuthenticator

    private lateinit var update: InAppUpdate

    /** A timer screen to open, from a notification tap. Cleared once the nav host has opened it. */
    private val timerRoute = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) timerRoute.value = timerRouteFrom(intent)
        // Secure from the very first frame; the effect in setContent relaxes it once the setting says the lock is off.
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        authenticator.attach(this)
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
                val dbState by viewModel.databaseState.collectAsStateWithLifecycle()
                val gate by lockViewModel.gate.collectAsStateWithLifecycle()
                val lockEnabled by lockViewModel.lockEnabled.collectAsStateWithLifecycle()
                // A blank recents thumbnail for as long as the lock is on (not only while locked).
                SideEffect { AppLockWindow.apply(this@MainActivity, lockEnabled, gate) }
                when (gate) {
                    LockGate.LOADING -> Unit
                    LockGate.LOCKED -> AppLockScreen(onUnlock = lockViewModel::unlock)
                    LockGate.OPEN -> {
                        if (dbState == DatabaseState.UNREADABLE) RecoveryHost()
                        start?.takeIf { dbState == DatabaseState.HEALTHY }?.let {
                            AppNavHost(
                                startDestination = it,
                                onScreen = viewModel::onScreen,
                                openRoute = timerRoute.value,
                                onRouteOpened = { timerRoute.value = null },
                            )
                        }
                    }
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        timerRoute.value = timerRouteFrom(intent)
    }

    private fun timerRouteFrom(intent: Intent?): String? {
        // Widget taps: only these two fixed routes can be opened this way.
        if (intent?.getBooleanExtra(EXTRA_OPEN_PRO, false) == true) return Routes.pro(TriggerParam.WIDGETS.wire)
        if (intent?.getBooleanExtra(EXTRA_OPEN_TODAY, false) == true) return Routes.TODAY
        val kind = TimerKind.fromWire(intent?.getStringExtra(EXTRA_TIMER_KIND)) ?: return null
        val babyId = intent?.getStringExtra(EXTRA_TIMER_BABY_ID) ?: return null
        return Routes.timer(kind, babyId)
    }

    override fun onStart() {
        super.onStart()
        lockViewModel.onForegrounded(SystemClock.elapsedRealtime())
    }

    override fun onStop() {
        lockViewModel.onBackgrounded(SystemClock.elapsedRealtime())
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        // UMP consent runs on the first resume of each process; the SDK starts only after canRequestAds().
        consent.onActivityResumed(this)
    }

    override fun onDestroy() {
        authenticator.detach(this)
        update.release()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_TIMER_KIND = "timer_kind"
        const val EXTRA_TIMER_BABY_ID = "timer_baby_id"
        const val EXTRA_OPEN_PRO = "open_pro"
        const val EXTRA_OPEN_TODAY = "open_today"
    }
}
