package com.sarim.studio.editor

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoMotionAssetLicenseTest {
    @Test fun permitsCc0PublicDomainAndAttributionLicences() {
        listOf(
            "CC0-1.0",
            "PDM",
            "Public Domain",
            "CC BY 4.0",
            "CC BY-SA 4.0",
            "https://creativecommons.org/licenses/by/4.0/",
            "https://creativecommons.org/licenses/by-sa/4.0/",
        ).forEach { assertTrue("$it should be reusable", AutoMotionAssetPlanner.isAutoUsableOpenLicense(it)) }
    }

    @Test fun permitsProviderSpecificStockLicencesOnlyForTheirProviders() {
        assertTrue(AutoMotionAssetPlanner.isAutoUsableOpenLicense("PEXELS-CONTENT-LICENSE", "Pexels"))
        assertTrue(AutoMotionAssetPlanner.isAutoUsableOpenLicense("PIXABAY-CONTENT-LICENSE", "Pixabay"))
        assertFalse(AutoMotionAssetPlanner.isAutoUsableOpenLicense("PEXELS-CONTENT-LICENSE", "Unknown source"))
        assertFalse(AutoMotionAssetPlanner.isAutoUsableOpenLicense("PIXABAY-CONTENT-LICENSE", "Unknown source"))
    }

    @Test fun rejectsUnknownNonCommercialAndNoDerivativesLicences() {
        listOf(
            "UNKNOWN",
            "",
            "CC BY-NC 4.0",
            "CC BY-NC-SA 4.0",
            "CC BY-ND 4.0",
            "CC BY-NC-ND 4.0",
        ).forEach { assertFalse("$it must not be auto-placed", AutoMotionAssetPlanner.isAutoUsableOpenLicense(it)) }
    }
}
