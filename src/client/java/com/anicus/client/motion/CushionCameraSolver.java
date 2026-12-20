package com.anicus.client.motion;

/**
 * Pure-Java, allocation-free view-origin inertialization solver for cushion mount/dismount transitions.
 *
 * <p>The solver maintains a decaying residual offset {@code (offsetX, offsetY, offsetZ)} applied on top
 * of Minecraft's live entity-aligned camera anchor. All modes use exact closed-form analytical equations
 * so trajectories are frame-rate independent and unconditionally stable for any finite {@code dt}.
 */
public final class CushionCameraSolver {
	/**
	 * For a critically damped step response (1 + w*T)*exp(-w*T) = 0.02 -> w*T ~= 5.8339 (98% settled at T).
	 */
	public static final double CRITICAL_SETTLE_FACTOR = 5.83392;

	/**
	 * Slightly snappier travel pole in SOFT_CUSHION mode so travel reaches the seat just as the cushion dip peaks.
	 */
	private static final double SOFT_TRAVEL_SETTLE_FACTOR = 6.6;

	/**
	 * Cushion compression pulse timing: peaks at ~0.78 * T and completes cleanly at 1.25 * T.
	 */
	private static final double GIVE_DURATION_MULTIPLIER = 1.25;
	private static final double GIVE_ASYMMETRY_EXPONENT = 1.45;

	/**
	 * Position and velocity thresholds below which residual motion snaps cleanly to exact zero.
	 */
	public static final double POSITION_EPSILON = 1.0e-4;
	public static final double VELOCITY_EPSILON = 1.0e-3;

	private static final double MAX_FINITE_DT_SECONDS = 2.0;

	// Main 3-axis travel residual and velocity (blocks, blocks/sec)
	private double offsetX;
	private double offsetY;
	private double offsetZ;
	private double velX;
	private double velY;
	private double velZ;

	// Arrival-timed cushion compression dip channel (active only during SOFT_CUSHION sit-down)
	private boolean giveActive;
	private double giveAmplitude;
	private double giveElapsedSeconds;
	private double giveDurationSeconds;
	private double giveOffsetY;
	private double giveVelY;

	// Fixed-duration cubic ease-out state (used when style == EASE_OUT)
	private double easeStartX;
	private double easeStartY;
	private double easeStartZ;
	private double easeElapsedSeconds;
	private double easeDurationSeconds;

	// Cached total output (main residual + giveOffsetY)
	private double totalX;
	private double totalY;
	private double totalZ;

	private boolean active;
	private TransitionStyle activeStyle = TransitionStyle.SOFT_CUSHION;

	/**
	 * Trigger or retarget a transition from the current visual camera position to a new anchor.
	 *
	 * @param deltaX      {@code previousVisualAnchor.x - newAnchor.x}
	 * @param deltaY      {@code previousVisualAnchor.y - newAnchor.y}
	 * @param deltaZ      {@code previousVisualAnchor.z - newAnchor.z}
	 * @param sittingDown {@code true} when mounting a cushion, {@code false} when standing up
	 * @param params      active motion parameters
	 * @return {@code true} if a transition was started/retargeted, {@code false} if rejected (e.g., teleport)
	 */
	public boolean trigger(double deltaX, double deltaY, double deltaZ, boolean sittingDown, TransitionParams params) {
		if (params == null || !Double.isFinite(deltaX) || !Double.isFinite(deltaY) || !Double.isFinite(deltaZ)) {
			reset();
			return false;
		}

		double totalDistSq = deltaX * deltaX + deltaY * deltaY + deltaZ * deltaZ;
		double cancelDist = params.teleportCancelDistance();
		if (totalDistSq > cancelDist * cancelDist) {
			reset();
			return false;
		}

		// Clamp horizontal reach and extreme vertical deltas for vestibular comfort
		double clampedX = deltaX;
		double clampedZ = deltaZ;
		double horizSq = clampedX * clampedX + clampedZ * clampedZ;
		double maxHoriz = params.maxHorizontalOffset();
		if (horizSq > maxHoriz * maxHoriz) {
			double scale = maxHoriz / Math.sqrt(horizSq);
			clampedX *= scale;
			clampedZ *= scale;
		}
		double clampedY = clamp(deltaY, -params.maxVerticalOffset(), params.maxVerticalOffset());

		// Capture instantaneous combined velocity before retargeting for C1 continuity on springs.
		double prevVelX = active ? velX : 0.0;
		double prevVelY = active ? (velY + giveVelY) : 0.0;
		double prevVelZ = active ? velZ : 0.0;

		TransitionStyle style = params.style();
		this.activeStyle = style;

		clearGiveChannel();

		if (style == TransitionStyle.EASE_OUT) {
			this.easeStartX = clampedX;
			this.easeStartY = clampedY;
			this.easeStartZ = clampedZ;
			this.easeElapsedSeconds = 0.0;
			this.easeDurationSeconds = params.durationSeconds();

			this.offsetX = clampedX;
			this.offsetY = clampedY;
			this.offsetZ = clampedZ;
			this.velX = 0.0;
			this.velY = 0.0;
			this.velZ = 0.0;
		} else {
			this.offsetX = clampedX;
			this.offsetY = clampedY;
			this.offsetZ = clampedZ;
			this.velX = prevVelX;
			this.velY = prevVelY;
			this.velZ = prevVelZ;

			if (style == TransitionStyle.SOFT_CUSHION && sittingDown && params.cushionGiveBlocks() > 1.0e-5) {
				this.giveActive = true;
				this.giveAmplitude = params.cushionGiveBlocks();
				this.giveElapsedSeconds = 0.0;
				this.giveDurationSeconds = params.durationSeconds() * GIVE_DURATION_MULTIPLIER;
				this.giveOffsetY = 0.0;
				this.giveVelY = 0.0;
			}
		}

		this.active = true;
		updateTotals();

		if (isEffectivelySettled()) {
			reset();
			return false;
		}
		return true;
	}

