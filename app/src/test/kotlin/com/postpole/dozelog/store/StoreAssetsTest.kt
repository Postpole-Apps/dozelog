package com.postpole.dozelog.store

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.postpole.dozelog.R
import com.postpole.dozelog.data.DAY
import com.postpole.dozelog.data.HOUR
import com.postpole.dozelog.data.MIN
import com.postpole.dozelog.data.T0
import com.postpole.dozelog.data.baby
import com.postpole.dozelog.data.db.BreastSegment
import com.postpole.dozelog.data.db.DiaperKind
import com.postpole.dozelog.data.db.EntryType
import com.postpole.dozelog.data.db.LogEntry
import com.postpole.dozelog.data.db.Side
import com.postpole.dozelog.data.growth
import com.postpole.dozelog.data.logEntry
import com.postpole.dozelog.data.segment
import com.postpole.dozelog.domain.timer.TimerSnapshot
import com.postpole.dozelog.domain.units.LengthUnit
import com.postpole.dozelog.domain.units.UnitPrefs
import com.postpole.dozelog.domain.units.VolumeUnit
import com.postpole.dozelog.domain.units.WeightUnit
import com.postpole.dozelog.ui.growth.GrowthContent
import com.postpole.dozelog.ui.growth.GrowthState
import com.postpole.dozelog.ui.growth.buildGrowthRows
import com.postpole.dozelog.ui.history.HistoryContent
import com.postpole.dozelog.ui.history.HistoryState
import com.postpole.dozelog.ui.history.buildHistoryDays
import com.postpole.dozelog.ui.shell.DozelogScaffold
import com.postpole.dozelog.ui.shell.TopLevelDestination
import com.postpole.dozelog.ui.theme.DozelogTheme
import com.postpole.dozelog.ui.timer.BreastTimerContent
import com.postpole.dozelog.ui.timer.TimerCallbacks
import com.postpole.dozelog.ui.timer.TimerUiState
import com.postpole.dozelog.ui.today.TodayContent
import com.postpole.dozelog.ui.today.buildTodayState
import com.postpole.dozelog.ui.trends.TrendsContent
import com.postpole.dozelog.ui.trends.TrendsSeries
import com.postpole.dozelog.ui.trends.TrendsState
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Renders the Play store assets from the app's real composables and launcher icon, with demo data only.
 *
 * Skipped unless the Gradle property `storeAssetsDir` names the output directory, so a normal test
 * run never rewrites the committed files. Regenerate with (from the repo root):
 *
 *     ./gradlew cleanTestDebugUnitTest testDebugUnitTest --tests '*StoreAssetsTest' -PstoreAssetsDir=docs/store
 *
 * 1080x1920 phone screenshots (xxhdpi, 360x640 dp), a 512x512 icon and a 1024x500 feature graphic.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h640dp-xxhdpi")
class StoreAssetsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val zone = ZoneOffset.UTC
    private val units = UnitPrefs(VolumeUnit.ML, WeightUnit.KG, LengthUnit.CM)
    private val demoBaby = baby("baby-1").copy(name = "Luna", colorTag = 0)

    /** T0 is 2027-01-15 08:00 UTC. The demo "now" is 14:00 that day. */
    private val dayStart = T0 - 8 * HOUR
    private val now = T0 + 6 * HOUR

    private fun feed(id: String, at: Long, ml: Double) = logEntry(id, type = EntryType.BOTTLE, startAt = at, amountMl = ml)
    private fun diaper(id: String, at: Long, kind: DiaperKind) =
        logEntry(id, type = EntryType.DIAPER, startAt = at).copy(diaperKind = kind)
    private fun sleep(id: String, from: Long, to: Long?) = logEntry(id, type = EntryType.SLEEP, startAt = from, endAt = to)

    private fun entriesFor(offset: Long): List<LogEntry> = listOf(
        sleep("s1-$offset", dayStart + 15 * MIN + offset, dayStart + 5 * HOUR + 40 * MIN + offset),
        feed("f1-$offset", dayStart + 6 * HOUR + 15 * MIN + offset, 120.0),
        diaper("d1-$offset", dayStart + 6 * HOUR + 25 * MIN + offset, DiaperKind.WET),
        feed("f2-$offset", dayStart + 9 * HOUR + 10 * MIN + offset, 150.0),
        sleep("s2-$offset", dayStart + 9 * HOUR + 40 * MIN + offset, dayStart + 11 * HOUR + 10 * MIN + offset),
        diaper("d2-$offset", dayStart + 11 * HOUR + 20 * MIN + offset, DiaperKind.MIXED),
        logEntry("b1-$offset", type = EntryType.BREAST, startAt = dayStart + 12 * HOUR + offset, endAt = dayStart + 12 * HOUR + 20 * MIN + offset),
        feed("f3-$offset", dayStart + 13 * HOUR + offset, 130.0),
    )

    private val todayEntries = entriesFor(0)
    private val yesterdayEntries = entriesFor(-DAY)
    private val earlierEntries = entriesFor(-2 * DAY)

    private fun todayState() = buildTodayState(
        baby = demoBaby, babies = listOf(demoBaby), entries = todayEntries + yesterdayEntries, segments = emptyList(),
        now = Instant.ofEpochMilli(now), zone = zone, is24Hour = true, entryCount = todayEntries.size + yesterdayEntries.size,
        units = units, lastBottleMl = 130.0, locale = java.util.Locale.US,
    )

    private var screen by mutableStateOf<@androidx.compose.runtime.Composable () -> Unit>({})

    private fun render(name: String, dir: File, content: @androidx.compose.runtime.Composable () -> Unit) {
        screen = { DozelogTheme(darkTheme = false) { content() } }
        val image = capture()
        assertEquals("$name width", 1080, image.width)
        assertEquals("$name height", 1920, image.height)
        save(image, File(dir, name))
    }

    /**
     * Draws the activity's window into a bitmap. Compose's own captureToImage cannot force a redraw under
     * Robolectric, so this draws the view hierarchy directly (native graphics mode renders it for real).
     */
    private fun capture(): Bitmap {
        rule.waitForIdle()
        val view = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        return bitmap
    }

    private fun save(bitmap: Bitmap, file: File) {
        file.parentFile!!.mkdirs()
        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }

    @Test
    fun renderStoreAssets() {
        val out = System.getProperty("storeAssetsDir")
        assumeTrue("Pass -PstoreAssetsDir=<dir> to render the store assets.", !out.isNullOrBlank())
        val dir = File(out!!)
        val shots = File(dir, "screenshots")
        rule.setContent { screen() }

        // 1. Today
        render("01-today.png", shots) {
            DozelogScaffold(title = "Luna", selected = TopLevelDestination.Today, onSelect = {}, onOpenSettings = {}) { padding ->
                TodayContent(todayState(), padding, onTile = {}, card = null)
            }
        }

        // 2. Breastfeed timer, running on the left side.
        render("02-timer.png", shots) {
            val snapshot = TimerSnapshot(
                logEntry("timer", type = EntryType.BREAST, startAt = now - 7 * MIN, endAt = null),
                listOf(segment("seg", "timer", Side.LEFT, now - 7 * MIN, null)),
            )
            BreastTimerContent(TimerUiState(loaded = true, snapshot = snapshot), now, false, TimerCallbacks())
        }

        // 3. History
        render("03-history.png", shots) {
            val days = buildHistoryDays(todayEntries + yesterdayEntries + earlierEntries, emptyList(), emptyList(), zone)
            DozelogScaffold(title = "History", selected = TopLevelDestination.History, onSelect = {}, onOpenSettings = {}) { padding ->
                HistoryContent(HistoryState(loaded = true, baby = demoBaby, days = days, units = units), zone, padding, {}, {})
            }
        }

        // 4. Trends (7 days)
        render("04-trends.png", shots) {
            val today = LocalDate.of(2027, 1, 15)
            val series = TrendsSeries(
                days = List(7) { today.minusDays(6L - it) },
                feeds = listOf(7, 6, 8, 7, 6, 7, 6),
                sleepMs = listOf(13.5, 14.0, 12.5, 14.5, 13.0, 14.0, 13.5).map { (it * HOUR).toLong() },
                bottleMl = listOf(620.0, 580.0, 700.0, 640.0, 560.0, 610.0, 530.0),
                pumpMl = List(7) { 0.0 },
                diapers = listOf(7, 6, 8, 7, 6, 7, 5),
            )
            DozelogScaffold(title = "Trends", selected = TopLevelDestination.Trends, onSelect = {}, onOpenSettings = {}) { padding ->
                TrendsContent(TrendsState(loaded = true, baby = demoBaby, hasFullDay = true, series = series), {}, padding)
            }
        }

        // 5. Growth
        render("05-growth.png", shots) {
            val rows = buildGrowthRows(
                listOf(
                    growth("g1").copy(measuredAt = T0 - 60 * DAY, weightG = 3300.0, lengthMm = 500.0, headMm = 345.0),
                    growth("g2").copy(measuredAt = T0 - 30 * DAY, weightG = 4300.0, lengthMm = 545.0, headMm = 372.0),
                    growth("g3").copy(measuredAt = T0 - 2 * DAY, weightG = 5100.0, lengthMm = 580.0, headMm = 390.0, note = "Checkup"),
                ),
            )
            DozelogScaffold(title = "Growth", selected = TopLevelDestination.Growth, onSelect = {}, onOpenSettings = {}) { padding ->
                GrowthContent(GrowthState(loaded = true, baby = demoBaby, rows = rows, units = units), zone, padding, {}, {}, {})
            }
        }

        // Icon: the launcher icon's own layers, unmasked, cropped to the 72 dp the launcher shows.
        val ctx = RuntimeEnvironment.getApplication()
        val icon = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(icon)
        val scale = 512f / 72f
        for (id in listOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground)) {
            val layer = ContextCompat.getDrawable(ctx, id)!!
            layer.setBounds((-18 * scale).toInt(), (-18 * scale).toInt(), (90 * scale).toInt(), (90 * scale).toInt())
            layer.draw(canvas)
        }
        save(icon, File(dir, "icon-512.png"))

        // Feature graphic, with the real Today screenshot rendered above.
        val today = BitmapFactory.decodeFile(File(shots, "01-today.png").path).asImageBitmap()
        screen = {
            DozelogTheme(darkTheme = false) {
                // 2x density: 512x250 dp is 1024x500 px.
                CompositionLocalProvider(LocalDensity provides Density(2f, 1f)) {
                    Box(Modifier.fillMaxSize()) {
                        Row(
                            Modifier.testTag("feature").requiredSize(512.dp, 250.dp).background(Color(0xFF123E48)).padding(start = 36.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.width(290.dp)) {
                                Box(Modifier.size(72.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF123E48)), contentAlignment = Alignment.Center) {
                                    Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(108.dp))
                                }
                                Spacer(Modifier.height(14.dp))
                                Text("Dozelog", color = Color.White, style = MaterialTheme.typography.displaySmall.copy(fontSize = 40.sp))
                                Spacer(Modifier.height(6.dp))
                                Text("Log feeds, sleep and diapers in a tap.", color = Color(0xFFC2E8F2), style = MaterialTheme.typography.titleMedium)
                                Spacer(Modifier.height(10.dp))
                                Text("Your data is stored on your device.", color = Color(0xFFFFDEA6), style = MaterialTheme.typography.bodyLarge)
                            }
                            Box(Modifier.padding(start = 12.dp, top = 28.dp).width(150.dp).height(222.dp).clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp))) {
                                Image(today, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
                            }
                        }
                    }
                }
            }
        }
        val window = capture()
        val bounds = rule.onNodeWithTag("feature").fetchSemanticsNode().boundsInRoot
        val feature = Bitmap.createBitmap(window, bounds.left.toInt(), bounds.top.toInt(), bounds.width.toInt(), bounds.height.toInt())
        assertEquals(1024, feature.width)
        assertEquals(500, feature.height)
        save(feature, File(dir, "feature-graphic-1024x500.png"))
    }
}
