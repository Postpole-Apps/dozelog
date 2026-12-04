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
import javax.inject.Inject
import javax.inject.Singleton

/** What UMP reported once the consent flow finished without error. */
data class ConsentResult(
    val status: ConsentStatusParam,
    val canRequestAds: Boolean,
    val privacyOptionsRequired: Boolean,
)

/** Seam over the UMP SDK. Callbacks arrive on the main thread. */
interface ConsentClient {
    /** Updates consent info, then shows the form if required. [onDone] gets null on error. */
    fun gatherConsent(activity: Activity, onDone: (ConsentResult?) -> Unit)

    fun canRequestAds(): Boolean

    fun privacyOptionsRequired(): Boolean

    /** Shows the privacy options form; [onDismissed] is called when it closes or fails. */
    fun showPrivacyOptionsForm(activity: Activity, onDismissed: () -> Unit)
}

class UmpConsentClient(context: Context) : ConsentClient {
    private val info: ConsentInformation = UserMessagingPlatform.getConsentInformation(context.applicationContext)

    override fun gatherConsent(activity: Activity, onDone: (ConsentResult?) -> Unit) {
        val params = ConsentRequestParameters.Builder().apply {
            val geography = when (BuildConfig.UMP_DEBUG_GEOGRAPHY) {
                "EEA" -> ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_EEA
                "REGULATED_US_STATE" -> ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_REGULATED_US_STATE
                "NON_EEA" -> ConsentDebugSettings.DebugGeography.DEBUG_GEOGRAPHY_OTHER
                else -> null
            }
            // Debug builds only: the property is empty in release. No test-device hash is committed.
            if (geography != null) {
                setConsentDebugSettings(
                    ConsentDebugSettings.Builder(activity).setDebugGeography(geography).build(),
                )
            }
        }.build()
        info.requestConsentInfoUpdate(
            activity,
            params,
            {
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                    onDone(if (formError == null) result() else null)
                }
            },
            { onDone(null) },
        )
    }

    private fun result(): ConsentResult {
        val canRequest = info.canRequestAds()
        val status = when {
            info.consentStatus == ConsentInformation.ConsentStatus.NOT_REQUIRED -> ConsentStatusParam.NOT_REQUIRED
            canRequest -> ConsentStatusParam.OBTAINED
            else -> ConsentStatusParam.REQUIRED_NOT_OBTAINED
        }
        return ConsentResult(status, canRequest, privacyOptionsRequired())
    }

    override fun canRequestAds() = info.canRequestAds()

    override fun privacyOptionsRequired() =
        info.privacyOptionsRequirementStatus == ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED

    override fun showPrivacyOptionsForm(activity: Activity, onDismissed: () -> Unit) {
        UserMessagingPlatform.showPrivacyOptionsForm(activity) { onDismissed() }
    }
}

/** Where consent stands. Ads need both [resolved] and [canRequestAds]. */
data class ConsentState(val resolved: Boolean = false, val canRequestAds: Boolean = false)

/**
 * Runs the UMP flow on the first activity resume of each process and starts the Mobile Ads SDK
 * only once `canRequestAds()` is true, and only once. No ad request is made before that.
 */
@Singleton
class ConsentManager @Inject constructor(
    private val client: ConsentClient,
    private val sdk: AdsSdk,
    private val configSource: AdsConfigSource,
    private val telemetry: Telemetry,
) {
    private val _state = MutableStateFlow(ConsentState())
    val state: StateFlow<ConsentState> = _state.asStateFlow()

    private val _privacyOptionsRequired = MutableStateFlow(false)
    val privacyOptionsRequired: StateFlow<Boolean> = _privacyOptionsRequired.asStateFlow()

    private val requested = AtomicBoolean(false)
    private val sdkStarted = AtomicBoolean(false)

    /** Call from the activity's onResume. Only the first call in a process does anything. */
    fun onActivityResumed(activity: Activity) {
        if (!requested.compareAndSet(false, true)) return
        telemetry.breadcrumb(Breadcrumb.CONSENT_FLOW)
        client.gatherConsent(activity) { result ->
            if (result == null) {
                // Unresolved: no ads, no init. The app keeps working.
                telemetry.log(
                    AllowedEvent.ADS_CONSENT_RESULT,
                    mapOf(AllowedParam.STATUS to ConsentStatusParam.ERROR),
                )
            } else {
                telemetry.log(AllowedEvent.ADS_CONSENT_RESULT, mapOf(AllowedParam.STATUS to result.status))
                _state.value = ConsentState(resolved = true, canRequestAds = result.canRequestAds)
                _privacyOptionsRequired.value = result.privacyOptionsRequired
                if (result.canRequestAds) startSdkOnce()
            }
        }
    }

    /** Opens the UMP privacy options form; afterwards consent is re-read, and the SDK started if now allowed. */
    fun showPrivacyOptions(activity: Activity) {
        client.showPrivacyOptionsForm(activity) {
            val canRequest = client.canRequestAds()
            _state.value = ConsentState(resolved = _state.value.resolved, canRequestAds = canRequest)
            _privacyOptionsRequired.value = client.privacyOptionsRequired()
            if (canRequest && _state.value.resolved) startSdkOnce()
        }
    }

    private fun startSdkOnce() {
        if (sdkStarted.compareAndSet(false, true)) sdk.initialize(configSource.config.value.maxContentRating)
    }
}
