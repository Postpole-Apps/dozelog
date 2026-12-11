package com.postpole.dozelog.ui.pro

import android.app.Activity
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.billing.BillingMessage
import com.postpole.dozelog.billing.ProductIds
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.AllowedParam
import com.postpole.dozelog.telemetry.ProductParam
import com.postpole.dozelog.telemetry.Telemetry
import com.postpole.dozelog.telemetry.TriggerParam
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ProViewModel @Inject constructor(
    private val billing: BillingRepository,
    telemetry: Telemetry,
    savedState: SavedStateHandle,
) : ViewModel() {
    /** Where the user came from: `settings`, `babies` (the free-limit sheet) or one of the `auto_*` prompt triggers. */
    val trigger: TriggerParam = triggerFromArg(savedState.get<String>(TRIGGER_ARG))

    init {
        telemetry.log(
            AllowedEvent.PRO_SCREEN_VIEW,
            mapOf(AllowedParam.TRIGGER to trigger, AllowedParam.PRODUCT to ProductParam.PRO),
        )
    }

    val isPro: StateFlow<Boolean> = billing.isPro
    val price: StateFlow<String?> = billing.price(ProductIds.PRO)
    val pending: StateFlow<Boolean> = billing.pending(ProductIds.PRO)
    val productUnavailable: StateFlow<Boolean> = billing.productUnavailable(ProductIds.PRO)
    val messages: Flow<BillingMessage> = billing.messages

    fun buy(activity: Activity) {
        billing.launchPurchase(activity, ProductIds.PRO, trigger)
    }

    fun restore() {
        viewModelScope.launch { billing.restore() }
    }

    companion object {
        const val TRIGGER_ARG = "trigger"

        private val ARG_TRIGGERS = listOf(
            TriggerParam.SETTINGS,
            TriggerParam.BABIES,
            TriggerParam.TRENDS_RANGE,
            TriggerParam.PDF,
            TriggerParam.AUTO_ENTRIES_MILESTONE,
            TriggerParam.AUTO_TRENDS_WEEK_FULL,
            TriggerParam.AUTO_GROWTH_LOGGED,
            TriggerParam.AUTO_SECOND_BABY_ADDED,
        )

        /** An unknown or missing argument is `settings`, so a bad value never reaches analytics. */
        fun triggerFromArg(arg: String?): TriggerParam =
            ARG_TRIGGERS.firstOrNull { it.wire == arg } ?: TriggerParam.SETTINGS
    }
}
