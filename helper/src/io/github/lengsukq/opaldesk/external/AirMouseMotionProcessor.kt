package io.github.lengsukq.opaldesk.external

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sqrt

/** Pure relative-angle processor. No absolute heading or magnetometer dependency. */
internal class AirMouseMotionProcessor {
    data class Delta(val x: Float, val y: Float)
    private var previous: FloatArray? = null
    private var timestamp = 0L
    private var rotation = -1
    private var filteredX = 0f
    private var filteredY = 0f
    private var biasX = 0f
    private var biasY = 0f
    private var stillSeconds = 0f

    fun reset() {
        previous = null
        timestamp = 0L
        rotation = -1
        filteredX = 0f
        filteredY = 0f
        biasX = 0f
        biasY = 0f
        stillSeconds = 0f
    }

    fun orientation(q: FloatArray, time: Long, screenRotation: Int, sensitivity: Float): Delta? {
        if (q.size < 4 || (0..3).any { !q[it].isFinite() }) { reset(); return null }
        val length = sqrt(q[0]*q[0]+q[1]*q[1]+q[2]*q[2]+q[3]*q[3])
        if (length < .001f) { reset(); return null }
        val next = FloatArray(4) { q[it] / length }
        val old = previous
        val dt = elapsed(time, screenRotation)
        previous = next
        if (old == null || dt == null) return null
        // conjugate(previous) * current: rotation in the prior device-local coordinate frame.
        val w = old[0]*next[0] + old[1]*next[1] + old[2]*next[2] + old[3]*next[3]
        val x = old[0]*next[1] - old[1]*next[0] - old[2]*next[3] + old[3]*next[2]
        val y = old[0]*next[2] + old[1]*next[3] - old[2]*next[0] - old[3]*next[1]
        val z = old[0]*next[3] - old[1]*next[2] + old[2]*next[1] - old[3]*next[0]
        val norm = sqrt(x*x + y*y + z*z)
        if (norm < 1e-7f) return velocity(0f, 0f, dt, screenRotation, sensitivity, false)
        val factor = (2f * atan2(norm, abs(w)) / norm) * if (w < 0f) -1f else 1f
        return velocity(x*factor/dt, y*factor/dt, dt, screenRotation, sensitivity, false)
    }

    fun gyro(x: Float, y: Float, time: Long, screenRotation: Int, sensitivity: Float): Delta? {
        val dt = elapsed(time, screenRotation) ?: return null
        return velocity(x, y, dt, screenRotation, sensitivity, true)
    }

    private fun elapsed(time: Long, screenRotation: Int): Float? {
        if (timestamp == 0L || rotation != screenRotation || time <= timestamp || time - timestamp > 150_000_000L) {
            reset()
            timestamp = time
            rotation = screenRotation
            return null
        }
        val dt = (time - timestamp) / 1_000_000_000f
        timestamp = time
        return dt.coerceIn(.001f, .05f)
    }

    private fun velocity(rawX: Float, rawY: Float, dt: Float, rot: Int, sensitivity: Float, gyro: Boolean): Delta? {
        if (!rawX.isFinite() || !rawY.isFinite() || hypot(rawX, rawY) > 20f) { reset(); return null }
        if (gyro && hypot(rawX-biasX, rawY-biasY) < .045f) {
            stillSeconds += dt
            if (stillSeconds > .35f) {
                val a = (dt * 1.8f).coerceIn(0f, 1f)
                biasX += (rawX-biasX)*a
                biasY += (rawY-biasY)*a
            }
        } else stillSeconds = 0f
        val x = rawX - biasX
        val y = rawY - biasY
        val speed = hypot(x, y)
        if (speed < .018f) {
            filteredX = 0f
            filteredY = 0f
            return null
        }
        // Adaptive low-pass: stronger smoothing for fine motions; low lag for fast sweeps.
        val cutoff = 3.5f + 8f * speed.coerceAtMost(4f)
        val alpha = 1f - exp(-6.283185f * cutoff * dt)
        filteredX += alpha * (x - filteredX)
        filteredY += alpha * (y - filteredY)
        val (sx, sy) = when (rot) {
            1 -> filteredY to -filteredX
            2 -> -filteredX to -filteredY
            3 -> -filteredY to filteredX
            else -> filteredX to filteredY
        }
        val gain = 800f * sensitivity.coerceIn(.5f, 3f) * (1f + .6f * (speed - .25f).coerceIn(0f, 2f))
        // Positive yaw about the screen's up axis turns the pointing direction left
        // (device forward is -Z), while screen coordinates increase to the right.
        return Delta((-sy * gain * dt).coerceIn(-180f,180f), (sx * gain * dt).coerceIn(-180f,180f))
    }
}
