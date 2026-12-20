package com.anicus.client.camera;

import com.anicus.client.config.CushionAnimationConfig;
import com.anicus.client.motion.CushionCameraSolver;
import com.anicus.client.motion.TransitionParams;
import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.Cushion;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Coordinates Minecraft 26.4 camera/entity lifecycle events with the pure-Java {@link CushionCameraSolver}.
 *
 * <p>Injected inside {@code Camera.alignWithEntity} right after base eye positioning and strictly before
 * third-person {@code getMaxZoom}, {@code prepareCullFrustum}, and {@code calculateFogType}.
 */
public final class CushionCameraController {
	public enum DeltaTimeSource {
		NANOS,
		DELTA_TRACKER
	}

	/**
	 * Pullback margin (blocks) from solid block faces so the camera near clip plane (0.05 blocks)
	 * never penetrates adjacent geometry during a transitional offset.
	 */
	public static final double CLIP_MARGIN_BLOCKS = 0.12;

	/**
	 * Minimum anchor displacement (blocks) to consider a dismount position packet already applied.
	 */
	private static final double MIN_DISMOUNT_JUMP_SQ = 0.02 * 0.02;

	/**
	 * Time window to correlate split-frame packet delivery between ClientboundPlayerPositionPacket
	 * and ClientboundSetPassengersPacket.
	 */
	private static final long PACKET_CORRELATION_WINDOW_NANOS = 250_000_000L;

	private final CushionAnimationConfig config;
	private final CushionCameraSolver solver = new CushionCameraSolver();
	private final CushionTelemetryLogger telemetry = new CushionTelemetryLogger();

	private DeltaTimeSource deltaTimeSource = DeltaTimeSource.NANOS;

	// Per-frame delta state captured in Camera.update(DeltaTracker)
	private long lastFrameNanos = -1L;
	private double currentFrameDtSeconds = 0.0;
	private boolean currentFramePaused = false;

	// Previous-frame tracking
	private boolean hasLastFrame = false;
	private Entity lastCameraEntity = null;
	private boolean lastWasRidingCushion = false;
	private int lastCushionEntityId = -1;
	private double lastVisualX;
	private double lastVisualY;
	private double lastVisualZ;

	// Pre-teleport snapshot for split-frame mount (ClientboundPlayerPositionPacket -> ClientboundSetPassengersPacket)
	private boolean hasPreTeleportSnapshot = false;
	private long preTeleportNanos = 0L;
	private double preTeleportVisualX;
	private double preTeleportVisualY;
	private double preTeleportVisualZ;

	// Pending dismount snapshot for split-frame dismount (ClientboundSetPassengersPacket -> ClientboundPlayerPositionPacket)
	private boolean hasPendingDismount = false;
	private long pendingDismountExpiryNanos = 0L;
	private boolean dismountPositionPacketSeen = false;
	private double pendingDismountVisualX;
	private double pendingDismountVisualY;
	private double pendingDismountVisualZ;

	// Diagnostics for last transition
	private int lastTransitionFrames = 0;
	private int lastTransitionClippedFrames = 0;
	private double lastTransitionMaxOffset = 0.0;
	private double lastTransitionMinOffsetY = 0.0;
	private String lastTransitionKind = "none";

	public CushionCameraController(CushionAnimationConfig config) {
		this.config = config;
	}

	/**
	 * Called at the start of {@code Camera.update(DeltaTracker)} to compute frame-rate independent dt.
	 */
	public void beginFrame(DeltaTracker deltaTracker, boolean paused) {
		long now = Util.getNanos();
		this.currentFramePaused = paused;
		if (paused) {
			this.currentFrameDtSeconds = 0.0;
			this.lastFrameNanos = now;
			return;
		}
		if (deltaTimeSource == DeltaTimeSource.DELTA_TRACKER && deltaTracker != null) {
			// Minecraft's realtimeDeltaTicks is measured in 20 TPS tick units (1 tick = 0.05s)
			double dt = deltaTracker.getRealtimeDeltaTicks() * 0.05;
			this.currentFrameDtSeconds = Double.isFinite(dt) && dt > 0.0 ? dt : 0.0;
		} else {
			if (lastFrameNanos < 0L) {
				this.currentFrameDtSeconds = 0.0;
			} else {
				this.currentFrameDtSeconds = Math.max(0.0, (now - lastFrameNanos) * 1.0e-9);
			}
		}
		this.lastFrameNanos = now;
	}

