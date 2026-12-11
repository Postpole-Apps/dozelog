package com.postpole.dozelog.domain.report

import com.postpole.dozelog.telemetry.TriggerParam
import com.postpole.dozelog.ui.pro.ProViewModel
import org.junit.Assert.assertEquals
import org.junit.Test

class ReportAccessTest {
    @Test
    fun proOpensTheOptionsSheet() {
        assertEquals(ReportAccess.OPEN_OPTIONS, ReportAccess.forEntitlement(isPro = true))
    }

    @Test
    fun freeUserGetsTheProSheet() {
        assertEquals(ReportAccess.OPEN_PRO, ReportAccess.forEntitlement(isPro = false))
    }

    @Test
    fun theProSheetKeepsThePdfTrigger() {
        assertEquals(TriggerParam.PDF, ProViewModel.triggerFromArg(TriggerParam.PDF.wire))
    }
}
