package com.postpole.dozelog.telemetry

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class ManifestFlagsTest {
    private val manifest = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        .newDocumentBuilder().parse(File("src/main/AndroidManifest.xml")).documentElement

    private val androidNs = "http://schemas.android.com/apk/res/android"

    private fun elements(tag: String) =
        (0 until manifest.getElementsByTagName(tag).length).map { manifest.getElementsByTagName(tag).item(it) as Element }

    private fun Element.attr(name: String) = getAttributeNS(androidNs, name)

    @Test fun analyticsFlagsAreFalse() {
        val meta = elements("meta-data").associate { it.attr("name") to it.attr("value") }
        assertEquals("false", meta["google_analytics_automatic_screen_reporting_enabled"])
        assertEquals("false", meta["google_analytics_default_allow_ad_personalization_signals"])
    }

    @Test fun adIdAndInternetPermissionsStay() {
        val perms = elements("uses-permission")
        assertTrue(perms.any { it.attr("name") == "android.permission.INTERNET" })
        assertTrue(perms.any { it.attr("name") == "com.google.android.gms.permission.AD_ID" })
        // The ad and network permissions are never removed. (Timers remove only WorkManager's unused foreground-service permission.)
        val protected = setOf("android.permission.INTERNET", "com.google.android.gms.permission.AD_ID")
        assertFalse(perms.filter { it.attr("name") in protected }.any { it.hasAttributeNS("http://schemas.android.com/tools", "node") })
        assertFalse(perms.any { it.attr("name").contains("ADSERVICES") && it.hasAttributeNS("http://schemas.android.com/tools", "node") })
    }
}