	/**
	 * Called at HEAD of {@code ClientPacketListener.handleMovePlayer} before vanilla snaps the player.
	 */
	public void onPrePlayerPositionPacket(Entity localPlayer) {
		if (localPlayer == null) {
			return;
		}
		long now = Util.getNanos();
		if (!localPlayer.isPassenger()) {
			if (hasLastFrame && localPlayer == lastCameraEntity) {
				preTeleportVisualX = lastVisualX;
				preTeleportVisualY = lastVisualY;
				preTeleportVisualZ = lastVisualZ;
			} else {
				preTeleportVisualX = localPlayer.getX();
				preTeleportVisualY = localPlayer.getEyeY();
				preTeleportVisualZ = localPlayer.getZ();
			}
			preTeleportNanos = now;
			hasPreTeleportSnapshot = true;

			if (hasPendingDismount && now <= pendingDismountExpiryNanos) {
				dismountPositionPacketSeen = true;
			}
		}
	}

	/**
	 * Called inside {@code Camera.alignWithEntity} immediately after base eye {@code setPosition(DDD)V},
	 * before third-person {@code getMaxZoom}, {@code prepareCullFrustum}, and {@code calculateFogType}.
	 *
	 * @return the adjusted camera position to write back via {@code Camera.setPosition(Vec3)}, or {@code null}
	 *         if no modification is needed on this frame.
	 */
	public Vec3 applyCameraOffset(Level level, Entity entity, Vec3 rawAnchor, CameraType cameraType) {
		if (entity == null || rawAnchor == null) {
			reset();
			return null;
		}

		// Reset cleanly if the camera switched to a different entity (e.g., spectating or respawned player instance).
		if (lastCameraEntity != entity) {
			reset();
			lastCameraEntity = entity;
		}

		long now = Util.getNanos();
		Entity vehicle = entity.getVehicle();
		boolean nowRidingCushion = vehicle instanceof Cushion;
		int currentCushionId = nowRidingCushion ? vehicle.getId() : -1;

		String event = "idle";
		boolean triggeredThisFrame = false;

		if (!config.isEnabled()) {
			if (solver.isActive()) {
				solver.reset();
			}
			clearPendingStates();
			updateTrackingState(rawAnchor, rawAnchor, nowRidingCushion, currentCushionId);
			return null;
		}

		TransitionParams params = config.toTransitionParams();

		if (hasLastFrame) {
			// Expire stale packet snapshots
			if (hasPreTeleportSnapshot && (now - preTeleportNanos) > PACKET_CORRELATION_WINDOW_NANOS) {
				hasPreTeleportSnapshot = false;
			}
			if (hasPendingDismount && now > pendingDismountExpiryNanos) {
				hasPendingDismount = false;
				dismountPositionPacketSeen = false;
			}

			boolean mountedCushion = !lastWasRidingCushion && nowRidingCushion;
			boolean swappedCushion = lastWasRidingCushion && nowRidingCushion && currentCushionId != lastCushionEntityId;
			boolean dismountedCushion = lastWasRidingCushion && !nowRidingCushion;

			if (mountedCushion || swappedCushion) {
				// Cancel any leftover dismount window
				hasPendingDismount = false;
				dismountPositionPacketSeen = false;

				if (config.isAnimateSit()) {
					double startX = lastVisualX;
					double startY = lastVisualY;
					double startZ = lastVisualZ;

					// Recover pre-teleport eye position if ClientboundPlayerPositionPacket arrived on an earlier frame
					// than ClientboundSetPassengersPacket.
					double deltaSq = distSq(startX, startY, startZ, rawAnchor.x, rawAnchor.y, rawAnchor.z);
					if (mountedCushion && hasPreTeleportSnapshot && deltaSq < MIN_DISMOUNT_JUMP_SQ) {
						double preDeltaSq = distSq(preTeleportVisualX, preTeleportVisualY, preTeleportVisualZ,
								rawAnchor.x, rawAnchor.y, rawAnchor.z);
						if (preDeltaSq >= MIN_DISMOUNT_JUMP_SQ) {
							startX = preTeleportVisualX;
							startY = preTeleportVisualY;
							startZ = preTeleportVisualZ;
						}
					}
					hasPreTeleportSnapshot = false;

					boolean started = solver.trigger(
							startX - rawAnchor.x,
							startY - rawAnchor.y,
							startZ - rawAnchor.z,
							true,
							params
					);
					if (started) {
						event = swappedCushion ? "swap_cushion" : "sit_down";
						triggeredThisFrame = true;
						beginTransitionStats(event);
					}
				} else {
					solver.reset();
				}
			} else if (dismountedCushion) {
				hasPreTeleportSnapshot = false;
				// Do not animate dismount if player jumped straight into a non-Cushion vehicle (e.g. minecart/boat).
				if (vehicle == null && config.isAnimateStandUp()) {
					double jumpSq = distSq(lastVisualX, lastVisualY, lastVisualZ, rawAnchor.x, rawAnchor.y, rawAnchor.z);
					if (jumpSq >= MIN_DISMOUNT_JUMP_SQ) {
						boolean started = solver.trigger(
								lastVisualX - rawAnchor.x,
								lastVisualY - rawAnchor.y,
								lastVisualZ - rawAnchor.z,
								false,
								params
						);
						if (started) {
							event = "stand_up";
							triggeredThisFrame = true;
							beginTransitionStats(event);
						}
					} else {
						// Split-frame dismount: ClientboundSetPassengersPacket ran before ClientboundPlayerPositionPacket.
						hasPendingDismount = true;
						pendingDismountExpiryNanos = now + PACKET_CORRELATION_WINDOW_NANOS;
						dismountPositionPacketSeen = false;
						pendingDismountVisualX = lastVisualX;
						pendingDismountVisualY = lastVisualY;
						pendingDismountVisualZ = lastVisualZ;
					}
				} else if (vehicle != null) {
					solver.reset();
				}
			} else if (hasPendingDismount && !nowRidingCushion && vehicle == null) {
				double jumpSq = distSq(pendingDismountVisualX, pendingDismountVisualY, pendingDismountVisualZ,
						rawAnchor.x, rawAnchor.y, rawAnchor.z);
				if (dismountPositionPacketSeen || jumpSq >= MIN_DISMOUNT_JUMP_SQ) {
					hasPendingDismount = false;
					dismountPositionPacketSeen = false;
					if (config.isAnimateStandUp() && jumpSq >= MIN_DISMOUNT_JUMP_SQ) {
						boolean started = solver.trigger(
								pendingDismountVisualX - rawAnchor.x,
								pendingDismountVisualY - rawAnchor.y,
								pendingDismountVisualZ - rawAnchor.z,
								false,
								params
						);
						if (started) {
							event = "stand_up_deferred";
							triggeredThisFrame = true;
							beginTransitionStats(event);
						}
					}
				}
			} else if (solver.isActive() && !currentFramePaused) {
				// Only step on frames AFTER the trigger frame so frame 0 holds exact C0 continuity
				solver.step(currentFrameDtSeconds, params);
				event = solver.isActive() ? "step" : "settled";
			}
		}

		Vec3 visualPos = rawAnchor;
		boolean clipped = false;
		double appliedOffX = 0.0;
		double appliedOffY = 0.0;
		double appliedOffZ = 0.0;

		if (solver.isActive()) {
			appliedOffX = solver.offsetX();
			appliedOffY = solver.offsetY();
			appliedOffZ = solver.offsetZ();

			if (level != null) {
				double offLenSq = appliedOffX * appliedOffX + appliedOffY * appliedOffY + appliedOffZ * appliedOffZ;
				if (offLenSq > 1.0e-6) {
					double offLen = Math.sqrt(offLenSq);
					double invLen = 1.0 / offLen;
					double rayLen = offLen + CLIP_MARGIN_BLOCKS;
					Vec3 rayEnd = new Vec3(
							rawAnchor.x + appliedOffX * invLen * rayLen,
							rawAnchor.y + appliedOffY * invLen * rayLen,
							rawAnchor.z + appliedOffZ * invLen * rayLen
					);
					BlockHitResult hit = level.clip(new ClipContext(
							rawAnchor,
							rayEnd,
							ClipContext.Block.VISUAL,
							ClipContext.Fluid.NONE,
							entity
					));
					if (hit.getType() != HitResult.Type.MISS) {
						double hitDist = hit.getLocation().distanceTo(rawAnchor);
						double safeDist = Math.max(0.0, hitDist - CLIP_MARGIN_BLOCKS);
						if (safeDist < offLen) {
							double scale = safeDist / offLen;
							appliedOffX *= scale;
							appliedOffY *= scale;
							appliedOffZ *= scale;
							clipped = true;
							if (triggeredThisFrame) {
								// Start gliding immediately from the visible side of the obstacle instead of
								// stalling while the unclipped residual decays behind the wall.
								solver.clampInitialResidual(appliedOffX, appliedOffY, appliedOffZ);
							}
						}
					}
				}
			}

			visualPos = new Vec3(
					rawAnchor.x + appliedOffX,
					rawAnchor.y + appliedOffY,
					rawAnchor.z + appliedOffZ
			);

			lastTransitionFrames++;
			if (clipped) {
				lastTransitionClippedFrames++;
			}
			double appliedLen = Math.sqrt(appliedOffX * appliedOffX + appliedOffY * appliedOffY + appliedOffZ * appliedOffZ);
			lastTransitionMaxOffset = Math.max(lastTransitionMaxOffset, appliedLen);
			lastTransitionMinOffsetY = Math.min(lastTransitionMinOffsetY, appliedOffY);
		}

		if (telemetry.isRecording()) {
			String vehicleName = vehicle == null ? "none" : vehicle.getType().toShortString();
			String camType = cameraType == null ? "UNKNOWN" : cameraType.name();
			telemetry.record(
					now,
					currentFrameDtSeconds,
					event,
					params.style(),
					deltaTimeSource.name(),
					camType,
					vehicleName,
					rawAnchor.x, rawAnchor.y, rawAnchor.z,
					visualPos.x, visualPos.y, visualPos.z,
					appliedOffX, appliedOffY, appliedOffZ,
					clipped
			);
		}

		updateTrackingState(rawAnchor, visualPos, nowRidingCushion, currentCushionId);
		return solver.isActive() ? visualPos : null;
	}

