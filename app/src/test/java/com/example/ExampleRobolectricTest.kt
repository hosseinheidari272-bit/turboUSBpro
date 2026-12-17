package com.example

import com.example.model.AppLanguage
import com.example.ui.strings.AppStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleRobolectricTest {

    @Test
    fun `verify TurboUSB Pro v3 app identity and localized Persian and English copy`() {
        val persian = AppStrings.mainFor(AppLanguage.PERSIAN)
        val english = AppStrings.mainFor(AppLanguage.ENGLISH)

        assertEquals("TurboUSB Pro", persian.appTitle)
        assertEquals("TurboUSB Pro", english.appTitle)
        assertTrue(persian.securityBannerBody.contains("USB"))
        assertTrue(persian.scenarioDoubleTitle.isNotBlank())
        assertTrue(english.scenarioDoubleTitle.isNotBlank())
    }
}
