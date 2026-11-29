package com.sarim.studio.data

/**
 * Bounds user-selected asset imports before and during streaming. The 250 MB ceiling
 * accommodates ordinary footage and project assets without allowing unbounded SAF copies.
 */
internal object AssetImportPolicy {
    const val DEFAULT_MAX_BYTES = 250_000_000L
    private const val MIN_MAX_BYTES = 1_000_000L
    private const val ABSOLUTE_MAX_BYTES = 500_000_000L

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