	/**
	 * Clears all animation and correlation state (called on {@code Camera.reset()}, disconnect, respawn).
	 */
	public void reset() {
		solver.reset();
		hasLastFrame = false;
		lastCameraEntity = null;
		lastWasRidingCushion = false;
		lastCushionEntityId = -1;
		lastFrameNanos = -1L;
		currentFrameDtSeconds = 0.0;
		clearPendingStates();
	}

	private void clearPendingStates() {
		hasPreTeleportSnapshot = false;
		hasPendingDismount = false;
		dismountPositionPacketSeen = false;
	}

	private void updateTrackingState(Vec3 rawAnchor, Vec3 visualPos, boolean ridingCushion, int cushionId) {
		hasLastFrame = true;
		lastVisualX = visualPos.x;
		lastVisualY = visualPos.y;
		lastVisualZ = visualPos.z;
		lastWasRidingCushion = ridingCushion;
		lastCushionEntityId = cushionId;
	}

	private void beginTransitionStats(String kind) {
		lastTransitionKind = kind;
		lastTransitionFrames = 0;
		lastTransitionClippedFrames = 0;
		lastTransitionMaxOffset = 0.0;
		lastTransitionMinOffsetY = 0.0;
	}

	private static double distSq(double x1, double y1, double z1, double x2, double y2, double z2) {
		double dx = x1 - x2;
		double dy = y1 - y2;
		double dz = z1 - z2;
		return dx * dx + dy * dy + dz * dz;
	}

	public boolean isTransitionActive() {
		return solver.isActive();
	}

	public DeltaTimeSource getDeltaTimeSource() {
		return deltaTimeSource;
	}

	public void setDeltaTimeSource(DeltaTimeSource source) {
		this.deltaTimeSource = source == null ? DeltaTimeSource.NANOS : source;
	}

	public CushionTelemetryLogger getTelemetry() {
		return telemetry;
	}

	public String getLastTransitionSummary() {
		return String.format(java.util.Locale.ROOT,
				"last=%s frames=%d clipped=%d maxOff=%.4f minOffY=%.4f style=%s dt=%s",
				lastTransitionKind,
				lastTransitionFrames,
				lastTransitionClippedFrames,
				lastTransitionMaxOffset,
				lastTransitionMinOffsetY,
				config.getStyle().serializedName(),
				deltaTimeSource.name());
	}
}
