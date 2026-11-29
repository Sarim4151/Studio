package com.sarim.studio.media

import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportProvenanceReportTest {
    @Test fun reportPersistsAssetLicencesUnresolvedReferencesAndFallbackWarnings() {
        val report = ExportProvenanceReport(
            projectId = "project-1",
            projectTitle = "Ocean currents",
            exportedAtEpochMs = 1234L,
            exportSha256 = "a".repeat(64),
            assets = listOf(
                ExportAssetProvenance(
                    assetId = "asset-1", title = "Ocean image", type = "IMAGE",
                    sha256 = "b".repeat(64), provider = "Wikimedia Commons",
                    creator = "Creator", sourceUrl = "https://example.org/source",
                    licenseId = "CC BY-SA 4.0", licenseUrl = "https://creativecommons.org/licenses/by-sa/4.0/",
                    attribution = "Creator / Wikimedia Commons", restrictions = "",
                    relativePath = "originals/ocean.jpg",
                ),
            ),
            unresolvedAssetIds = listOf("missing-asset"),
            warnings = listOf("Procedural visuals used where no licensed match was found."),
        )
        val encoded = Json { encodeDefaults = true }.encodeToString(report)
        val restored = Json.decodeFromString<ExportProvenanceReport>(encoded)
        assertEquals(report, restored)
        assertEquals("CC BY-SA 4.0", restored.assets.single().licenseId)
        assertTrue(restored.unresolvedAssetIds.contains("missing-asset"))
        assertTrue(restored.warnings.single().contains("Procedural"))
    }
}
