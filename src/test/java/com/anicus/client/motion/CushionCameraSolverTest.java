package com.anicus.client.motion;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.*;

class CushionCameraSolverTest {
	private static final double EPS_CONTINUITY = 1.0e-4;
	private static final double EPS_FPS_INVARIANCE = 1.0e-3;

	@ParameterizedTest
	@EnumSource(TransitionStyle.class)
	void frameRateInvarianceAcross30_60_144_240AndJitteredFps(TransitionStyle style) {
		TransitionParams params = new TransitionParams(style, 0.15, 0.025, 1.5, 2.5, 8.0);
		double dx = 0.85, dy = 0.35, dz = -0.45;

		// Sample at common timestamps t = 0.05s, 0.10s, 0.15s (multiples of 1/20s, approximate for 30/60/144/240)
		double[] sampleTimes = {0.0333333333, 0.0666666667, 0.10, 0.1333333333, 0.1666666667};
		double[][] ref = simulateAtTimestamps(dx, dy, dz, true, params, 240.0, sampleTimes);

		for (double fps : new double[]{30.0, 60.0, 144.0}) {
			double[][] actual = simulateAtTimestamps(dx, dy, dz, true, params, fps, sampleTimes);
			for (int i = 0; i < sampleTimes.length; i++) {
				assertEquals(ref[i][0], actual[i][0], EPS_FPS_INVARIANCE,
						style + " X mismatch at fps=" + fps + " t=" + sampleTimes[i]);
				assertEquals(ref[i][1], actual[i][1], EPS_FPS_INVARIANCE,
						style + " Y mismatch at fps=" + fps + " t=" + sampleTimes[i]);
				assertEquals(ref[i][2], actual[i][2], EPS_FPS_INVARIANCE,
						style + " Z mismatch at fps=" + fps + " t=" + sampleTimes[i]);
			}
		}

		// Jittered variable frame times landing on exact t = 0.10s
		double[] jitterSteps = {0.004, 0.021, 0.009, 0.031, 0.005, 0.017, 0.013}; // sum = 0.100s
		CushionCameraSolver jitterSolver = new CushionCameraSolver();
		jitterSolver.trigger(dx, dy, dz, true, params);
		for (double dt : jitterSteps) {
			jitterSolver.step(dt, params);
		}

		CushionCameraSolver exactSolver = new CushionCameraSolver();
		exactSolver.trigger(dx, dy, dz, true, params);
		exactSolver.step(0.10, params);

		assertEquals(exactSolver.offsetX(), jitterSolver.offsetX(), EPS_FPS_INVARIANCE, style + " jitter X");
		assertEquals(exactSolver.offsetY(), jitterSolver.offsetY(), EPS_FPS_INVARIANCE, style + " jitter Y");
		assertEquals(exactSolver.offsetZ(), jitterSolver.offsetZ(), EPS_FPS_INVARIANCE, style + " jitter Z");
	}

	@ParameterizedTest
	@EnumSource(TransitionStyle.class)
	void frameZeroContinuityMatchesPreMountPosition(TransitionStyle style) {
		TransitionParams params = new TransitionParams(style, 0.15, 0.025, 1.5, 2.5, 8.0);
		double preX = 10.4, preY = 65.62, preZ = -3.2;
		double seatX = 11.0, seatY = 65.27, seatZ = -3.5;

		CushionCameraSolver solver = new CushionCameraSolver();
		assertTrue(solver.trigger(preX - seatX, preY - seatY, preZ - seatZ, true, params));

		// Before stepping dt, rendered camera = seat + offset MUST equal pre-mount camera
		assertEquals(preX, seatX + solver.offsetX(), EPS_CONTINUITY, style + " frame-0 X");
		assertEquals(preY, seatY + solver.offsetY(), EPS_CONTINUITY, style + " frame-0 Y");
		assertEquals(preZ, seatZ + solver.offsetZ(), EPS_CONTINUITY, style + " frame-0 Z");
	}

