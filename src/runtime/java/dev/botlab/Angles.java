package dev.botlab;

import java.util.EnumSet;
import java.util.Set;

/** Aiming and steering math in Minecraft's degrees: yaw 0 is south (+z), 90 is west (-x). */
public final class Angles {
	/** How quickly a turn eases out: higher is snappier. */
	private static final double EASE = 14;
	/** Turning speed limits, in degrees per second. */
	private static final double SLOWEST = 25;
	private static final double FASTEST = 600;

	private Angles() {
	}

	/** The same angle between -180 and 180. */
	public static double wrap(double degrees) {
		return ((degrees + 180) % 360 + 360) % 360 - 180;
	}

	public static double yaw(double dx, double dz) {
		return Math.toDegrees(Math.atan2(-dx, dz));
	}

	public static double pitch(double dx, double dy, double dz) {
		return -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
	}

	/** How far to turn this frame: fast when far off, easing out near the target, never past it. */
	public static double step(double difference, double seconds) {
		double eased = Math.abs(difference) * (1 - Math.exp(-EASE * seconds));
		double limited = Math.max(SLOWEST * seconds, Math.min(FASTEST * seconds, eased));
		return Math.min(limited, Math.abs(difference)) * Math.signum(difference);
	}

	/** Which movement keys go towards moveYaw while looking at lookYaw. */
	public static Set<Move> keys(double lookYaw, double moveYaw) {
		double turn = wrap(moveYaw - lookYaw);
		Set<Move> keys = EnumSet.noneOf(Move.class);
		if (Math.abs(turn) < 67.5) keys.add(Move.FORWARD);
		if (Math.abs(turn) > 112.5) keys.add(Move.BACK);
		if (turn > 22.5 && turn < 157.5) keys.add(Move.RIGHT);
		if (turn < -22.5 && turn > -157.5) keys.add(Move.LEFT);
		return keys;
	}
}
