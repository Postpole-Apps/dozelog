package com.postpole.dozelog.ads

import android.app.Activity
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.AllowedParam
import com.postpole.dozelog.telemetry.Breadcrumb
import com.postpole.dozelog.telemetry.ConsentStatusParam
import com.postpole.dozelog.telemetry.CrashKey
import com.postpole.dozelog.telemetry.EntitlementParam
import com.postpole.dozelog.telemetry.ScreenName
import com.postpole.dozelog.telemetry.Telemetry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CopyOnWriteArrayList

private class FakeConsentClient : ConsentClient {
    var gatherCalls = 0
    private var pending: ((ConsentResult?) -> Unit)? = null
    private var formDismissed: (() -> Unit)? = null
    var canRequest = false
    var privacyRequired = false

    override fun gatherConsent(activity: Activity, onDone: (ConsentResult?) -> Unit) {
        gatherCalls++
        pending = onDone
    }

    override fun canRequestAds() = canRequest
    override fun privacyOptionsRequired() = privacyRequired

    override fun showPrivacyOptionsForm(activity: Activity, onDismissed: () -> Unit) {
        formDismissed = onDismissed
    }

    fun deliver(result: ConsentResult?) = pending!!.invoke(result)
    fun dismissForm() = formDismissed!!.invoke()
}

private class FakeSdk : AdsSdk {
    val initialized = CopyOnWriteArrayList<AdContentRating>()
    override fun initialize(maxContentRating: AdContentRating) {
        initialized += maxContentRating
    }

    override fun setMaxContentRating(rating: AdContentRating) = Unit
}

private class FixedConfig(rating: AdContentRating = AdContentRating.PG) : AdsConfigSource {
    override val config: StateFlow<AdsConfig> = MutableStateFlow(AdsConfig(maxContentRating = rating))
    override fun start() = Unit
}

private class RecordingTelemetry : Telemetry {
    val events = CopyOnWriteArrayList<Pair<AllowedEvent, Map<AllowedParam, Any>>>()
    override fun log(event: AllowedEvent, params: Map<AllowedParam, Any>) { events += event to params }
    override fun screen(screen: ScreenName) = Unit
    override fun setEntitlement(value: EntitlementParam) = Unit
    override fun crashKey(key: CrashKey, value: Any) = Unit
    override fun breadcrumb(b: Breadcrumb) = Unit
    override fun recordNonFatal(t: Throwable) = Unit
}

@RunWith(RobolectricTestRunner::class)
class ConsentGateTest {
    private val client = FakeConsentClient()
    private val sdk = FakeSdk()
    private val telemetry = RecordingTelemetry()
    private val activity: Activity = Robolectric.buildActivity(Activity::class.java).create().get()

    private fun manager(rating: AdContentRating = AdContentRating.PG) =
        ConsentManager(client, sdk, FixedConfig(rating), telemetry)

    private fun result(canRequest: Boolean, status: ConsentStatusParam = ConsentStatusParam.OBTAINED, options: Boolean = false) =
        ConsentResult(status, canRequest, options)

    private fun statuses() = telemetry.events
        .filter { it.first == AllowedEvent.ADS_CONSENT_RESULT }
        .map { it.second[AllowedParam.STATUS] }

    @Test fun sdkIsNotStartedBeforeConsentResolves() {
        val consent = manager()
        consent.onActivityResumed(activity)
        assertEquals(1, client.gatherCalls)
        assertTrue(sdk.initialized.isEmpty())
        assertFalse(consent.state.value.resolved)
    }

    @Test fun sdkIsNotStartedWhileCanRequestAdsIsFalse() {
        val consent = manager()
        consent.onActivityResumed(activity)
        client.deliver(result(canRequest = false, status = ConsentStatusParam.REQUIRED_NOT_OBTAINED))
        assertTrue(sdk.initialized.isEmpty())
        assertEquals(ConsentState(resolved = true, canRequestAds = false), consent.state.value)
        assertEquals(listOf<Any?>(ConsentStatusParam.REQUIRED_NOT_OBTAINED), statuses())
    }

    @Test fun sdkStartsOnceWhenCanRequestAdsBecomesTrue_andNeverAgain() {
        val consent = manager(AdContentRating.G)
        consent.onActivityResumed(activity)
        assertTrue(sdk.initialized.isEmpty())
        client.deliver(result(canRequest = true))
        assertEquals(listOf(AdContentRating.G), sdk.initialized.toList())
        assertEquals(ConsentState(resolved = true, canRequestAds = true), consent.state.value)

        // More resumes and the privacy form must not start it again, nor ask UMP again.
        consent.onActivityResumed(activity)
        consent.onActivityResumed(activity)
        consent.showPrivacyOptions(activity)
        client.canRequest = true
        client.dismissForm()
        assertEquals(1, client.gatherCalls)
        assertEquals(1, sdk.initialized.size)
    }

    @Test fun privacyForm_canGrantConsentLater_andStartsTheSdkOnce() {
        val consent = manager()
        consent.onActivityResumed(activity)
        client.deliver(result(canRequest = false, status = ConsentStatusParam.REQUIRED_NOT_OBTAINED, options = true))
        assertTrue(consent.privacyOptionsRequired.value)
        assertTrue(sdk.initialized.isEmpty())

        consent.showPrivacyOptions(activity)
        client.canRequest = true
        client.privacyRequired = true
        client.dismissForm()
        assertEquals(1, sdk.initialized.size)
        assertTrue(consent.state.value.canRequestAds)

        consent.showPrivacyOptions(activity)
        client.dismissForm()
        assertEquals(1, sdk.initialized.size)
    }

    @Test fun privacyOptionsRequired_followsUmp() {
        val consent = manager()
        assertFalse(consent.privacyOptionsRequired.value)
        consent.onActivityResumed(activity)
        client.deliver(result(canRequest = true, options = true))
        assertTrue(consent.privacyOptionsRequired.value)

        consent.showPrivacyOptions(activity)
        client.privacyRequired = false
        client.canRequest = true
        client.dismissForm()
        assertFalse(consent.privacyOptionsRequired.value)
    }

    @Test fun formError_leavesConsentUnresolved_noInit_andLogsErrorOnce() {
        val consent = manager()
        consent.onActivityResumed(activity)
        client.deliver(null)
        consent.onActivityResumed(activity)
        assertTrue(sdk.initialized.isEmpty())
        assertEquals(ConsentState(resolved = false, canRequestAds = false), consent.state.value)
        assertEquals(listOf<Any?>(ConsentStatusParam.ERROR), statuses())
    }

    @Test fun consentResult_isLoggedOncePerResolution_withTheUmpStatus() {
        val consent = manager()
        consent.onActivityResumed(activity)
        client.deliver(result(canRequest = true, status = ConsentStatusParam.NOT_REQUIRED))
        consent.onActivityResumed(activity)
        assertEquals(listOf<Any?>(ConsentStatusParam.NOT_REQUIRED), statuses())
    }
}
