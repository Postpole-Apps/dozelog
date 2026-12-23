package com.postpole.dozelog.ui.pro

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.postpole.dozelog.R
import com.postpole.dozelog.billing.BillingMessage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProScreen(onBack: () -> Unit, viewModel: ProViewModel = hiltViewModel()) {
    val isPro by viewModel.isPro.collectAsStateWithLifecycle()
    val price by viewModel.price.collectAsStateWithLifecycle()
    val pending by viewModel.pending.collectAsStateWithLifecycle()
    val unavailable by viewModel.productUnavailable.collectAsStateWithLifecycle()
    val activity = LocalContext.current.findActivity()
    val snackbarHostState = remember { SnackbarHostState() }
    val purchaseError = stringResource(R.string.pro_error_purchase)
    val launchError = stringResource(R.string.pro_error_launch)
    LaunchedEffect(viewModel) {
        viewModel.messages.collect {
            snackbarHostState.showSnackbar(
                when (it) {
                    BillingMessage.PURCHASE_ERROR -> purchaseError
                    BillingMessage.LAUNCH_FAILED -> launchError
                },
            )
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.nav_pro)) },
                navigationIcon = { TextButton(onClick = onBack) { Text(stringResource(R.string.back)) } },
            )
        },
    ) { padding ->
        ProScreenContent(
            isPro = isPro,
            price = price,
            pending = pending,
            unavailable = unavailable,
            canBuy = activity != null,
            onBuy = { activity?.let(viewModel::buy) },
            onRestore = viewModel::restore,
            modifier = Modifier.padding(padding),
        )
    }
}

/** A heading and the feature lines under it. */
data class ProFeatureGroup(@StringRes val heading: Int, val lines: List<Int>)

/**
 * Every Pro line, in display order, under at most three headings. Each line maps to a gate in code:
 * PDF report (ReportViewModel), CSV export (ExportViewModel), Trends range (TrendsViewModel.selectRange),
 * widget (WidgetState) and tiles (tileModel), FREE_ACTIVE_BABIES (BabyManager), 7-day share
 * (TodayViewModel.shareWeek) and all-time search (filterHistory), feed reminder interval
 * (FeedReminderPolicy), ads hidden.
 */
val ProFeatureGroups: List<ProFeatureGroup> = listOf(
    ProFeatureGroup(
        R.string.pro_group_reports,
        listOf(R.string.pro_feature_pdf, R.string.pro_feature_csv, R.string.pro_feature_trends),
    ),
    ProFeatureGroup(
        R.string.pro_group_daily,
        listOf(
            R.string.pro_feature_widgets,
            R.string.pro_feature_babies,
            R.string.pro_feature_share_search,
            R.string.pro_feature_reminders,
        ),
    ),
    ProFeatureGroup(R.string.pro_group_app, listOf(R.string.pro_feature_ads, R.string.pro_feature_data)),
)

/** The Pro screen body, scrollable so the buy button stays reachable at large font scales. */
@Composable
fun ProScreenContent(
    isPro: Boolean,
    price: String?,
    pending: Boolean,
    unavailable: Boolean,
    canBuy: Boolean,
    onBuy: () -> Unit,
    onRestore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(if (isPro) R.string.pro_owned_title else R.string.pro_features_title),
            style = MaterialTheme.typography.titleLarge,
        )
        ProFeatureGroups.forEach { group ->
            Text(stringResource(group.heading), style = MaterialTheme.typography.titleSmall)
            group.lines.forEach { Text("• " + stringResource(it)) }
        }
        when {
            isPro -> Text(stringResource(R.string.pro_active), style = MaterialTheme.typography.titleMedium)
            pending -> Text(stringResource(R.string.pro_pending))
            unavailable && price == null -> Text(stringResource(R.string.pro_unavailable))
            else -> Button(
                onClick = onBuy,
                enabled = price != null && canBuy,
                modifier = Modifier.fillMaxWidth().testTag(PRO_BUY_TAG),
            ) {
                Text(price?.let { stringResource(R.string.pro_buy, it) } ?: stringResource(R.string.pro_loading))
            }
        }
        OutlinedButton(onClick = onRestore, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.pro_restore))
        }
    }
}

const val PRO_BUY_TAG = "pro_buy_button"

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
