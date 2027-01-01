package dev.halone.app.pointer

import dev.halone.glasses.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class PointerSmootherTest {

    private fun direction(yawDegrees: Double, pitchDegrees: Double = 0.0): Vec3 {
        val yaw = Math.toRadians(yawDegrees)
        val pitch = Math.toRadians(pitchDegrees)
        return Vec3(
            (-sin(yaw) * cos(pitch)).toFloat(),
            sin(pitch).toFloat(),
            (-cos(yaw) * cos(pitch)).toFloat(),
        )
    }

    private fun yawDegrees(direction: Vec3): Double {
        val length = direction.length
        return Math.toDegrees(kotlin.math.atan2(-direction.x / length, -direction.z / length).toDouble())
    }

    private fun spread(values: List<Double>): Double {
        val mean = values.average()
        return sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size)
    }

    @Test
    fun `zero smoothing passes the raw direction through`() {
        val smoother = PointerSmoother(0f)
        val raw = direction(12.0, 3.0)
        val out = smoother.update(raw, 1_000_000_000)

        assertEquals(raw.x, out.x, 1e-6f)
        assertEquals(raw.y, out.y, 1e-6f)
        assertEquals(raw.z, out.z, 1e-6f)
    }

    @Test
    fun `pitch is clamped just short of straight down`() {
        val smoother = PointerSmoother(0f)

        val out = smoother.update(direction(0.0, -89.5), 1_000_000_000)

        assertEquals(-89.0, Math.toDegrees(kotlin.math.asin(out.y.toDouble())), 1e-3)
    }

    @Test
    fun `a still hand's tremor is damped`() {
        val smoother = PointerSmoother(1f)
        var t = 0L
        val inputYaw = mutableListOf<Double>()
        val outputYaw = mutableListOf<Double>()
        // 3 seconds of +/-0.2 degrees of tremor at 120 Hz.
        repeat(360) { i ->
            val yaw = if (i % 2 == 0) 0.2 else -0.2
            inputYaw += yaw
            val out = smoother.update(direction(yaw), t)
            if (i > 120) outputYaw += yawDegrees(out)
            t += 8_333_333L
        }

        assertTrue(spread(outputYaw) < spread(inputYaw) / 3)
    }

    @Test
    fun `a quick turn is not held back for long`() {
        val smoother = PointerSmoother(0.5f)
        var t = 0L
        var elapsedMs = 0L
        repeat(60) {
            smoother.update(direction(0.0), t)
            t += 8_333_333L
            elapsedMs += 8
        }
        var settledMs = -1L
        val stepStartedMs = elapsedMs
        repeat(60) {
            val out = yawDegrees(smoother.update(direction(20.0), t))
            if (settledMs < 0 && out >= 18.0) settledMs = elapsedMs - stepStartedMs
            t += 8_333_333L
            elapsedMs += 8
        }

        assertTrue("never reached 90%", settledMs >= 0)
        assertTrue("settled after $settledMs ms", settledMs <= 250)
    }

    @Test
    fun `resetting starts cleanly at the next direction`() {
        val smoother = PointerSmoother(1f)
        smoother.update(direction(40.0), 0)
        smoother.update(direction(40.0), 8_333_333)
        smoother.reset()

        val out = smoother.update(direction(-10.0), 16_666_666)

        assertEquals(-10.0, yawDegrees(out), 1e-4)
    }

    @Test
    fun `a crossing of the yaw seam does not spin the pointer around`() {
        val smoother = PointerSmoother(0.5f)
        var t = 0L
        // Stay just left of +180, then step just across the seam.
        repeat(60) {
            smoother.update(direction(179.0), t)
            t += 8_333_333L
        }
        repeat(8) {
            smoother.update(direction(-179.0), t)
            t += 8_333_333L
        }

        val out = smoother.update(direction(-179.0), t)
        // The shortest way from 179 to -179 is two degrees through the seam,
        // so the result stays behind the wearer rather than sweeping forward.
        assertTrue("z=${out.z}", out.z > 0.9f)
        assertTrue(abs(yawDegrees(out)) > 170.0)
    }

    @Test
    fun `a slow ramp is followed rather than frozen`() {
        val smoother = PointerSmoother(0.5f)
        var t = 0L
        var yaw = 0.0
        repeat(120) {
            yaw += 5.0 / 120.0
            smoother.update(direction(yaw), t)
            t += 8_333_333L
        }

        val out = yawDegrees(smoother.update(direction(yaw), t))
        assertTrue("out=$out", out > 3.5)
    }
}
