package com.sarim.studio.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AssetImportPolicyTest {
    @Test fun defaultLimitIsPhoneFriendlyAndAllowsOrdinaryFootage() {
        assertEquals(250_000_000L, AssetImportPolicy.DEFAULT_MAX_BYTES)
        AssetImportPolicy.validateDeclaredSize(180_000_000L, AssetImportPolicy.DEFAULT_MAX_BYTES)
    }

    @Test fun unknownDeclaredSizeIsAllowedButOversizedFilesAreRejected() {
        AssetImportPolicy.validateDeclaredSize(null, AssetImportPolicy.DEFAULT_MAX_BYTES)
        AssetImportPolicy.validateDeclaredSize(-1L, AssetImportPolicy.DEFAULT_MAX_BYTES)
        assertThrows(IllegalArgumentException::class.java) {
            AssetImportPolicy.validateDeclaredSize(250_000_001L, AssetImportPolicy.DEFAULT_MAX_BYTES)
        }
    }

    @Test fun streamingCounterRejectsOvershootAndOverflow() {
        assertEquals(100L, AssetImportPolicy.nextByteCount(40L, 60, 100L))
        assertThrows(IllegalArgumentException::class.java) {
            AssetImportPolicy.nextByteCount(90L, 11, 100L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AssetImportPolicy.nextByteCount(Long.MAX_VALUE - 2, 8, Long.MAX_VALUE)
        }
    }

    @Test fun stalePartFilesAreSelectedWithoutTouchingRecentOrFinalAssets() {
        val now = 10L * AssetImportPolicy.STALE_TEMP_FILE_AGE_MS
        assertEquals(true, AssetImportPolicy.shouldDeleteTemporaryFile(
            "interrupted.part", now - AssetImportPolicy.STALE_TEMP_FILE_AGE_MS, now
        ))
        assertEquals(false, AssetImportPolicy.shouldDeleteTemporaryFile("active.part", now - 1_000L, now))
        assertEquals(false, AssetImportPolicy.shouldDeleteTemporaryFile("asset.jpg", now - 2_000_000L, now))
        assertEquals(false, AssetImportPolicy.shouldDeleteTemporaryFile("unknown.part", 0L, now))
        assertEquals(false, AssetImportPolicy.shouldDeleteTemporaryFile("clock-skew.part", now + 1_000L, now))
    }

    @Test fun configuredLimitCannotExceedHardCeiling() {
        assertThrows(IllegalArgumentException::class.java) {
            AssetImportPolicy.validateLimit(500_000_001L)
        }
    }

    @Test fun downloadMetadataIsPrunedOnlyForConfirmedMissingOrFailedRows() {
        assertEquals(true, AssetImportPolicy.shouldPruneDownloadMetadata(
            querySucceeded = true, rowExists = false, status = 0, failedStatus = 16
        ))
        assertEquals(true, AssetImportPolicy.shouldPruneDownloadMetadata(
            querySucceeded = true, rowExists = true, status = 16, failedStatus = 16
        ))
        assertEquals(false, AssetImportPolicy.shouldPruneDownloadMetadata(
            querySucceeded = false, rowExists = false, status = 0, failedStatus = 16
        ))
        assertEquals(false, AssetImportPolicy.shouldPruneDownloadMetadata(
            querySucceeded = true, rowExists = true, status = 2, failedStatus = 16
        ))
        assertEquals(false, AssetImportPolicy.shouldPruneDownloadMetadata(
            querySucceeded = true, rowExists = true, status = 8, failedStatus = 16
        ))
    }
}
