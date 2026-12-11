package io.github.lengsukq.opaldesk.external

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.View

/** Sensors exist only while the user actively controls a live desktop. */
internal class AirMouseController(context: Context, private val view: View) : SensorEventListener {
    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val sensors = listOfNotNull(manager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR),
        manager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE))
    private var registeredSensor: Sensor? = null
    private val handler = Handler(Looper.getMainLooper())
    private val choreographer = Choreographer.getInstance()
    private val processor = AirMouseMotionProcessor()
    private val quaternion = FloatArray(4)
    private var running = false
    private var framePending = false
    private var dx = 0f
    private var dy = 0f
    private var suppressUntil = 0L
    private var lastFrame = 0L
    private var lastRotation = -1
    private var gestureBlocked = false
    private var move: ((Float, Float) -> Unit)? = null
    var sensitivity = 1f
    val available get() = sensors.isNotEmpty()

    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            framePending = false
            if (!running) return
            if (lastFrame != 0L && frameTimeNanos - lastFrame < 15_000_000L) {
                schedule()
                return
            }
            lastFrame = frameTimeNanos
            val x = dx
            val y = dy
            dx = 0f
            dy = 0f
            if (x != 0f || y != 0f) move?.invoke(x,y)
        }
    }

    fun beginStationaryGesture() {
        reset()
        gestureBlocked = true
    }

    fun endStationaryGesture() {
        suppressClickMotion()
    }

    fun start(onMove: (Float, Float) -> Unit): Boolean {
        stop()
        move = onMove
        registeredSensor = sensors.firstOrNull { selected ->
            runCatching { manager?.registerListener(this, selected, 10_000, handler) == true }.getOrDefault(false)
        }
        running = registeredSensor != null
        if (!running) move = null
        return running
    }

    fun stop() {
        if (running) runCatching { manager?.unregisterListener(this) }
        registeredSensor = null
        running = false
        move = null
        reset()
    }

    fun reset() {
        processor.reset()
        dx = 0f
        dy = 0f
        lastFrame = 0L
        lastRotation = -1
        gestureBlocked = false
        suppressUntil = 0L
        if (framePending) choreographer.removeFrameCallback(frame)
        framePending = false
    }

    /** Discard hand shake caused by tapping a control, without preventing a deliberate drag. */
    fun suppressClickMotion() {
        reset()
        suppressUntil = SystemClock.elapsedRealtimeNanos() + 100_000_000L
    }

    private fun schedule() {
        if (!framePending) {
            framePending = true
            choreographer.postFrameCallback(frame)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!running || gestureBlocked || !view.isAttachedToWindow || event.timestamp < suppressUntil ||
            event.sensor != registeredSensor) return
        val rotation = view.display?.rotation ?: 0
        if (rotation != lastRotation) {
            reset()
            lastRotation = rotation
        }
        val delta = when (event.sensor.type) {
            Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                if (event.values.size < 3) return
                SensorManager.getQuaternionFromVector(quaternion, event.values)
                processor.orientation(quaternion, event.timestamp, rotation, sensitivity)
            }
            Sensor.TYPE_GYROSCOPE -> if (event.values.size >= 2) processor.gyro(event.values[0], event.values[1], event.timestamp, rotation, sensitivity) else null
            else -> null
        } ?: return
        dx = (dx + delta.x).coerceIn(-250f,250f)
        dy = (dy + delta.y).coerceIn(-250f,250f)
        schedule()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