	@ParameterizedTest
	@EnumSource(TransitionStyle.class)
	void midTransitionRetargetPreservesContinuityOnRapidStandUp(TransitionStyle style) {
		TransitionParams params = new TransitionParams(style, 0.16, 0.025, 1.5, 2.5, 8.0);
		double preX = 0.0, preY = 1.62, preZ = 0.0;
		double seatX = 0.7, seatY = 1.27, seatZ = 0.3;
		double dismountX = 0.1, dismountY = 1.62, dismountZ = -0.2;

		CushionCameraSolver solver = new CushionCameraSolver();
		solver.trigger(preX - seatX, preY - seatY, preZ - seatZ, true, params);

		// Advance 70 ms (mid-sit)
		for (int i = 0; i < 7; i++) {
			solver.step(0.01, params);
		}
		double visualBeforeX = seatX + solver.offsetX();
		double visualBeforeY = seatY + solver.offsetY();
		double visualBeforeZ = seatZ + solver.offsetZ();
		double velBeforeX = solver.velocityX();
		double velBeforeY = solver.velocityY();
		double velBeforeZ = solver.velocityZ();

		// Stand up abruptly mid-sit
		assertTrue(solver.trigger(
				visualBeforeX - dismountX,
				visualBeforeY - dismountY,
				visualBeforeZ - dismountZ,
				false,
				params
		));

		// C0 position continuity across retarget for ALL styles
		assertEquals(visualBeforeX, dismountX + solver.offsetX(), EPS_CONTINUITY, style + " retarget C0 X");
		assertEquals(visualBeforeY, dismountY + solver.offsetY(), EPS_CONTINUITY, style + " retarget C0 Y");
		assertEquals(visualBeforeZ, dismountZ + solver.offsetZ(), EPS_CONTINUITY, style + " retarget C0 Z");

		// C1 velocity continuity for spring-based styles
		if (style != TransitionStyle.EASE_OUT) {
			assertEquals(velBeforeX, solver.velocityX(), 1.0e-6, style + " retarget C1 vX");
			assertEquals(velBeforeY, solver.velocityY(), 1.0e-6, style + " retarget C1 vY");
			assertEquals(velBeforeZ, solver.velocityZ(), 1.0e-6, style + " retarget C1 vZ");
		}
	}

	@ParameterizedTest
	@EnumSource(TransitionStyle.class)
	void convergesToExactZeroWithNoLingeringDrift(TransitionStyle style) {
		TransitionParams params = new TransitionParams(style, 0.15, 0.025, 1.5, 2.5, 8.0);
		CushionCameraSolver solver = new CushionCameraSolver();
		solver.trigger(0.9, 0.35, -0.6, true, params);

		// Simulate 0.6 seconds at 60 FPS (well past 0.15s settle window)
		for (int i = 0; i < 36; i++) {
			solver.step(1.0 / 60.0, params);
		}

		assertFalse(solver.isActive(), style + " should be settled and inactive");
		assertEquals(0.0, solver.offsetX(), 0.0);
		assertEquals(0.0, solver.offsetY(), 0.0);
		assertEquals(0.0, solver.offsetZ(), 0.0);
	}

	@ParameterizedTest
	@EnumSource(TransitionStyle.class)
	void handlesLagSpikesZeroDtNegativeDtAndResetSafely(TransitionStyle style) {
		TransitionParams params = new TransitionParams(style, 0.15, 0.025, 1.5, 2.5, 8.0);
		CushionCameraSolver solver = new CushionCameraSolver();
		solver.trigger(0.8, 0.35, 0.4, true, params);

		// Zero and negative dt are no-ops
		double x0 = solver.offsetX();
		solver.step(0.0, params);
		solver.step(-0.05, params);
		solver.step(Double.NaN, params);
		assertEquals(x0, solver.offsetX(), 0.0);

		// 500 ms lag spike stays finite and bounded (no explosion)
		solver.step(0.5, params);
		assertTrue(Double.isFinite(solver.offsetX()));
		assertTrue(Double.isFinite(solver.offsetY()));
		assertTrue(Double.isFinite(solver.offsetZ()));
		assertTrue(solver.offsetLength() < 0.05, style + " 500ms lag spike should be nearly settled");

		// Trigger again and verify reset() zeroes everything immediately
		solver.trigger(0.8, 0.35, 0.4, true, params);
		assertTrue(solver.isActive());
		solver.reset();
		assertFalse(solver.isActive());
		assertEquals(0.0, solver.offsetLength(), 0.0);
	}

	@Test
	void neutralSpringHasZeroOvershootOnStepInput() {
		TransitionParams params = new TransitionParams(TransitionStyle.NEUTRAL_SPRING, 0.15, 0.025, 1.5, 2.5, 8.0);
		CushionCameraSolver solver = new CushionCameraSolver();
		solver.trigger(0.9, 0.35, -0.6, true, params);

		double minY = Double.POSITIVE_INFINITY;
		for (int i = 0; i < 300; i++) {
			solver.step(0.001, params);
			minY = Math.min(minY, solver.offsetY());
			assertTrue(solver.offsetX() >= -1e-9, "X should not overshoot");
			assertTrue(solver.offsetY() >= -1e-9, "Y should not overshoot");
			assertTrue(solver.offsetZ() <= 1e-9, "Z should not overshoot");
		}
		assertTrue(minY >= 0.0);
	}

