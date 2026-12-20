package com.anicus.client.motion;

/**
 * Immutable parameter bundle for {@link CushionCameraSolver}.
 * Kept free of Minecraft types so the solver can be tested deterministically in JUnit.
 */
public record TransitionParams(
		TransitionStyle style,
		double durationSeconds,
		double cushionGiveBlocks,
		double maxHorizontalOffset,
		double maxVerticalOffset,
		double teleportCancelDistance
) {
	public static final double MIN_DURATION_SECONDS = 0.05;
	public static final double MAX_DURATION_SECONDS = 0.35;
	public static final double MIN_CUSHION_GIVE_BLOCKS = 0.0;
	public static final double MAX_CUSHION_GIVE_BLOCKS = 0.06;
	public static final double MIN_HORIZONTAL_CLAMP = 0.5;
	public static final double MAX_HORIZONTAL_CLAMP = 4.5;

	public static final double DEFAULT_DURATION_SECONDS = 0.15;
	public static final double DEFAULT_CUSHION_GIVE_BLOCKS = 0.025;
	public static final double DEFAULT_MAX_HORIZONTAL_OFFSET = 1.5;
	public static final double DEFAULT_MAX_VERTICAL_OFFSET = 2.5;
	public static final double DEFAULT_TELEPORT_CANCEL_DISTANCE = 8.0;

	public TransitionParams {
		style = style == null ? TransitionStyle.SOFT_CUSHION : style;
		durationSeconds = clamp(durationSeconds, MIN_DURATION_SECONDS, MAX_DURATION_SECONDS);
		cushionGiveBlocks = clamp(cushionGiveBlocks, MIN_CUSHION_GIVE_BLOCKS, MAX_CUSHION_GIVE_BLOCKS);
		maxHorizontalOffset = clamp(maxHorizontalOffset, MIN_HORIZONTAL_CLAMP, MAX_HORIZONTAL_CLAMP);
		maxVerticalOffset = Math.max(0.25, maxVerticalOffset);
		teleportCancelDistance = Math.max(maxHorizontalOffset + 1.0, teleportCancelDistance);
	}

	public static TransitionParams defaults() {
		return new TransitionParams(
				TransitionStyle.SOFT_CUSHION,
				DEFAULT_DURATION_SECONDS,
				DEFAULT_CUSHION_GIVE_BLOCKS,
				DEFAULT_MAX_HORIZONTAL_OFFSET,
				DEFAULT_MAX_VERTICAL_OFFSET,
				DEFAULT_TELEPORT_CANCEL_DISTANCE
		);
	}

	private static double clamp(double value, double min, double max) {
		if (!Double.isFinite(value)) {
			return min;
		}
		return Math.max(min, Math.min(max, value));
	}
}
