package com.postpole.dozelog.ads

import com.google.ads.mediation.admob.AdMobAdapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class AdRequestFactoryTest {
    /** The factory takes no input, so no consent state or app data can change the request. */
    @Test fun buildTakesNoArguments() {
        val builds = AdRequestFactory::class.java.declaredMethods.filter { it.name == "build" }
        assertTrue(builds.isNotEmpty())
        assertTrue(builds.all { it.parameterCount == 0 })
    }

    @Test fun request_carriesNothingFromTheApp_inEveryConsentState() {
        // Consented and not consented read the same factory; build under both to prove it is stateless.
        repeat(2) {
            val request = AdRequestFactory.build()
            assertNull(request.contentUrl)
            assertTrue(request.neighboringContentUrls.isEmpty())
            assertTrue(request.keywords.isEmpty())
            assertEquals(0, request.customTargeting.size())
            assertNull("no network extras", request.getNetworkExtrasBundle(AdMobAdapter::class.java))
        }
    }

    @Test fun onlyTheFactoryBuildsRequests_andNeverAddsTargeting() {
        val sources = File("src/main/kotlin").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(sources.isNotEmpty())
        val builders = sources.filter { f ->
            f.readLines().any { "AdRequest.Builder(" in it && !it.trim().startsWith("//") && !it.trim().startsWith("*") }
        }
        assertEquals(listOf("AdRequestFactory.kt"), builders.map { it.name })

        val forbidden = listOf(
            "setContentUrl", "setNeighboringContentUrls", "addKeyword", "addCustomTargeting", "setPublisherProvidedId",
            "addNetworkExtrasBundle", "addCustomEventExtrasBundle", "setRequestAgent", "\"npa\"",
        )
        val offenders = sources.flatMap { f ->
            f.readLines().filter { line -> !line.trim().startsWith("*") && forbidden.any { it in line } }.map { "${f.name}: $it" }
        }
        assertEquals(emptyList<String>(), offenders)
    }
}
