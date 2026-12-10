package com.postpole.dozelog.timers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The timers run without a foreground service or an exact alarm. Reads the source manifest, and the
 * merged debug manifest too when a build has produced one, so a library cannot add either quietly.
 */
class ManifestTimerTest {
    private val androidNs = "http://schemas.android.com/apk/res/android"

    private fun parse(file: File): Document =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file)

    private val source = parse(File("src/main/AndroidManifest.xml"))

    private val merged: Document? = File("build/intermediates/merged_manifests/debug/processDebugManifest/AndroidManifest.xml")
        .takeIf { it.exists() }?.let(::parse)

    private fun Document.elements(tag: String): List<Element> =
        (0 until getElementsByTagName(tag).length).map { getElementsByTagName(tag).item(it) as Element }

    private fun Element.attr(name: String) = getAttributeNS(androidNs, name)

    private fun Document.permissions() = elements("uses-permission").map { it.attr("name") }

    @Test fun bootAndNotificationPermissionsArePresent() {
        val perms = source.permissions()
        assertTrue("android.permission.RECEIVE_BOOT_COMPLETED" in perms)
        assertTrue("android.permission.POST_NOTIFICATIONS" in perms)
    }

    @Test fun noForegroundServiceAndNoExactAlarm() {
        val tools = "http://schemas.android.com/tools"
        // The source manifest declares no foreground service permission and no service of its own: the only
        // entries are the removals of WorkManager's unused ones.
        val foreground = source.elements("uses-permission").filter { it.attr("name").startsWith("android.permission.FOREGROUND_SERVICE") }
        assertTrue(foreground.all { it.getAttributeNS(tools, "node") == "remove" })
        assertTrue(source.elements("service").all { it.getAttributeNS(tools, "node") == "remove" })

        merged?.let { doc ->
            val perms = doc.permissions()
            assertTrue(perms.filter { it.startsWith("android.permission.FOREGROUND_SERVICE") }.toString(), perms.none { it.startsWith("android.permission.FOREGROUND_SERVICE") })
            assertFalse("android.permission.SCHEDULE_EXACT_ALARM" in perms)
            assertFalse("android.permission.USE_EXACT_ALARM" in perms)
            assertTrue(doc.elements("service").none { it.attr("foregroundServiceType").isNotEmpty() })
            assertTrue(doc.elements("service").none { it.attr("name").endsWith("SystemForegroundService") })
        }
        assertFalse("android.permission.SCHEDULE_EXACT_ALARM" in source.permissions())
    }

    @Test fun theTimerReceiversAreNotExported() {
        val receivers = source.elements("receiver").associateBy { it.attr("name") }
        assertEquals(setOf(".timers.TimerActionReceiver", ".timers.TimerRestoreReceiver"), receivers.keys)
        receivers.values.forEach { assertEquals("false", it.attr("exported")) }
    }

    @Test fun theRestoreReceiverListensForBootAndUpdate() {
        val restore = source.elements("receiver").single { it.attr("name") == ".timers.TimerRestoreReceiver" }
        val actions = (0 until restore.getElementsByTagName("action").length)
            .map { (restore.getElementsByTagName("action").item(it) as Element).attr("name") }
        assertEquals(setOf("android.intent.action.BOOT_COMPLETED", "android.intent.action.MY_PACKAGE_REPLACED"), actions.toSet())
    }

    @Test fun adIdStays() {
        assertTrue("com.google.android.gms.permission.AD_ID" in source.permissions())
    }
}
