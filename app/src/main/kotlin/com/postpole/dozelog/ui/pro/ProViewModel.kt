package com.postpole.dozelog.ui.pro

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.postpole.dozelog.billing.BillingRepository
import com.postpole.dozelog.billing.BillingMessage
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
) : ViewModel() {
    init {
        telemetry.log(
            AllowedEvent.PRO_SCREEN_VIEW,
            mapOf(AllowedParam.TRIGGER to TriggerParam.SETTINGS, AllowedParam.PRODUCT to ProductParam.PRO),
        )
    }

    val isPro: StateFlow<Boolean> = billing.isPro
    val price: StateFlow<String?> = billing.price
    val pending: StateFlow<Boolean> = billing.pending
    val productUnavailable: StateFlow<Boolean> = billing.productUnavailable
    val messages: Flow<BillingMessage> = billing.messages

    fun buy(activity: Activity) {
        billing.launchPurchase(activity)
    }

    fun restore() {
        viewModelScope.launch { billing.restore() }
    }
}
