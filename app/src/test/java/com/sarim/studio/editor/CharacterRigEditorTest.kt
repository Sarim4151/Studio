package com.sarim.studio.editor

import com.sarim.studio.model.RigBone
import com.sarim.studio.model.RigKeyframe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CharacterRigEditorTest {
    @Test fun insertsKeyframesInFrameOrder() {
        val bone = RigBone(name = "Arm", length = 0.2f, keyframes = listOf(RigKeyframe(10, 30f)))
        val updated = CharacterRigEditor.setRotationKeyframe(bone, 2, 15f)
        assertEquals(listOf(2, 10), updated.keyframes.map { it.frame })
    }

    @Test fun settingSameFrameReplacesExistingKeyframe() {
        val bone = RigBone(name = "Arm", length = 0.2f, keyframes = listOf(
            RigKeyframe(2, 10f), RigKeyframe(8, 80f),
        ))
        val updated = CharacterRigEditor.setRotationKeyframe(bone, 2, 45f)
        assertEquals(2, updated.keyframes.size)
        assertEquals(45f, updated.keyframes.first().rotationDegrees)
    }

    @Test fun removingKeyframeKeepsOtherFrames() {
        val bone = RigBone(name = "Arm", length = 0.2f, keyframes = listOf(
            RigKeyframe(2, 10f), RigKeyframe(8, 80f),
        ))
        val updated = CharacterRigEditor.removeRotationKeyframe(bone, 2)
        assertEquals(listOf(8), updated.keyframes.map { it.frame })
    }

    @Test fun invalidKeyframeValuesAreRejected() {
        val bone = RigBone(name = "Arm", length = 0.2f)
        assertThrows(IllegalArgumentException::class.java) {
            CharacterRigEditor.setRotationKeyframe(bone, -1, 0f)
        }
        assertThrows(IllegalArgumentException::class.java) {
            CharacterRigEditor.setRotationKeyframe(bone, 1, Float.NaN)
        }
    }
}
