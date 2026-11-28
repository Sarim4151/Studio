package com.sarim.studio.render

import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.sqrt

data class TwoBonePose(val rootLocalRotationDegrees: Float, val midLocalRotationDegrees: Float, val reachableDistance: Float)

/** Analytic law-of-cosines IK; zero degrees points upward, matching the rig renderer. */
object TwoBoneIkSolver {
    fun solve(rootLength: Float, midLength: Float, targetX: Float, targetY: Float, parentWorldAngleDegrees: Float = 0f, bendDirection: Int = 1): TwoBonePose {
        require(rootLength.isFinite() && rootLength > 0f && midLength.isFinite() && midLength > 0f)
        require(targetX.isFinite() && targetY.isFinite() && parentWorldAngleDegrees.isFinite())
        require(bendDirection == -1 || bendDirection == 1)
        val distance = sqrt(targetX * targetX + targetY * targetY)
        val maxReach = rootLength + midLength
        val minReach = kotlin.math.abs(rootLength - midLength) + 0.0001f
        val d = distance.coerceIn(minReach, maxReach)
        val x = if (distance < 0.0001f) 0f else targetX * d / distance
        val y = if (distance < 0.0001f) -d else targetY * d / distance
        val targetAngle = Math.toDegrees(atan2(x.toDouble(), -y.toDouble())).toFloat()
        val a = Math.toDegrees(acos(((rootLength*rootLength+d*d-midLength*midLength)/(2f*rootLength*d)).coerceIn(-1f,1f).toDouble())).toFloat()
        val b = Math.toDegrees(acos(((midLength*midLength+d*d-rootLength*rootLength)/(2f*midLength*d)).coerceIn(-1f,1f).toDouble())).toFloat()
        val sign = bendDirection.toFloat()
        return TwoBonePose(normalize(targetAngle-sign*a-parentWorldAngleDegrees), normalize(sign*(a+b)), d)
    }
    private fun normalize(value: Float): Float { var v=value%360f; if(v>180f)v-=360f; if(v < -180f)v+=360f; return v }
}
