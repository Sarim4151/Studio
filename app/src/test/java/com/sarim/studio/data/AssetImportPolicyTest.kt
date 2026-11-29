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

    @Test fun configuredLimitCannotExceedHardCeiling() {
        assertThrows(IllegalArgumentException::class.java) {
            AssetImportPolicy.validateLimit(500_000_001L)
        }
    }
}
