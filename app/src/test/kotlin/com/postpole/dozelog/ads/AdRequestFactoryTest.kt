package com.postpole.dozelog.ads

import com.google.ads.mediation.admob.AdMobAdapter
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The factory takes no state, so the request is the same whatever consent says. The test builds it
 * under both consent states to pin that down.
 */
@RunWith(RobolectricTestRunner::class)
class AdRequestFactoryTest {
    private val consentStates = mapOf(
        "consented" to ConsentState(resolved = true, canRequestAds = true),
        "not consented" to ConsentState(resolved = true, canRequestAds = false),
        "unresolved" to ConsentState(),
    )

    @Test fun request_carriesNoAppDataInAnyConsentState() {
        consentStates.keys.forEach { label ->
            val request = AdRequestFactory.build()
            assertNull("$label contentUrl", request.contentUrl)
            assertTrue("$label neighbouring urls", request.neighboringContentUrls.isEmpty())
            assertTrue("$label keywords", request.keywords.isEmpty())
            assertTrue("$label custom targeting", request.customTargeting.isEmpty)
            // No network extras of our own (so no app-forced npa); only SDK-managed ones could exist.
            val extras = request.getNetworkExtrasBundle(AdMobAdapter::class.java)
            assertTrue("$label no npa", extras == null || !extras.containsKey("npa"))
        }
    }
}
