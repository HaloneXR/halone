package dev.halone.app.pointer

import dev.halone.glasses.math.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Damps the phone pointer's hand tremor without slowing a deliberate turn.
 *
 * A One Euro filter on yaw and pitch: a low cutoff while the hand is still, so
 * tremor does not reach the cursor, opening up as the angular speed rises so a
 * turn still feels direct. Filtering yaw and pitch rather than the quaternion
 * also drops roll, which a pointer has no use for.
 *
 * The output is a unit direction; time is supplied by the caller, so the whole
 * rule is testable without a sensor or a device.
 */
class PointerSmoother(smoothing: Float = DEFAULT) {

    /** 0 is off, 1 is the strongest the slider offers. */
    var smoothing: Float = smoothing.coerceIn(0f, 1f)
        set(value) {
            val next = value.coerceIn(0f, 1f)
            if (next == field) return
            field = next
            reset()
        }

    private var started = false
    private var lastNs = 0L
    private var lastRawYaw = 0f
    private var rawYaw = 0f
    private var lastRawPitch = 0f
    private var filteredYaw = 0f
    private var filteredPitch = 0f
    private var yawSpeed = 0f
    private var pitchSpeed = 0f

    /** Starts again from the next direction, as after a recentre. */
    fun reset() {
        started = false
        lastNs = 0L
        yawSpeed = 0f
        pitchSpeed = 0f
    }

    fun update(direction: Vec3, atNs: Long): Vec3 {
        val length = direction.length
        if (length < 1e-6f) return direction
        val d = direction * (1f / length)
        val yaw = atan2(-d.x, -d.z)
        val pitch = asin(d.y.coerceIn(-1f, 1f)).coerceIn(MIN_PITCH, MAX_PITCH)

        if (!started || smoothing <= 0.001f) {
            started = true
            lastNs = atNs
            lastRawYaw = yaw
            rawYaw = yaw
            lastRawPitch = pitch
            filteredYaw = yaw
            filteredPitch = pitch
            yawSpeed = 0f
            pitchSpeed = 0f
            return directionOf(yaw, pitch)
        }

        var dt = (atNs - lastNs) / 1e9f
        if (dt < MIN_DT) dt = MIN_DT
        if (dt > MAX_DT) dt = MAX_DT
        lastNs = atNs

        val yawStep = wrapPi(yaw - lastRawYaw)
        lastRawYaw = yaw
        rawYaw += yawStep
        val yawRate = yawStep / dt
        val pitchRate = (pitch - lastRawPitch) / dt
        lastRawPitch = pitch

        // The stronger the setting, the lower the resting cutoff and the more
        // speed opens it up.
        val cutoff = MIN_CUTOFF + (MAX_CUTOFF - MIN_CUTOFF) * (1f - smoothing)
        val beta = BETA_MAX * smoothing
        val derivativeAlpha = alpha(DERIVATIVE_CUTOFF, dt)
        yawSpeed = lowpass(yawRate, derivativeAlpha, yawSpeed)
        pitchSpeed = lowpass(pitchRate, derivativeAlpha, pitchSpeed)
        filteredYaw = lowpass(rawYaw, alpha(cutoff + beta * abs(yawSpeed), dt), filteredYaw)
        filteredPitch = lowpass(pitch, alpha(cutoff + beta * abs(pitchSpeed), dt), filteredPitch)

        val cosPitch = cos(filteredPitch)
        return Vec3(
            -sin(filteredYaw) * cosPitch,
            sin(filteredPitch),
            -cos(filteredYaw) * cosPitch,
        )
    }

    /** A unit direction from the clamped yaw and pitch the filter works in. */
    private fun directionOf(yaw: Float, pitch: Float): Vec3 {
        val cosPitch = cos(pitch)
        return Vec3(-sin(yaw) * cosPitch, sin(pitch), -cos(yaw) * cosPitch)
    }

    private fun alpha(cutoffHz: Float, dt: Float): Float {
        val tau = 1f / (2f * PI.toFloat() * cutoffHz.coerceAtLeast(0.01f))
        return dt / (tau + dt)
    }

    private fun lowpass(value: Float, alpha: Float, previous: Float) = alpha * value + (1f - alpha) * previous

    companion object {
        const val DEFAULT = 0.5f

        /** Cutoff at rest: the slider's ends. */
        private const val MIN_CUTOFF = 1.2f
        private const val MAX_CUTOFF = 6f

        /** How much a degree per second opens the cutoff up. */
        private const val BETA_MAX = 0.12f
        private const val DERIVATIVE_CUTOFF = 1.2f
        private const val MIN_DT = 0.001f
        private const val MAX_DT = 0.1f
        private val MIN_PITCH = Math.toRadians(-89.0).toFloat()
        private val MAX_PITCH = Math.toRadians(89.0).toFloat()

        fun wrapPi(angle: Float): Float {
            var a = angle
            while (a > PI.toFloat()) a -= 2f * PI.toFloat()
            while (a < -PI.toFloat()) a += 2f * PI.toFloat()
            return a
        }
    }
}
