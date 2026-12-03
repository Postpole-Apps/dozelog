package com.postpole.dozelog.telemetry

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.postpole.dozelog.ui.MainViewModel
import com.postpole.dozelog.ui.Routes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NoOpTelemetryTest {
    @Test fun noOp_acceptsEveryCallWithoutThrowing() {
        val t: Telemetry = NoOpTelemetry
        t.log(AllowedEvent.PURCHASE, mapOf(AllowedParam.PRODUCT to ProductParam.PRO))
        t.log(AllowedEvent.ENTRY_SAVED, mapOf(AllowedParam.FORMAT to "bad"))
        t.screen(ScreenName.TODAY)
        t.setEntitlement(EntitlementParam.FREE)
        t.crashKey(CrashKey.TIMER_RUNNING, true)
        t.breadcrumb(Breadcrumb.APP_START)
        t.recordNonFatal(IllegalStateException("boom"))
    }

    /** This app has no google-services.json, so Firebase is not initialised and we must fall back. */
    @Test fun createTelemetry_withoutFirebaseConfig_returnsNoOp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertSame(NoOpTelemetry, createTelemetry(context))
    }

    @Test fun routesMapThroughPatternAndUnknownRoutesLogNothing() {
        assertEquals(ScreenName.TODAY, MainViewModel.screenFor(Routes.TODAY))
        assertEquals(ScreenName.PAYWALL, MainViewModel.screenFor(Routes.PRO))
        assertNull(MainViewModel.screenFor("entry/{id}"))
        assertNull(MainViewModel.screenFor("entry/42"))
    }
}