	/**
	 * Clamps the active residual position to a wall-clipped vector on the trigger frame so the camera
	 * begins gliding immediately from the visible side of an obstacle instead of stalling against it.
	 */
	public void clampInitialResidual(double clippedX, double clippedY, double clippedZ) {
		if (!active || !Double.isFinite(clippedX) || !Double.isFinite(clippedY) || !Double.isFinite(clippedZ)) {
			return;
		}
		this.offsetX = clippedX;
		this.offsetY = clippedY - this.giveOffsetY;
		this.offsetZ = clippedZ;
		if (this.activeStyle == TransitionStyle.EASE_OUT) {
			this.easeStartX = clippedX;
			this.easeStartY = clippedY;
			this.easeStartZ = clippedZ;
		}
		updateTotals();
		if (isEffectivelySettled()) {
			reset();
		}
	}

	/**
	 * Advance the solver by {@code dtSeconds} real seconds.
	 */
	public void step(double dtSeconds, TransitionParams params) {
		if (!active || params == null) {
			return;
		}
		if (!Double.isFinite(dtSeconds) || dtSeconds <= 0.0) {
			return;
		}
		double dt = Math.min(dtSeconds, MAX_FINITE_DT_SECONDS);

		if (activeStyle == TransitionStyle.EASE_OUT) {
			stepEaseOut(dt);
		} else {
			double duration = params.durationSeconds();
			double settleFactor = (activeStyle == TransitionStyle.SOFT_CUSHION && giveActive)
					? SOFT_TRAVEL_SETTLE_FACTOR
					: CRITICAL_SETTLE_FACTOR;
			double omega = settleFactor / duration;

			stepCriticalAxisX(omega, dt);
			stepCriticalAxisY(omega, dt);
			stepCriticalAxisZ(omega, dt);

			if (giveActive) {
				stepGivePulse(dt);
			}
		}

		updateTotals();
		if (isEffectivelySettled()) {
			reset();
		}
	}

	private void stepEaseOut(double dt) {
		easeElapsedSeconds += dt;
		double duration = Math.max(TransitionParams.MIN_DURATION_SECONDS, easeDurationSeconds);
		if (easeElapsedSeconds >= duration) {
			offsetX = 0.0;
			offsetY = 0.0;
			offsetZ = 0.0;
			velX = 0.0;
			velY = 0.0;
			velZ = 0.0;
			return;
		}
		double u = easeElapsedSeconds / duration;
		double remaining = 1.0 - u;
		double factor = remaining * remaining * remaining;
		double derivFactor = -3.0 * remaining * remaining / duration;
		offsetX = easeStartX * factor;
		offsetY = easeStartY * factor;
		offsetZ = easeStartZ * factor;
		velX = easeStartX * derivFactor;
		velY = easeStartY * derivFactor;
		velZ = easeStartZ * derivFactor;
	}

