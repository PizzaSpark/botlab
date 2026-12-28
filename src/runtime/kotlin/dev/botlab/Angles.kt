package dev.botlab

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sign

/** Aiming and steering math in Minecraft's degrees: yaw 0 is south (+z), 90 is west (-x). */
object Angles {
    fun wrap(degrees: Double): Double {
        val turned = ((degrees + 180) % 360 + 360) % 360
        return turned - 180
    }

    fun yaw(dx: Double, dz: Double) = Math.toDegrees(atan2(-dx, dz))

    fun pitch(dx: Double, dy: Double, dz: Double) = -Math.toDegrees(atan2(dy, hypot(dx, dz)))

    /** How far to turn this frame: fast when far off, easing out near the target, never past it. */
    fun step(difference: Double, seconds: Double, ease: Double = 14.0, slowest: Double = 25.0, fastest: Double = 600.0): Double {
        val eased = abs(difference) * (1 - exp(-ease * seconds))
        val size = min(eased.coerceIn(slowest * seconds, fastest * seconds), abs(difference))
        return size * sign(difference)
    }

    /** Which movement keys go towards [moveYaw] while looking at [lookYaw]. */
    fun keys(lookYaw: Double, moveYaw: Double): Set<Move> {
        val turn = wrap(moveYaw - lookYaw)
        return buildSet {
            if (abs(turn) < 67.5) add(Move.FORWARD)
            if (abs(turn) > 112.5) add(Move.BACK)
            if (turn > 22.5 && turn < 157.5) add(Move.RIGHT)
            if (turn < -22.5 && turn > -157.5) add(Move.LEFT)
        }
    }
}

enum class Move { FORWARD, BACK, LEFT, RIGHT, JUMP }
