package com.postpole.dozelog.ads

import android.app.Activity
import android.content.Context
import com.google.android.ump.ConsentDebugSettings
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.UserMessagingPlatform
import com.postpole.dozelog.BuildConfig
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.AllowedParam
import com.postpole.dozelog.telemetry.Breadcrumb
import com.postpole.dozelog.telemetry.ConsentStatusParam
import com.postpole.dozelog.telemetry.Telemetry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/** Seam over the Google UMP SDK so the consent gate can be unit tested. */
interface ConsentClient {
    /** UMP's `canRequestAds()`. */
    val canRequestAds: Boolean

    /** True when UMP says a privacy options entry point must be offered. */
    val privacyOptionsRequired: Boolean

    /** Updates consent info, then shows the form if one is required. Reports how that ended. */
    fun requestConsent(activity: Activity, onResult: (ConsentStatusParam) -> Unit)

    fun showPrivacyOptionsForm(activity: Activity, onDismissed: () -> Unit)
}

/**
 * Runs UMP on the first activity resume of each process and starts the Mobile Ads SDK only once UMP
 * says ads may be requested. No ad request is made before that.
 */
class ConsentManager(
    private val client: ConsentClient,
    private val sdk: AdsSdk,
    private val config: AdsConfigSource,
    private val telemetry: Telemetry,
) {
    private val started = AtomicBoolean(false)
    private val sdkInitialised = AtomicBoolean(false)

    private val _resolved = MutableStateFlow(false)

    /** True once UMP finished without an error. False (so no ads) when the form couldn't load. */
    val resolved: StateFlow<Boolean> = _resolved.asStateFlow()

    private val _canRequestAds = MutableStateFlow(false)
    val canRequestAds: StateFlow<Boolean> = _canRequestAds.asStateFlow()

    private val _privacyOptionsRequired = MutableStateFlow(false)
    val privacyOptionsRequired: StateFlow<Boolean> = _privacyOptionsRequired.asStateFlow()

    /** Call from `Activity.onResume`; only the first call in a process does anything. */
    fun onActivityResumed(activity: Activity) {
        if (!started.compareAndSet(false, true)) return
        telemetry.breadcrumb(Breadcrumb.CONSENT_FLOW)
        client.requestConsent(activity) { status ->
            telemetry.log(AllowedEvent.ADS_CONSENT_RESULT, mapOf(AllowedParam.STATUS to status))
            publish(resolved = status != ConsentStatusParam.ERROR)
        }
    }

    /** Opens the UMP privacy options form; consent may change, so state is re-read afterwards. */
    fun showPrivacyOptions(activity: Activity) {
        client.showPrivacyOptionsForm(activity) { publish(resolved = _resolved.value) }
    }

    private fun publish(resolved: Boolean) {
        val canRequest = resolved && client.canRequestAds
        // Initialise first, so no observer can see canRequestAds before the SDK has been started.
        if (canRequest && sdkInitialised.compareAndSet(false, true)) {
            sdk.initialize(config.config.value.maxContentRating)
        }
        _privacyOptionsRequired.value = client.privacyOptionsRequired
        _canRequestAds.value = canRequest
        _resolved.value = resolved
    }
}

/** UMP-backed [ConsentClient]. No `npa` and no extras: personalisation follows UMP only. */
class UmpConsentClient(private val context: Context) : ConsentClient {
    private val info: ConsentInformation get() = UserMessagingPlatform.getConsentInformation(context)

    override val canRequestAds: Boolean get() = info.canRequestAds()

    override val privacyOptionsRequired: Boolean
        get() = info.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

    override fun requestConsent(activity: Activity, onResult: (ConsentStatusParam) -> Unit) {
        val params = ConsentRequestParameters.Builder().apply { debugSettings(activity)?.let(::setConsentDebugSettings) }.build()
        info.requestConsentInfoUpdate(
            activity,
            params,
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                    onResult(if (formError == null) currentStatus() else ConsentStatusParam.ERROR)
                }
            },
            { onResult(ConsentStatusParam.ERROR) },
        )
    }

    override fun showPrivacyOptionsForm(activity: Activity, onDismissed: () -> Unit) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { onDismissed() }
    }

    private fun currentStatus(): ConsentStatusParam = when (info.consentStatus) {
        ConsentInformation.ConsentStatus.OBTAINED -> ConsentStatusParam.OBTAINED
        ConsentInformation.ConsentStatus.NOT_REQUIRED -> ConsentStatusParam.NOT_REQUIRED
        else -> ConsentStatusParam.REQUIRED_NOT_OBTAINED
    }

    /** Debug builds only, from `-PUMP_DEBUG_GEOGRAPHY=EEA`. No test-device hash is ever committed. */
    private fun debugSettings(activity: Activity): ConsentDebugSettings? {
        if (!BuildConfig.DEBUG) return null
        val geography = when (BuildConfig.UMP_DEBUG_GEOGRAPHY.uppercase()) {
            "EEA" -> ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_EEA
            "NOT_EEA" -> ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_NOT_EEA
            else -> return null
        }
        return ConsentDebugSettings.Builder(activity).setDebugGeography(geography).build()
    }
}
