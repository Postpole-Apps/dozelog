package com.postpole.dozelog

import org.junit.Assert.assertEquals
import org.junit.Test

class AppIdTest {
    @Test
    fun applicationIdIsDozelog() {
        assertEquals("com.postpole.dozelog", BuildConfig.APPLICATION_ID)
    }
}
