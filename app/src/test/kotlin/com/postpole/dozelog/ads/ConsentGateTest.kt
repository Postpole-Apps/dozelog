package com.postpole.dozelog.ads

import android.app.Activity
import com.postpole.dozelog.telemetry.AllowedEvent
import com.postpole.dozelog.telemetry.AllowedParam
import com.postpole.dozelog.telemetry.ConsentStatusParam
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

private class FakeConsentClient : ConsentClient {
    @Volatile override var canRequestAds = false
    @Volatile override var privacyOptionsRequired = false
    val requests = AtomicInteger()
    val privacyForms = AtomicInteger()
    var pendingResult: ((ConsentStatusParam) -> Unit)? = null
    var pendingDismiss: (() -> Unit)? = null

    override fun requestConsent(activity: Activity, onResult: (ConsentStatusParam) -> Unit) {
        requests.incrementAndGet()
        pendingResult = onResult // the form is still showing until the test resolves it
    }

    override fun showPrivacyOptionsForm(activity: Activity, onDismissed: () -> Unit) {
        privacyForms.incrementAndGet()
        pendingDismiss = onDismissed
    }
}

private class FakeAdsSdk : AdsSdk {
    val ratings = CopyOnWriteArrayList<AdContentRating>()
    override fun initialize(maxContentRating: AdContentRating) { ratings += maxContentRating }
}

@RunWith(RobolectricTestRunner::class)
class ConsentGateTest {
    private val client = FakeConsentClient()
    private val sdk = FakeAdsSdk()
    private val telemetry = FakeTelemetry()
    private val activity: Activity = Robolectric.buildActivity(Activity::class.java).get()

    private fun manager(): ConsentManager {
        val scope = CoroutineScope(StandardTestDispatcher(TestScope().testScheduler))
        return ConsentManager(client, sdk, AdsConfigSource(DefaultRemoteValues, scope), telemetry)
    }

    private fun statuses() = telemetry.events.filter { it.first == AllowedEvent.ADS_CONSENT_RESULT }
        .map { (it.second[AllowedParam.STATUS] as ConsentStatusParam) }

    @Test fun sdkIsNotInitialisedBeforeConsentResolves() {
        val consent = manager()
        consent.onActivityResumed(activity)
        assertEquals(0, sdk.ratings.size)
        assertFalse(consent.canRequestAds.value)
        assertFalse(consent.resolved.value)
    }

    @Test fun sdkIsInitialisedOnlyOnceCanRequestAdsIsTrue() {
        val consent = manager()
        consent.onActivityResumed(activity)
        client.canRequestAds = true
        client.pendingResult!!.invoke(ConsentStatusParam.OBTAINED)
        assertEquals(1, sdk.ratings.size)
        assertEquals(AdContentRating.PG, sdk.ratings.single())
        assertTrue(consent.canRequestAds.value)
        assertTrue(consent.resolved.value)
    }

    @Test fun sdkIsInitialisedExactlyOnce_acrossResumesAndThePrivacyForm() {
        val consent = manager()
        consent.onActivityResumed(activity)
        client.canRequestAds = true
        client.pendingResult!!.invoke(ConsentStatusParam.NOT_REQUIRED)
        consent.onActivityResumed(activity)
        consent.onActivityResumed(activity)
        consent.showPrivacyOptions(activity)
        client.pendingDismiss!!.invoke()
        assertEquals("only the first resume asks UMP", 1, client.requests.get())
        assertEquals(1, sdk.ratings.size)
    }

    @Test fun consentNotObtained_neverInitialises() {
        val consent = manager()
        consent.onActivityResumed(activity)
        client.canRequestAds = false
        client.pendingResult!!.invoke(ConsentStatusParam.REQUIRED_NOT_OBTAINED)
        assertEquals(0, sdk.ratings.size)
        assertFalse(consent.canRequestAds.value)
        assertTrue("UMP did answer", consent.resolved.value)
    }

    @Test fun consentObtainedLaterThroughPrivacyOptions_initialisesThen() {
        val consent = manager()
        consent.onActivityResumed(activity)
        client.pendingResult!!.invoke(ConsentStatusParam.REQUIRED_NOT_OBTAINED)
        assertEquals(0, sdk.ratings.size)
        consent.showPrivacyOptions(activity)
        client.canRequestAds = true
        client.pendingDismiss!!.invoke()
        assertEquals(1, sdk.ratings.size)
        assertTrue(consent.canRequestAds.value)
    }

    @Test fun formFailure_isUnresolved_logsErrorOnce_andNeverInitialises() {
        val consent = manager()
        consent.onActivityResumed(activity)
        client.canRequestAds = true // even a cached "yes" does not count while consent is unresolved
        client.pendingResult!!.invoke(ConsentStatusParam.ERROR)
        consent.onActivityResumed(activity)
        assertEquals(0, sdk.ratings.size)
        assertFalse(consent.resolved.value)
        assertFalse(consent.canRequestAds.value)
        assertEquals(listOf(ConsentStatusParam.ERROR), statuses())
    }

    @Test fun resultIsLoggedOncePerResolution() {
        val consent = manager()
        consent.onActivityResumed(activity)
        client.canRequestAds = true
        client.pendingResult!!.invoke(ConsentStatusParam.OBTAINED)
        assertEquals(listOf(ConsentStatusParam.OBTAINED), statuses())
    }

    @Test fun privacyOptionsRequired_followsUmp() {
        val consent = manager()
        assertFalse(consent.privacyOptionsRequired.value)
        consent.onActivityResumed(activity)
        client.privacyOptionsRequired = true
        client.pendingResult!!.invoke(ConsentStatusParam.OBTAINED)
        assertTrue(consent.privacyOptionsRequired.value)
        consent.showPrivacyOptions(activity)
        assertEquals(1, client.privacyForms.get())
        client.privacyOptionsRequired = false
        client.pendingDismiss!!.invoke()
        assertFalse(consent.privacyOptionsRequired.value)
    }
}