	@Test
	void softCushionBehavesConsistentlyAcrossSeatGeometries() {
		TransitionParams softParams = new TransitionParams(TransitionStyle.SOFT_CUSHION, 0.15, 0.025, 1.5, 2.5, 8.0);

		// 1. Floor sit (deltaY = +0.35): dips 1-3 cm below seated eye height, then settles
		double softFloorMin = minYDuringSit(0.0, 0.35, 0.0, softParams);
		assertTrue(softFloorMin < -0.01 && softFloorMin >= -0.03,
				"SOFT_CUSHION floor sit should dip 1-3 cm below seat, got " + softFloorMin);

		// 2. Raised bench sit (deltaY = -0.35, sitting UP onto a higher cushion): must not overshoot upward
		double softBenchMax = maxYDuringSit(0.0, -0.35, 0.0, softParams);
		assertTrue(softBenchMax <= 1e-6, "SOFT_CUSHION raised bench must not overshoot upward, got " + softBenchMax);

		// 3. Standing up in SOFT_CUSHION has ZERO downward dip (clean neutral recovery)
		CushionCameraSolver standSolver = new CushionCameraSolver();
		standSolver.trigger(0.0, -0.35, 0.0, false, softParams);
		for (int i = 0; i < 300; i++) {
			standSolver.step(0.001, softParams);
			assertTrue(standSolver.offsetY() <= 1e-9, "Stand-up must not overshoot upward");
		}
	}

	@ParameterizedTest
	@EnumSource(TransitionStyle.class)
	void clampInitialResidualEliminatesWallParkStall(TransitionStyle style) {
		TransitionParams params = new TransitionParams(style, 0.15, 0.025, 3.0, 2.5, 8.0);
		CushionCameraSolver solver = new CushionCameraSolver();
		assertTrue(solver.trigger(-2.0, 0.35, 0.0, true, params));
		solver.clampInitialResidual(-0.38, 0.066, 0.0);
		assertEquals(-0.38, solver.offsetX(), 1e-6);

		// Very next 10ms frame must immediately begin moving toward 0 (no wall-park stall)
		solver.step(0.01, params);
		assertTrue(Math.abs(solver.offsetX()) < 0.37,
				style + " should immediately move inward after initial clip clamp, got " + solver.offsetX());
	}

	@Test
	void horizontalClampAndTeleportCancelGuard() {
		TransitionParams params = new TransitionParams(TransitionStyle.SOFT_CUSHION, 0.15, 0.025, 1.5, 2.5, 8.0);
		CushionCameraSolver solver = new CushionCameraSolver();

		// Max-reach sit (3.0, 0.35, 4.0) -> horizontal length 5.0 clamped to 1.5, direction preserved (3:4 ratio)
		assertTrue(solver.trigger(3.0, 0.35, 4.0, true, params));
		assertEquals(0.9, solver.offsetX(), 1.0e-6);
		assertEquals(0.35, solver.offsetY(), 1.0e-6);
		assertEquals(1.2, solver.offsetZ(), 1.0e-6);

		// Teleport distance (> 8.0 blocks) cancels animation and resets to 0
		assertFalse(solver.trigger(12.0, 0.0, 0.0, true, params));
		assertFalse(solver.isActive());
		assertEquals(0.0, solver.offsetLength(), 0.0);
	}

	private static double minYDuringSit(double dx, double dy, double dz, TransitionParams params) {
		CushionCameraSolver s = new CushionCameraSolver();
		s.trigger(dx, dy, dz, true, params);
		double min = Double.POSITIVE_INFINITY;
		for (int i = 0; i < 400; i++) {
			s.step(0.001, params);
			min = Math.min(min, s.offsetY());
		}
		return min;
	}

	private static double maxYDuringSit(double dx, double dy, double dz, TransitionParams params) {
		CushionCameraSolver s = new CushionCameraSolver();
		s.trigger(dx, dy, dz, true, params);
		double max = Double.NEGATIVE_INFINITY;
		for (int i = 0; i < 400; i++) {
			s.step(0.001, params);
			max = Math.max(max, s.offsetY());
		}
		return max;
	}

	private static double[][] simulateAtTimestamps(
			double dx, double dy, double dz, boolean sittingDown,
			TransitionParams params, double fps, double[] sampleTimes
	) {
		CushionCameraSolver solver = new CushionCameraSolver();
		solver.trigger(dx, dy, dz, sittingDown, params);
		double dt = 1.0 / fps;
		double t = 0.0;
		double[][] out = new double[sampleTimes.length][3];

		for (int idx = 0; idx < sampleTimes.length; idx++) {
			double targetT = sampleTimes[idx];
			while (t + dt <= targetT + 1.0e-9) {
				solver.step(dt, params);
				t += dt;
			}
			// Step exact remaining sub-frame so we compare identical wall-clock timestamps
			double rem = targetT - t;
			if (rem > 1.0e-9) {
				solver.step(rem, params);
				t = targetT;
			}
			out[idx][0] = solver.offsetX();
			out[idx][1] = solver.offsetY();
			out[idx][2] = solver.offsetZ();
		}
		return out;
	}
}