	private void stepCriticalAxisX(double omega, double dt) {
		double e = Math.exp(-omega * dt);
		double j1 = velX + omega * offsetX;
		offsetX = e * (offsetX + j1 * dt);
		velX = e * (velX - omega * j1 * dt);
	}

	private void stepCriticalAxisY(double omega, double dt) {
		double e = Math.exp(-omega * dt);
		double j1 = velY + omega * offsetY;
		offsetY = e * (offsetY + j1 * dt);
		velY = e * (velY - omega * j1 * dt);
	}

	private void stepCriticalAxisZ(double omega, double dt) {
		double e = Math.exp(-omega * dt);
		double j1 = velZ + omega * offsetZ;
		offsetZ = e * (offsetZ + j1 * dt);
		velZ = e * (velZ - omega * j1 * dt);
	}

	private void stepGivePulse(double dt) {
		giveElapsedSeconds += dt;
		if (giveElapsedSeconds >= giveDurationSeconds || giveDurationSeconds <= 0.0) {
			clearGiveChannel();
			return;
		}
		double tau = giveElapsedSeconds / giveDurationSeconds;
		double warped = Math.pow(tau, GIVE_ASYMMETRY_EXPONENT);
		double theta = Math.PI * warped;
		double sinTheta = Math.sin(theta);
		double cosTheta = Math.cos(theta);

		giveOffsetY = -giveAmplitude * sinTheta * sinTheta;

		double dWarpedDt = GIVE_ASYMMETRY_EXPONENT * Math.pow(tau, GIVE_ASYMMETRY_EXPONENT - 1.0) / giveDurationSeconds;
		giveVelY = -giveAmplitude * Math.PI * (2.0 * sinTheta * cosTheta) * dWarpedDt;
	}

	private void clearGiveChannel() {
		giveActive = false;
		giveAmplitude = 0.0;
		giveElapsedSeconds = 0.0;
		giveDurationSeconds = 0.0;
		giveOffsetY = 0.0;
		giveVelY = 0.0;
	}

	private void updateTotals() {
		totalX = offsetX;
		totalY = offsetY + giveOffsetY;
		totalZ = offsetZ;
	}

	private boolean isEffectivelySettled() {
		if (!Double.isFinite(totalX) || !Double.isFinite(totalY) || !Double.isFinite(totalZ)
				|| !Double.isFinite(velX) || !Double.isFinite(velY) || !Double.isFinite(velZ)
				|| !Double.isFinite(giveOffsetY) || !Double.isFinite(giveVelY)) {
			return true;
		}
		if (activeStyle == TransitionStyle.EASE_OUT) {
			return easeElapsedSeconds >= easeDurationSeconds
					|| (Math.abs(offsetX) < POSITION_EPSILON
					&& Math.abs(offsetY) < POSITION_EPSILON
					&& Math.abs(offsetZ) < POSITION_EPSILON);
		}
		if (giveActive) {
			return false;
		}
		return Math.abs(offsetX) < POSITION_EPSILON
				&& Math.abs(offsetY) < POSITION_EPSILON
				&& Math.abs(offsetZ) < POSITION_EPSILON
				&& Math.abs(velX) < VELOCITY_EPSILON
				&& Math.abs(velY) < VELOCITY_EPSILON
				&& Math.abs(velZ) < VELOCITY_EPSILON;
	}

	public void reset() {
		offsetX = 0.0;
		offsetY = 0.0;
		offsetZ = 0.0;
		velX = 0.0;
		velY = 0.0;
		velZ = 0.0;
		clearGiveChannel();
		easeStartX = 0.0;
		easeStartY = 0.0;
		easeStartZ = 0.0;
		easeElapsedSeconds = 0.0;
		easeDurationSeconds = 0.0;
		totalX = 0.0;
		totalY = 0.0;
		totalZ = 0.0;
		active = false;
	}

	public boolean isActive() {
		return active;
	}

	public double offsetX() {
		return totalX;
	}

	public double offsetY() {
		return totalY;
	}

	public double offsetZ() {
		return totalZ;
	}

	public double velocityX() {
		return velX;
	}

	public double velocityY() {
		return velY + giveVelY;
	}

	public double velocityZ() {
		return velZ;
	}

	public double offsetLength() {
		return Math.sqrt(totalX * totalX + totalY * totalY + totalZ * totalZ);
	}

	public TransitionStyle activeStyle() {
		return activeStyle;
	}

	private static double clamp(double value, double min, double max) {
		return Math.max(min, Math.min(max, value));
	}
}
