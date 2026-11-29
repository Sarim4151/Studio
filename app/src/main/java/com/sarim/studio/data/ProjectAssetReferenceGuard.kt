package com.sarim.studio.data

import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Coordinates project saves with asset-reference scans/deletions.
 * A save takes the write lock; a deletion holds the read lock from its scan
 * through the catalogue update, so a concurrent save cannot add a reference
 * between the safety check and deletion.
 */
internal object ProjectAssetReferenceGuard {
    private val lock = ReentrantReadWriteLock()

    fun <T> withProjectReadLock(block: () -> T): T = lock.read(block)

    fun <T> withProjectWriteLock(block: () -> T): T = lock.write(block)
}
