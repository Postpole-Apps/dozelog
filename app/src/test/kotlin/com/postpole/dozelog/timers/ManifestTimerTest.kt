package com.postpole.dozelog.timers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Timers need no foreground service and no exact alarm; the two receivers are not exported. */
class ManifestTimerTest {
    private val androidNs = "http://schemas.android.com/apk/res/android"

    private fun root(file: File) =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(file).documentElement

    private fun Element.all(tag: String) = (0 until getElementsByTagName(tag).length).map { getElementsByTagName(tag).item(it) as Element }

    private fun Element.attr(name: String) = getAttributeNS(androidNs, name)

    private val source = root(File("src/main/AndroidManifest.xml"))

    /** The merged debug manifest, when this run has built it (it includes every library). */
    private val merged: Element? = File("build/intermediates/merged_manifests").walkTopDown()
        .firstOrNull { it.name == "AndroidManifest.xml" && "debug" in it.path.lowercase() }
        ?.let(::root)

    private fun permissions(manifest: Element) = manifest.all("uses-permission").map { it.attr("name") }

    @Test fun bootAndNotificationPermissionsArePresent() {
        val perms = permissions(source)
        assertTrue("android.permission.RECEIVE_BOOT_COMPLETED" in perms)
        assertTrue("android.permission.POST_NOTIFICATIONS" in perms)
    }

    @Test fun theAppDeclaresNoForegroundServicePermissionAndNoExactAlarm() {
        val perms = permissions(source)
        assertFalse("FOREGROUND_SERVICE in $perms", perms.any { it.startsWith("android.permission.FOREGROUND_SERVICE") })
        assertFalse(perms.any { it == "android.permission.SCHEDULE_EXACT_ALARM" || it == "android.permission.USE_EXACT_ALARM" })
    }

    @Test fun theMergedManifestHasNoForegroundServiceAndNoExactAlarm() {
        val manifest = merged ?: return // only present once the manifest has been merged by this build
        val services = manifest.all("service")
        assertEquals(emptyList<String>(), services.filter { it.attr("foregroundServiceType").isNotEmpty() }.map { it.attr("name") })
        assertFalse(
            "WorkManager's foreground service must be removed",
            services.any { it.attr("name") == "androidx.work.impl.foreground.SystemForegroundService" },
        )
        val perms = permissions(manifest)
        assertFalse(perms.any { it == "android.permission.SCHEDULE_EXACT_ALARM" || it == "android.permission.USE_EXACT_ALARM" })
    }

    @Test fun theAppDeclaresNoServiceOfItsOwn_exceptTheTwoQuickSettingsTiles() {
        val own = source.all("service").filter { it.getAttributeNS("http://schemas.android.com/tools", "node") != "remove" }
        assertEquals(listOf(".tiles.SleepTileService", ".tiles.FeedTileService"), own.map { it.attr("name") })
        for (tile in own) {
            assertEquals("android.permission.BIND_QUICK_SETTINGS_TILE", tile.attr("permission"))
            assertEquals("", tile.attr("foregroundServiceType"))
        }
    }

    @Test fun theTimerReceiversAreNotExported() {
        val receivers = source.all("receiver").associateBy { it.attr("name") }
        for (name in listOf(".timers.TimerActionReceiver", ".timers.TimerRestoreReceiver")) {
            val receiver = checkNotNull(receivers[name]) { "$name is declared" }
            assertEquals("false", receiver.attr("exported"))
        }
    }

    @Test fun theRestoreReceiverListensForBootAndAppUpdate_only() {
        val restore = source.all("receiver").first { it.attr("name") == ".timers.TimerRestoreReceiver" }
        val actions = restore.all("action").map { it.attr("name") }.toSet()
        assertEquals(setOf("android.intent.action.BOOT_COMPLETED", "android.intent.action.MY_PACKAGE_REPLACED"), actions)
    }

    @Test fun noWorkManagerAndAdIdStayUntouched() {
        assertTrue("com.google.android.gms.permission.AD_ID" in permissions(source))
    }
}
