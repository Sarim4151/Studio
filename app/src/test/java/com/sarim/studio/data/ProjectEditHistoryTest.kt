package com.sarim.studio.data

import com.sarim.studio.model.StudioProject
import org.junit.Assert.assertEquals
import org.junit.Test

class ProjectEditHistoryTest {
    @Test fun undoAndRedoRestoreProjectSnapshots() {
        val original = StudioProject(title = "Original")
        val edited = original.copy(title = "Edited")
        val history = ProjectEditHistory().record(original, edited)
        val (afterUndo, undone) = history.undo(edited)
        assertEquals(original, undone)
        val (_, redone) = afterUndo.redo(undone)
        assertEquals(edited, redone)
    }

    @Test fun newEditClearsRedoBranch() {
        val a = StudioProject(title = "A")
        val b = a.copy(title = "B")
        val c = a.copy(title = "C")
        val (undoneHistory, undone) = ProjectEditHistory().record(a, b).undo(b)
        assertEquals(0, undoneHistory.record(undone, c).redo.size)
    }

    @Test fun historyIsBounded() {
        var history = ProjectEditHistory(limit = 2)
        var current = StudioProject(title = "0")
        repeat(5) { index ->
            val next = current.copy(title = "project-$index")
            history = history.record(current, next)
            current = next
        }
        assertEquals(2, history.undo.size)
    }
}
