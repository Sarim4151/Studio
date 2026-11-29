package com.sarim.studio.data

/**
 * Bounds user-selected asset imports and keeps download metadata only while it may
 * still be useful. The 250 MB ceiling accommodates ordinary footage and project assets.
 */
internal object AssetImportPolicy {
    const val DEFAULT_MAX_BYTES = 250_000_000L
    const val STALE_TEMP_FILE_AGE_MS = 24L * 60L * 60L * 1000L
    private const val MIN_MAX_BYTES = 1_000_000L
    private const val ABSOLUTE_MAX_BYTES = 500_000_000L

    fun shouldPruneDownloadMetadata(
        querySucceeded: Boolean,
        rowExists: Boolean,
        status: Int,
        failedStatus: Int,
    ): Boolean = querySucceeded && (!rowExists || status == failedStatus)

    fun shouldDeleteTemporaryFile(
        fileName: String,
        lastModifiedEpochMs: Long,
        nowEpochMs: Long,
        staleAfterMs: Long = STALE_TEMP_FILE_AGE_MS,
    ): Boolean {
        if (!fileName.endsWith(".part", ignoreCase = true) || lastModifiedEpochMs <= 0L || staleAfterMs <= 0L) {
            return false
        }
        val ageMs = nowEpochMs - lastModifiedEpochMs
        return ageMs >= staleAfterMs && ageMs >= 0L
    }

    fun validateLimit(maxBytes: Long) {
        require(maxBytes in MIN_MAX_BYTES..ABSOLUTE_MAX_BYTES) {
            "Import limit must be between 1 MB and 500 MB"
        }
    }

    fun validateDeclaredSize(size: Long?, maxBytes: Long) {
        validateLimit(maxBytes)
        require(size == null || size < 0L || size <= maxBytes) {
            "Selected asset exceeds the import size limit"
        }
    }

    fun nextByteCount(current: Long, incoming: Int, maxBytes: Long): Long {
        require(incoming >= 0)
        val next = current + incoming.toLong()
        require(next >= current && next <= maxBytes) {
            "Selected asset exceeds the import size limit"
        }
        return next
    }
}
