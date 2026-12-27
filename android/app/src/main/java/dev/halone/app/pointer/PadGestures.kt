package dev.halone.app.pointer

import kotlin.math.abs
import kotlin.math.hypot

/**
 * What the wearer is doing on a phone screen they cannot see.
 *
 * Gestures are told apart by finger count and by time and travel, never by
 * where they land. Positions are in dp and times in milliseconds, supplied by
 * the caller, so every rule here is testable without a touchscreen. What each
 * gesture *does* is a setting; this only says which one happened.
 *
 * - tap with 1, 2 or 3 fingers: lifted before the hold time
 * - hold with 1, 2 or 3 fingers: kept down past [holdMs], until a finger lifts
 * - one finger swiped past [DEADZONE_DP]: scroll, the finger's travel dragging the page
 * - two fingers whose distance changes past [PINCH_SLOP_DP] before a hold:
 *   pinch, reported as the spread relative to where it began
 */
class PadGestures(private val listener: Listener) {

    interface Listener {
        /**
         * A touch landed. The listener can remember what was under the pointer
         * before the tap nudged the phone, and aim the tap there.
         */
        fun onDown() {}
        fun onTap(fingers: Int) {}
        fun onHoldStart(fingers: Int) {}
        fun onHoldEnd(fingers: Int) {}
        fun onScrollStart() {}
        fun onScrollMove(dxDp: Float, dyDp: Float) {}
        fun onScrollEnd() {}

        /** Two fingers started changing their distance; [onPinch] follows. */
        fun onPinchStart() {}

        /** The spread relative to where the pinch began: 1 unchanged, >1 apart, <1 together. */
        fun onPinch(scale: Float) {}
        fun onPinchEnd() {}

        /** Every finger is up: the gesture is over, however it ended. */
        fun onTouchUp() {}
    }

    private sealed interface State
    private data object Idle : State

    /**
     * Fingers are down and nothing is decided. The clock restarts when a finger
     * joins: a three-finger gesture arrives one finger at a time, and must not
     * become a two-finger hold on the way.
     */
    private data class Pending(
        val since: Long,
        val fingers: Int,
        val x: Float,
        val y: Float,
        val spread: Float = 0f,
    ) : State
    private data class Swiping(var lastX: Float, var lastY: Float) : State
    private data class Holding(val fingers: Int) : State
    private data class Pinching(val startSpread: Float) : State

    /** The gesture has been decided and acted on; ignore everything until all fingers lift. */
    private data object Spent : State

    private var state: State = Idle

    fun down(at: Long, x: Float, y: Float) {
        state = Pending(at, 1, x, y)
        listener.onDown()
    }

    /**
     * [count] fingers are down with their centroid at [x], [y], and, for two
     * fingers, [spread] between them — all in dp.
     */
    fun move(count: Int, x: Float, y: Float, spread: Float) {
        when (val current = state) {
            is Pending -> {
                if (current.fingers == 1 && count == 1 && hypot(x - current.x, y - current.y) > DEADZONE_DP) {
                    state = Swiping(x, y)
                    listener.onScrollStart()
                    listener.onScrollMove(x - current.x, y - current.y)
                    return
                }
                if (current.fingers == 2 && count == 2 && startsPinch(current.spread, spread)) {
                    state = Pinching(current.spread)
                    listener.onPinchStart()
                    listener.onPinch(spread / current.spread)
                    return
                }
                if (count >= 2) {
                    // Keep the spread the pair started with: a pinch is
                    // measured from where the two fingers first landed.
                    state = current.copy(x = x, y = y)
                }
            }
            is Swiping -> {
                listener.onScrollMove(x - current.lastX, y - current.lastY)
                current.lastX = x
                current.lastY = y
            }
            is Pinching -> if (count == 2) listener.onPinch(spread / current.startSpread)
            else -> Unit
        }
    }

    /** [fingers] is how many are down now, the new one included. */
    fun fingerAdded(at: Long, fingers: Int, spread: Float = 0f) {
        when (val current = state) {
            is Pending -> state = current.copy(
                since = at,
                fingers = fingers.coerceAtMost(MAX_FINGERS),
                spread = if (fingers == 2) spread else 0f,
            )
            is Pinching -> {
                // A third finger is not part of the pinch; ignore all of it
                // rather than zooming until the hand comes off.
                listener.onPinchEnd()
                state = Spent
            }
            else -> Unit
        }
    }

    /** A finger lifted while at least one other stays down. */
    fun fingerLifted() {
        when (val current = state) {
            is Pending -> {
                listener.onTap(current.fingers)
                state = Spent
            }
            is Holding -> {
                listener.onHoldEnd(current.fingers)
                state = Spent
            }
            is Pinching -> {
                listener.onPinchEnd()
                state = Spent
            }
            else -> Unit
        }
    }

    fun up(at: Long) {
        when (val current = state) {
            is Pending -> if (at - current.since < holdMs(current.fingers)) listener.onTap(current.fingers)
            is Swiping -> listener.onScrollEnd()
            is Holding -> listener.onHoldEnd(current.fingers)
            is Pinching -> listener.onPinchEnd()
            else -> Unit
        }
        state = Idle
        listener.onTouchUp()
    }

    fun cancel() = up(Long.MAX_VALUE)

    /** Promotes a gesture that has waited long enough. Call at the times [nextDeadline] asks for. */
    fun tick(at: Long) {
        val current = state
        if (current is Pending && at - current.since >= holdMs(current.fingers)) {
            state = Holding(current.fingers)
            listener.onHoldStart(current.fingers)
        }
    }

    /** When [tick] next has something to decide, or null. */
    fun nextDeadline(): Long? = (state as? Pending)?.let { it.since + holdMs(it.fingers) }

    /** What a held press turns out to be: the pointer moving makes it a drag, staying put a context menu. */
    enum class HoldIntent { UNDECIDED, DRAG, MENU }

    companion object {
        const val DEADZONE_DP = 16f
        const val MAX_FINGERS = 3

        /** How far two fingers must change their distance before it is a pinch rather than a hold. */
        const val PINCH_SLOP_DP = 12f

        /** Fingers this close together have no meaningful spread to divide by. */
        const val MIN_SPREAD_DP = 24f

        /**
         * How long the finger has to stay down without the pointer moving for
         * it to be a context menu. It matches the one-finger hold time, so a
         * tap ([holdMs]) is always a click and a longer still press is always
         * a menu; moving the pointer before then is a drag.
         */
        const val STILL_MS = 600L
        const val STILL_SLOP_DEGREES = 1f

        private fun startsPinch(start: Float, now: Float): Boolean =
            start >= MIN_SPREAD_DP && now >= MIN_SPREAD_DP && abs(now - start) > PINCH_SLOP_DP

        /**
         * Decides a one-finger hold by what the pointer does after it starts,
         * as a long press on a touchscreen: moving past [STILL_SLOP_DEGREES]
         * drags, staying inside it for [STILL_MS] or letting go first opens
         * the context menu.
         */
        fun holdIntent(elapsedMs: Long, movedDegrees: Float, released: Boolean = false): HoldIntent = when {
            movedDegrees > STILL_SLOP_DEGREES -> HoldIntent.DRAG
            released || elapsedMs >= STILL_MS -> HoldIntent.MENU
            else -> HoldIntent.UNDECIDED
        }

        /**
         * One finger has to be held long enough not to be a slow tap. Two is
         * the grab, which worn wanted to be quick, but not so quick that a
         * two-finger tap cannot be made.
         */
        fun holdMs(fingers: Int): Long = when (fingers) {
            2 -> 300L
            else -> 600L
        }
    }
}
