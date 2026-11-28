package com.sarim.studio.data

import com.sarim.studio.model.StudioProject

/** Immutable bounded undo/redo history. Snapshots are project data, never renderer state. */
data class ProjectEditHistory(
    val undo: List<StudioProject> = emptyList(),
    val redo: List<StudioProject> = emptyList(),
    val limit: Int = 50,
) {
    fun record(current: StudioProject, next: StudioProject): ProjectEditHistory {
        if (current == next) return this
        return copy(undo = (undo + current).takeLast(limit.coerceAtLeast(1)), redo = emptyList())
    }

    fun undo(current: StudioProject): Pair<ProjectEditHistory, StudioProject> {
        val previous = undo.lastOrNull() ?: return this to current
        return copy(undo = undo.dropLast(1), redo = (redo + current).takeLast(limit.coerceAtLeast(1))) to previous
    }

    fun redo(current: StudioProject): Pair<ProjectEditHistory, StudioProject> {
        val next = redo.lastOrNull() ?: return this to current
        return copy(undo = (undo + current).takeLast(limit.coerceAtLeast(1)), redo = redo.dropLast(1)) to next
    }
}
