package com.postpole.dozelog.ui.settings

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.postpole.dozelog.BuildConfig
import com.postpole.dozelog.R
import com.postpole.dozelog.data.ThemeMode
import com.postpole.dozelog.domain.report.ReportAccess
import com.postpole.dozelog.ui.theme.Sizes

@Composable
fun SettingsScreen(
    contentPadding: PaddingValues,
    onOpenPro: () -> Unit,
    onOpenBabies: () -> Unit,
    onOpenProForPdf: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val isPro by viewModel.isPro.collectAsStateWithLifecycle()
    val privacyOptionsRequired by viewModel.privacyOptionsRequired.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val dynamicColor by viewModel.dynamicColor.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    var showTheme by rememberSaveable { mutableStateOf(false) }
    var showReport by rememberSaveable { mutableStateOf(false) }

    val messages = rememberEventMessages()
    LaunchedEffect(viewModel) {
        viewModel.events.collect { snackbarHostState.showSnackbar(messages(it)) }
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
                headlineContent = { Text(stringResource(R.string.pro_restore)) },
                modifier = Modifier.clickable(onClick = viewModel::restore),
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

/** Resolves [SettingsEvent]s to localized text. */
@Composable
private fun rememberEventMessages(): (SettingsEvent) -> String {
    val restoreChecked = stringResource(R.string.restore_checked)
    val restoreFailed = stringResource(R.string.restore_failed)
    return { event ->
        when (event) {
            SettingsEvent.RestoreChecked -> restoreChecked
            SettingsEvent.RestoreFailed -> restoreFailed
        }
    }
}
