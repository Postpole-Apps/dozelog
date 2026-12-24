package com.postpole.dozelog.ui.settings

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.postpole.dozelog.BuildConfig
import com.postpole.dozelog.R
import com.postpole.dozelog.applock.AppLockViewModel
import com.postpole.dozelog.data.ThemeMode
import com.postpole.dozelog.domain.reminder.FeedReminderPolicy
import com.postpole.dozelog.data.BackupRepository
import com.postpole.dozelog.data.RestoreFailure
import com.postpole.dozelog.data.RestoreResult
import com.postpole.dozelog.domain.report.ReportAccess
import com.postpole.dozelog.domain.timer.NotificationPermissionPolicy
import com.postpole.dozelog.ui.timer.NotificationRationaleDialog
import com.postpole.dozelog.ui.timer.openNotificationSettings
import com.postpole.dozelog.ui.timer.rememberNotificationsEnabled
import com.postpole.dozelog.ui.theme.Sizes

private const val BACKUP_FILE_NAME = "dozelog-backup.json"

@Composable
fun SettingsScreen(
    contentPadding: PaddingValues,
    onOpenPro: () -> Unit,
    onOpenBabies: () -> Unit,
    onOpenProForPdf: () -> Unit,
    onDataDeleted: () -> Unit = {},
    viewModel: SettingsViewModel = hiltViewModel(),
    appLock: AppLockViewModel = hiltViewModel(),
) {
    val deleteDialogOpen by viewModel.deleteDialogOpen.collectAsStateWithLifecycle()
    val isPro by viewModel.isPro.collectAsStateWithLifecycle()
    val privacyOptionsRequired by viewModel.privacyOptionsRequired.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val dynamicColor by viewModel.dynamicColor.collectAsStateWithLifecycle()
    val lastBackupAt by viewModel.lastBackupAt.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val feedReminderEnabled by viewModel.feedReminderEnabled.collectAsStateWithLifecycle()
    val feedReminderMin by viewModel.feedReminderIntervalMin.collectAsStateWithLifecycle()
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.setFeedReminderEnabled(true) else viewModel.onFeedReminderPromptDenied()
    }
    val notifDenialCount by viewModel.notifDenialCount.collectAsStateWithLifecycle()
    val notificationsEnabled = rememberNotificationsEnabled()
    var showRationale by rememberSaveable { mutableStateOf(false) }
    // Storage Access Framework: no storage permission. A cancelled picker returns a null Uri.
    val backupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(BackupRepository.MIME_TYPE),
    ) { uri -> viewModel.backUpTo(uri) }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        viewModel.previewRestoreFrom(uri)
    }
    val autoBackupOn by viewModel.autoBackupOn.collectAsStateWithLifecycle()
    val autoBackupAttention by viewModel.autoBackupNeedsAttention.collectAsStateWithLifecycle()
    // The system folder picker (Storage Access Framework): no storage permission. Cancelled gives null.
    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        viewModel.onAutoBackupFolderPicked(uri)
    }
    fun chooseAutoBackupFolder() {
        when (viewModel.onAutoBackupTapped()) {
            AutoBackupTap.PRO_CARD -> onOpenPro()
            AutoBackupTap.CHOOSE_FOLDER -> try {
                folderLauncher.launch(null)
            } catch (_: ActivityNotFoundException) {
                viewModel.onPickerUnavailable()
            }
        }
    }
    val restorePreview by viewModel.restorePreview.collectAsStateWithLifecycle()
    restorePreview?.let {
        RestorePreviewDialog(
            state = it,
            onRestore = viewModel::confirmRestore,
            onCancel = viewModel::cancelRestore,
        )
    }
    var showInterval by rememberSaveable { mutableStateOf(false) }
    var showTheme by rememberSaveable { mutableStateOf(false) }
    var showReport by rememberSaveable { mutableStateOf(false) }
    var showExport by rememberSaveable { mutableStateOf(false) }

    val appLockOn by appLock.enabled.collectAsStateWithLifecycle()
    val noScreenLock = stringResource(R.string.app_lock_no_screen_lock)
    LaunchedEffect(appLock) {
        appLock.events.collect { snackbarHostState.showSnackbar(noScreenLock) }
    }

    val messages = rememberEventMessages()
    LaunchedEffect(viewModel) {
        viewModel.events.collect {
            if (it == SettingsEvent.DataDeleted) onDataDeleted() else snackbarHostState.showSnackbar(messages(it))
        }
    }

    fun startBackup() {
        try {
            backupLauncher.launch(BACKUP_FILE_NAME)
        } catch (_: ActivityNotFoundException) {
            viewModel.onPickerUnavailable()
        }
    }

    if (deleteDialogOpen) {
        DeleteAllDataDialog(
            onBackUpFirst = {
                viewModel.cancelDeleteAll()
                startBackup()
            },
            onConfirm = viewModel::confirmDeleteAll,
            onDismiss = viewModel::cancelDeleteAll,
        )
    }

    if (showRationale) {
        NotificationRationaleDialog(
            onContinue = {
                showRationale = false
                permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            },
            onNotNow = {
                showRationale = false
                viewModel.onFeedReminderDenied()
            },
        )
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(contentPadding).verticalScroll(rememberScrollState())) {
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_babies)) },
                modifier = Modifier.heightIn(min = Sizes.listRowMin).clickable(onClick = onOpenBabies),
            )
            HorizontalDivider()

            SectionHeader(R.string.settings_section_appearance)
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_theme)) },
                supportingContent = { Text(stringResource(themeMode.label())) },
                modifier = Modifier.clickable { showTheme = true },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_dynamic_color)) },
                supportingContent = {
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                        Text(stringResource(R.string.settings_dynamic_color_unsupported))
                    }
                },
                trailingContent = {
                    Switch(
                        checked = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                        onCheckedChange = viewModel::setDynamicColor,
                        enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
                    )
                },
            )
            HorizontalDivider()

            SectionHeader(R.string.settings_section_reminders)
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_feed_reminder)) },
                supportingContent = { Text(stringResource(R.string.settings_feed_reminder_hint)) },
                trailingContent = {
                    Switch(
                        checked = feedReminderEnabled,
                        onCheckedChange = { on ->
                            if (!on) {
                                viewModel.setFeedReminderEnabled(false)
                            } else {
                                val granted = NotificationManagerCompat.from(context).areNotificationsEnabled()
                                when {
                                    granted -> viewModel.setFeedReminderEnabled(true)
                                    NotificationPermissionPolicy.shouldRequest(Build.VERSION.SDK_INT, notifDenialCount, granted) ->
                                        showRationale = true
                                    else -> viewModel.onFeedReminderDenied()
                                }
                            }
                        },
                    )
                },
            )
            if (!notificationsEnabled.value) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.notif_off_title)) },
                    supportingContent = { Text(stringResource(R.string.notif_off_reminder_body)) },
                    trailingContent = {
                        TextButton(onClick = { openNotificationSettings(context) }) {
                            Text(stringResource(R.string.notif_open_settings))
                        }
                    },
                )
            }
            if (feedReminderEnabled) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.feed_reminder_interval_title)) },
                    supportingContent = {
                        val hours = hoursLabel(feedReminderMin)
                        Text(
                            stringResource(
                                if (isPro) R.string.feed_reminder_interval_value else R.string.feed_reminder_interval_free_hint,
                                hours,
                            ),
                        )
                    },
                    modifier = Modifier.clickable { if (isPro) showInterval = true else onOpenPro() },
                )
            }
            HorizontalDivider()

            SectionHeader(R.string.settings_section_security)
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_app_lock)) },
                supportingContent = {
                    val appName = stringResource(R.string.app_name)
                    Text(stringResource(R.string.settings_app_lock_hint, appName, stringResource(R.string.widget_app_locked, appName)))
                },
                trailingContent = {
                    Switch(checked = appLockOn, onCheckedChange = appLock::setEnabled)
                },
            )
            HorizontalDivider()

            SectionHeader(R.string.settings_section_pro)
            if (isPro) {
                ListItem(headlineContent = { Text(stringResource(R.string.pro_active)) })
            } else {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.upgrade_to_pro)) },
                    modifier = Modifier.clickable(onClick = onOpenPro),
                )
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_pdf_report)) },
                supportingContent = { Text(stringResource(R.string.settings_pdf_report_hint)) },
                modifier = Modifier.clickable {
                    when (ReportAccess.forEntitlement(isPro)) {
                        ReportAccess.OPEN_OPTIONS -> showReport = true
                        ReportAccess.OPEN_PRO -> {
                            viewModel.onPdfLocked()
                            onOpenProForPdf()
                        }
                    }
                },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_export_data)) },
                supportingContent = { Text(stringResource(R.string.settings_export_data_hint)) },
                modifier = Modifier.clickable { if (isPro) showExport = true else onOpenPro() },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.pro_restore)) },
                modifier = Modifier.clickable(onClick = viewModel::restore),
            )
            HorizontalDivider()

            SectionHeader(R.string.settings_section_backup)
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_backup)) },
                supportingContent = {
                    Column {
                        Text(stringResource(R.string.settings_backup_hint))
                        Text(
                            lastBackupAt?.let {
                                stringResource(
                                    R.string.settings_last_backup,
                                    java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(it)),
                                )
                            } ?: stringResource(R.string.settings_no_backup_yet),
                        )
                    }
                },
                modifier = Modifier.clickable {
                    try {
                        backupLauncher.launch(BACKUP_FILE_NAME)
                    } catch (_: ActivityNotFoundException) {
                        viewModel.onPickerUnavailable()
                    }
                },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_auto_backup)) },
                supportingContent = {
                    Column {
                        Text(stringResource(R.string.settings_auto_backup_hint))
                        when {
                            autoBackupAttention && isPro -> Text(
                                stringResource(R.string.settings_auto_backup_attention),
                                color = MaterialTheme.colorScheme.error,
                            )
                            autoBackupOn && isPro -> lastBackupAt?.let {
                                Text(
                                    stringResource(
                                        R.string.settings_auto_backup_last,
                                        java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(it)),
                                    ),
                                )
                            }
                        }
                    }
                },
                trailingContent = {
                    Switch(
                        checked = autoBackupOn && isPro,
                        onCheckedChange = { on -> if (on) chooseAutoBackupFolder() else viewModel.turnOffAutoBackup() },
                    )
                },
                modifier = Modifier.clickable { chooseAutoBackupFolder() },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_restore_backup)) },
                supportingContent = { Text(stringResource(R.string.settings_restore_backup_hint)) },
                modifier = Modifier.clickable {
                    try {
                        restoreLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                    } catch (_: ActivityNotFoundException) {
                        viewModel.onPickerUnavailable()
                    }
                },
            )
            HorizontalDivider()

            SectionHeader(R.string.settings_section_your_data)
            ListItem(
                headlineContent = {
                    Text(stringResource(R.string.settings_delete_all), color = MaterialTheme.colorScheme.error)
                },
                supportingContent = { Text(stringResource(R.string.settings_delete_all_hint)) },
                modifier = Modifier.clickable(onClick = viewModel::requestDeleteAll),
            )
            HorizontalDivider()

            if (privacyOptionsRequired) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_privacy_options)) },
                    supportingContent = { Text(stringResource(R.string.settings_privacy_options_hint)) },
                    modifier = Modifier
                        .heightIn(min = Sizes.listRowMin)
                        .clickable { context.findActivity()?.let(viewModel::showPrivacyOptions) },
                )
                HorizontalDivider()
            }

            SectionHeader(R.string.settings_section_about)
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_version)) },
                supportingContent = { Text(BuildConfig.VERSION_NAME) },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_privacy_policy)) },
                modifier = Modifier.clickable {
                    context.openLink(Intent(Intent.ACTION_VIEW, Uri.parse(context.getString(R.string.privacy_policy_url))))
                },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_feedback)) },
                supportingContent = { Text(stringResource(R.string.support_email)) },
                modifier = Modifier.clickable {
                    val email = context.getString(R.string.support_email)
                    context.openLink(
                        Intent(Intent.ACTION_SENDTO).apply {
                            data = Uri.parse("mailto:")
                            putExtra(Intent.EXTRA_EMAIL, arrayOf(email))
                            putExtra(
                                Intent.EXTRA_SUBJECT,
                                context.getString(R.string.settings_feedback_subject, context.getString(R.string.app_name)),
                            )
                        },
                    )
                },
            )
        }
        SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter).padding(contentPadding))
    }

    if (showReport && isPro) ReportOptionsSheet(onDismiss = { showReport = false })
    if (showExport && isPro) ExportOptionsSheet(onDismiss = { showExport = false })

    if (showInterval && isPro) {
        ChoiceDialog(title = R.string.feed_reminder_interval_title, onDismiss = { showInterval = false }) {
            FeedReminderPolicy.PRO_INTERVALS_MIN.forEach { minutes ->
                Row(
                    Modifier.fillMaxWidthClickable {
                        viewModel.setFeedReminderInterval(minutes)
                        showInterval = false
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = minutes == feedReminderMin, onClick = null)
                    Text(
                        stringResource(R.string.feed_reminder_interval_value, hoursLabel(minutes)),
                        Modifier.padding(start = 12.dp),
                    )
                }
            }
        }
    }

    if (showTheme) {
        ChoiceDialog(
            title = R.string.settings_theme,
            onDismiss = { showTheme = false },
        ) {
            ThemeMode.entries.forEach { mode ->
                Row(
                    Modifier.fillMaxWidthClickable {
                        viewModel.setThemeMode(mode)
                        showTheme = false
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = mode == themeMode, onClick = null)
                    Text(stringResource(mode.label()), Modifier.padding(start = 12.dp))
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(titleRes: Int) {
    Text(
        stringResource(titleRes),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun ChoiceDialog(title: Int, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { Column { content() } },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun Modifier.fillMaxWidthClickable(onClick: () -> Unit): Modifier =
    fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp)

/** 90 -> "1.5", 180 -> "3", in the device's number format. */
private fun hoursLabel(minutes: Int): String =
    NumberFormat.getInstance().apply { maximumFractionDigits = 1; minimumFractionDigits = 0 }.format(minutes / 60.0)

private fun ThemeMode.label(): Int = when (this) {
    ThemeMode.SYSTEM -> R.string.theme_system
    ThemeMode.LIGHT -> R.string.theme_light
    ThemeMode.DARK -> R.string.theme_dark
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun Context.openLink(intent: Intent) {
    try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        // No browser / mail app installed: nothing sensible to do.
    }
}

/** Needs the confirmation word typed: there is no single-tap delete. */
@Composable
private fun DeleteAllDataDialog(onBackUpFirst: () -> Unit, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var typed by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_all_title)) },
        text = {
            Column {
                Text(stringResource(R.string.delete_all_body))
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.delete_all_type_prompt, DeleteConfirmation.WORD)) },
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(typed) }, enabled = DeleteConfirmation.matches(typed)) {
                Text(stringResource(R.string.delete_all_confirm), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            Column(horizontalAlignment = Alignment.End) {
                TextButton(onClick = onBackUpFirst) { Text(stringResource(R.string.delete_all_back_up_first)) }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

/** Resolves [SettingsEvent]s to localized text. */
@Composable
private fun rememberEventMessages(): (SettingsEvent) -> String {
    val restoreChecked = stringResource(R.string.restore_checked)
    val restoreFailed = stringResource(R.string.restore_failed)
    val feedReminderDenied = stringResource(R.string.feed_reminder_denied)
    val backupDone = stringResource(R.string.backup_done)
    val backupFailed = stringResource(R.string.backup_failed)
    val noPicker = stringResource(R.string.backup_no_picker)
    val restoreDone = stringResource(R.string.restore_backup_done)
    val unreadable = stringResource(R.string.restore_backup_unreadable)
    val tooLarge = stringResource(R.string.restore_backup_too_large)
    val invalid = stringResource(R.string.restore_backup_invalid)
    val wrongApp = stringResource(R.string.restore_backup_wrong_app)
    val newer = stringResource(R.string.restore_backup_newer)
    val writeFailed = stringResource(R.string.restore_backup_write_failed)
    val deleteFailed = stringResource(R.string.delete_all_failed)
    val folderRefused = stringResource(R.string.auto_backup_folder_refused)
    return { event ->
        when (event) {
            SettingsEvent.AutoBackupFolderRefused -> folderRefused
            SettingsEvent.DataDeleted -> ""
            SettingsEvent.DataDeleteFailed -> deleteFailed
            SettingsEvent.BackupDone -> backupDone
            SettingsEvent.BackupFailed -> backupFailed
            SettingsEvent.BackupNoPicker -> noPicker
            is SettingsEvent.RestoreBackupFinished -> when (val r = event.result) {
                is RestoreResult.Success -> restoreDone
                is RestoreResult.Failed -> when (r.reason) {
                    RestoreFailure.UNREADABLE -> unreadable
                    RestoreFailure.TOO_LARGE -> tooLarge
                    RestoreFailure.INVALID -> invalid
                    RestoreFailure.WRONG_APP -> wrongApp
                    RestoreFailure.NEWER_FORMAT -> newer
                    RestoreFailure.WRITE_FAILED -> writeFailed
                }
            }
            SettingsEvent.FeedReminderDenied -> feedReminderDenied
            SettingsEvent.RestoreChecked -> restoreChecked
            SettingsEvent.RestoreFailed -> restoreFailed
        }
    }
}
