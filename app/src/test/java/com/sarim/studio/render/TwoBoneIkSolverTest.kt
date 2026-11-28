package com.sarim.studio.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class TwoBoneIkSolverTest {
 @Test fun reachableTargetIsMatched() { val p=TwoBoneIkSolver.solve(100f,80f,90f,-100f); val a=p.rootLocalRotationDegrees*PI/180.0; val b=(p.rootLocalRotationDegrees+p.midLocalRotationDegrees)*PI/180.0; assertEquals(90.0,sin(a)*100+sin(b)*80,0.01); assertEquals(-100.0,-cos(a)*100-cos(b)*80,0.01) }
 @Test fun bendDirectionMirrorsPose() { val a=TwoBoneIkSolver.solve(100f,80f,80f,-90f,bendDirection=1); val b=TwoBoneIkSolver.solve(100f,80f,80f,-90f,bendDirection=-1); assertTrue(a.rootLocalRotationDegrees != b.rootLocalRotationDegrees); assertTrue(a.midLocalRotationDegrees>0f && b.midLocalRotationDegrees<0f) }
 @Test fun unreachableTargetIsClamped() { assertEquals(180f,TwoBoneIkSolver.solve(100f,80f,500f,0f).reachableDistance,0.01f) }
 @Test fun parentAngleIsRemoved() { val a=TwoBoneIkSolver.solve(100f,80f,80f,-90f); val b=TwoBoneIkSolver.solve(100f,80f,80f,-90f,parentWorldAngleDegrees=30f); assertEquals(a.rootLocalRotationDegrees-30f,b.rootLocalRotationDegrees,0.01f) }
}
