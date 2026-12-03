package com.postpole.dozelog.telemetry

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TelemetryBoundaryTest {
    private val root = File("src/main/kotlin")

    private fun sources(): List<File> = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()

    private fun File.isUnder(dir: String) = invariantSeparatorsPath.contains("/$dir/")

    private fun File.imports(prefix: String) =
        readLines().any { it.trim().startsWith("import $prefix") }

    @Test fun sourcesAreFound() {
        assertTrue("expected Kotlin sources under $root", sources().isNotEmpty())
    }

    @Test fun firebaseAnalyticsCrashlyticsAndAdsAreImportedOnlyFromTelemetryOrAds() {
        val restricted = listOf("com.google.firebase.analytics", "com.google.firebase.crashlytics", "com.google.android.gms.ads")
        val offenders = sources().filter { f -> restricted.any { f.imports(it) } && !f.isUnder("telemetry") && !f.isUnder("ads") }
        assertTrue("Forbidden imports in: $offenders", offenders.isEmpty())
    }

    @Test fun telemetryAndAdsNeverImportData() {
        val offenders = sources().filter { (it.isUnder("telemetry") || it.isUnder("ads")) && it.imports("com.postpole.dozelog.data") }
        assertTrue("telemetry/ads must not import data: $offenders", offenders.isEmpty())
    }
}
