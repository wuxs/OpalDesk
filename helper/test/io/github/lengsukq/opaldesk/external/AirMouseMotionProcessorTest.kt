package io.github.lengsukq.opaldesk.external

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class AirMouseMotionProcessorTest {
    @Test fun stationaryQuaternionAndSignFlipDoNotMove() {
        val p = AirMouseMotionProcessor()
        assertNull(p.orientation(floatArrayOf(1f,0f,0f,0f), 1_000_000_000L, 0, 1f))
        assertNull(p.orientation(floatArrayOf(-1f,0f,0f,0f), 1_010_000_000L, 0, 1f))
        assertNull(p.orientation(floatArrayOf(1f,0f,0f,0f), 1_020_000_000L, 0, 1f))
    }
    @Test fun horizontalPointingDirectionMatchesScreenCoordinatesInAllRotations() {
        for (rotation in 0..3) {
            val left = when (rotation) {
                1 -> -1f to 0f
                2 -> 0f to -1f
                3 -> 1f to 0f
                else -> 0f to 1f
            }
            fun move(direction: Float): AirMouseMotionProcessor.Delta {
                val p = AirMouseMotionProcessor()
                p.gyro(left.first * direction, left.second * direction, 1_000_000_000L, rotation, 1f)
                return p.gyro(left.first * direction, left.second * direction, 1_010_000_000L, rotation, 1f)!!
            }
            assertTrue(move(1f).x < 0f)
            assertTrue(move(-1f).x > 0f)
            assertEquals(0f, move(1f).y, .001f)
        }
    }
    @Test fun yawProducesHorizontalMotionAndRotationRemapsAxes() {
        fun movement(rot: Int): AirMouseMotionProcessor.Delta {
            val p = AirMouseMotionProcessor()
            p.orientation(floatArrayOf(1f,0f,0f,0f), 1_000_000_000L, rot, 1f)
            return p.orientation(floatArrayOf(cos(.005f),0f,sin(.005f),0f), 1_010_000_000L, rot, 1f)!!
        }
        val portrait = movement(0)
        assertTrue(portrait.x < 0f)
        assertEquals(0f, portrait.y, .001f)
        val landscape = movement(1)
        assertEquals(0f, landscape.x, .001f)
        assertTrue(landscape.y > 0f)
    }
    @Test fun pauseRotationAndTimestampGapResetReference() {
        val p = AirMouseMotionProcessor()
        assertNull(p.gyro(1f,0f,1_000_000_000L,0,1f))
        assertNotNull(p.gyro(1f,0f,1_010_000_000L,0,1f))
        assertNull(p.gyro(1f,0f,1_020_000_000L,1,1f))
        assertNull(p.gyro(1f,0f,2_000_000_000L,1,1f))
        p.reset()
        assertNull(p.gyro(1f,0f,2_010_000_000L,1,1f))
    }
    @Test fun rejectsNoiseAndSensitivityScalesMovement() {
        fun delta(s: Float): Float {
            val p = AirMouseMotionProcessor()
            p.gyro(0f,1f,1_000_000_000L,0,s)
            return p.gyro(0f,1f,1_010_000_000L,0,s)!!.x
        }
        assertEquals(delta(1f)*2f, delta(2f), .01f)
        val p = AirMouseMotionProcessor()
        p.gyro(0f,0f,1_000_000_000L,0,1f)
        assertNull(p.gyro(.005f,.005f,1_010_000_000L,0,1f))
    }
}
