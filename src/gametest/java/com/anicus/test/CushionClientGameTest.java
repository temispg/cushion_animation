package com.anicus.test;

import com.anicus.client.CussionAnimationClient;
import com.anicus.client.camera.CushionCameraController;
import com.anicus.client.camera.CushionTelemetryLogger;
import com.anicus.client.compat.ModMenuIntegration;
import com.anicus.client.config.CushionAnimationConfig;
import com.anicus.client.gui.CushionConfigScreen;
import com.anicus.client.motion.TransitionStyle;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Util;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.Cushion;
import net.minecraft.world.entity.vehicle.minecart.Minecart;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * End-to-end automated Minecraft 26.4 client experiment & verification suite.
 * Runs in a real 26.4 client with Mixin checks and Mod Menu loaded.
 */
public final class CushionClientGameTest implements FabricClientGameTest {
	private static final Logger LOGGER = LoggerFactory.getLogger("cussion-animation-test");

	@Override
	public void runTest(ClientGameTestContext context) {
		Path traceDir = FabricLoader.getInstance().getGameDir().getParent().resolve("build").resolve("cushion-experiments");

		// 1. Verify Mod Menu presence and CushionConfigScreen rendering + persistence
		verifyModMenuAndConfigScreen(context);

		// 2. Boot a real singleplayer world and run live Cushion camera experiments
		try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
			singleplayer.getConnection().waitForChunksRender();
			runInWorldExperiments(context, singleplayer, traceDir);
		}
	}

	private void verifyModMenuAndConfigScreen(ClientGameTestContext context) {
		boolean modMenuLoaded = FabricLoader.getInstance().isModLoaded("modmenu");
		assertTrue(modMenuLoaded, "Mod Menu must be loaded in dev client gametest");

		context.runOnClient(mc -> {
			ModMenuIntegration integration = new ModMenuIntegration();
			var screen = integration.getModConfigScreenFactory().create(mc.gui.screen());
			assertTrue(screen instanceof CushionConfigScreen, "ModMenuIntegration must return CushionConfigScreen");
			mc.gui.setScreen(screen);
		});
		context.waitTicks(2);
		context.takeScreenshot("modmenu-config-screen");

		// Close screen via Done and confirm config saves cleanly
		context.runOnClient(mc -> {
			assertTrue(mc.gui.screen() instanceof CushionConfigScreen, "CushionConfigScreen should stay open");
			mc.gui.screen().onClose();
		});
		context.waitTick();
		LOGGER.info("PASS: Mod Menu integration & CushionConfigScreen verified");
	}

	private void runInWorldExperiments(
			ClientGameTestContext context,
			TestSingleplayerContext singleplayer,
			Path traceDir
	) {
		var server = singleplayer.getServer();
		var clientWorld = singleplayer.getConnection();

		// Build a clean test platform at y = 120 in the sky so terrain never interferes
		server.runOnServer(srv -> {
			ServerLevel level = srv.overworld();
			for (int x = -8; x <= 14; x++) {
				for (int z = -8; z <= 12; z++) {
					level.setBlockAndUpdate(new BlockPos(x, 120, z), Blocks.SMOOTH_STONE.defaultBlockState());
					for (int y = 121; y <= 126; y++) {
						level.setBlockAndUpdate(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState());
					}
				}
			}

			// Raised bench at (2, 121, 4) for step-up cushion test
			level.setBlockAndUpdate(new BlockPos(2, 121, 4), Blocks.OAK_PLANKS.defaultBlockState());

			// Tight wall-corner + low-ceiling alcove for wall-clip protection test:
			// Cushion E sits at (2.5, 121.0, 8.5). Solid wall at x=1, z=8..9 (y=121..123) and ceiling at y=123!
			// Player stands at (0.5, 121.0, 8.5) on the OTHER side of a 1-block pillar at (1, 122, 8) ->
			// straight-line offset from standing eye (0.5, 122.62, 8.5) to seated eye (2.5, 122.27, 8.5)
			// passes straight through the solid stone block at (1, 122, 8)!
			level.setBlockAndUpdate(new BlockPos(1, 122, 8), Blocks.STONE.defaultBlockState());
			level.setBlockAndUpdate(new BlockPos(2, 123, 8), Blocks.SMOOTH_STONE_SLAB.defaultBlockState());

			// Rail for non-cushion Minecart control test at (8, 121, 0)
			level.setBlockAndUpdate(new BlockPos(8, 121, 0), Blocks.RAIL.defaultBlockState());
		});

		// Spawn real vanilla Cushion entities + Minecart control
		int[] entityIds = server.computeOnServer(srv -> {
			ServerLevel level = srv.overworld();
			Cushion openA = spawnCushion(level, 2.5, 121.0, 0.5, DyeColor.RED);
			Cushion swapB = spawnCushion(level, 3.5, 121.0, 0.5, DyeColor.BLUE);
			Cushion farC = spawnCushion(level, 5.5, 121.0, 0.5, DyeColor.GREEN);
			Cushion benchD = spawnCushion(level, 2.5, 122.0, 4.5, DyeColor.YELLOW);
			Cushion wallE = spawnCushion(level, 2.5, 121.0, 8.5, DyeColor.PURPLE);

			Minecart cart = EntityTypes.MINECART.create(level, EntitySpawnReason.COMMAND);
			assertTrue(cart != null, "Minecart creation failed");
			cart.setPos(8.5, 121.0625, 0.5);
			level.addFreshEntity(cart);

			return new int[]{openA.getId(), swapB.getId(), farC.getId(), benchD.getId(), wallE.getId(), cart.getId()};
		});

		int cushionA = entityIds[0];
		int cushionB = entityIds[1];
		int cushionC = entityIds[2];
		int cushionD = entityIds[3];
		int cushionE = entityIds[4];
		int minecartId = entityIds[5];

		context.waitTicks(5);
		clientWorld.waitForChunksRender();

		CushionAnimationConfig cfg = CussionAnimationClient.getConfig();
		CushionCameraController ctrl = CussionAnimationClient.getController();

		// === EXPERIMENT 1: Compare all 4 motion laws on open floor sit + stand + raised bench + rapid interruption ===
		for (TransitionStyle style : TransitionStyle.values()) {
			cfg.resetToDefaults();
			cfg.setStyle(style);
			cfg.setDurationSeconds(0.15);
			cfg.setCushionGiveBlocks(0.025);
			ctrl.setDeltaTimeSource(CushionCameraController.DeltaTimeSource.NANOS);

			// Open floor sit + stand
			teleportPlayer(server, context, clientWorld, 1.6, 121.0, 0.5);
			List<CushionTelemetryLogger.Sample> floorSamples = recordSitAndStand(
					context, server, clientWorld, cushionA, traceDir, "exp1-floor-" + style.serializedName(), 12);
			analyzeSitStandTrace("EXP1-FLOOR-" + style.serializedName(), floorSamples, true, true);

			// Raised bench sit (step UP +1.0 block onto benchD)
			teleportPlayer(server, context, clientWorld, 1.5, 121.0, 4.5);
			List<CushionTelemetryLogger.Sample> benchSamples = recordSitOnly(
					context, server, clientWorld, cushionD, traceDir, "exp1-bench-" + style.serializedName(), 12);
			double benchMinOffY = benchSamples.stream().mapToDouble(CushionTelemetryLogger.Sample::offsetY).min().orElse(0.0);
			double benchMaxOffY = benchSamples.stream().mapToDouble(CushionTelemetryLogger.Sample::offsetY).max().orElse(0.0);
			LOGGER.info("EXP1-BENCH [{}]: samples={} minOffY={} maxOffY={}",
					style.serializedName(), benchSamples.size(), fmt(benchMinOffY), fmt(benchMaxOffY));
			dismountPlayer(server, context, clientWorld);

			// Rapid mid-sit interruption (stand up 2 ticks after sitting)
			teleportPlayer(server, context, clientWorld, 1.6, 121.0, 0.5);
			List<CushionTelemetryLogger.Sample> rapidSamples = recordRapidInterrupt(
					context, server, clientWorld, cushionA, traceDir, "exp1-rapid-" + style.serializedName());
			verifyNoHugeJumpOnInterrupt("EXP1-RAPID-" + style.serializedName(), rapidSamples);
		}

		// === EXPERIMENT 2: Compare NANOS vs DELTA_TRACKER delta-time sources ===
		for (CushionCameraController.DeltaTimeSource dtSrc : CushionCameraController.DeltaTimeSource.values()) {
			cfg.resetToDefaults();
			cfg.setStyle(TransitionStyle.SOFT_CUSHION);
			cfg.setDurationSeconds(0.15);
			ctrl.setDeltaTimeSource(dtSrc);

			teleportPlayer(server, context, clientWorld, 1.6, 121.0, 0.5);
			List<CushionTelemetryLogger.Sample> dtSamples = recordSitAndStand(
					context, server, clientWorld, cushionA, traceDir, "exp2-dt-" + dtSrc.name().toLowerCase(Locale.ROOT), 12);
			double avgDt = dtSamples.stream().mapToDouble(CushionTelemetryLogger.Sample::dtMs).average().orElse(0.0);
			double maxDt = dtSamples.stream().mapToDouble(CushionTelemetryLogger.Sample::dtMs).max().orElse(0.0);
			long activeFrames = dtSamples.stream().filter(s -> s.offsetLen() > 1e-4).count();
			LOGGER.info("EXP2-DT [{}]: totalFrames={} activeFrames={} avgDtMs={} maxDtMs={}",
					dtSrc.name(), dtSamples.size(), activeFrames, fmt(avgDt), fmt(maxDt));
		}

		// === EXPERIMENT 3: Wall-clip protection & horizontal reach clamp ===
		cfg.resetToDefaults();
		cfg.setStyle(TransitionStyle.SOFT_CUSHION);
		cfg.setDurationSeconds(0.16);
		ctrl.setDeltaTimeSource(CushionCameraController.DeltaTimeSource.NANOS);

		// 3a. Wall-clip protection (always on) on Cushion E behind stone block (1, 122, 8)
		cfg.setMaxHorizontalOffset(3.0);
		teleportPlayer(server, context, clientWorld, 0.5, 121.0, 8.5);
		List<CushionTelemetryLogger.Sample> clipSamples = recordSitOnly(
				context, server, clientWorld, cushionE, traceDir, "exp3-wallclip", 12);
		long clippedCount = clipSamples.stream().filter(CushionTelemetryLogger.Sample::clipped).count();
		LOGGER.info("EXP3-WALLCLIP: totalFrames={} clippedFrames={}", clipSamples.size(), clippedCount);
		assertTrue(clippedCount > 0 && clippedCount <= 2,
				"Wall-clip should clamp immediately on trigger without stalling against the wall, got clippedFrames=" + clippedCount);

		// Verify ZERO frames put Camera.position inside a solid block collider!
		context.runOnClient(mc -> {
			for (CushionTelemetryLogger.Sample s : clipSamples) {
				if (s.offsetLen() > 1e-4) {
					Vec3 anchor = new Vec3(s.anchorX(), s.anchorY(), s.anchorZ());
					Vec3 visual = new Vec3(s.visualX(), s.visualY(), s.visualZ());
					BlockHitResult check = mc.level.clip(new ClipContext(
							anchor, visual, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, mc.player));
					assertTrue(check.getType() == HitResult.Type.MISS,
							"Clipped camera position must never enter solid geometry at frame " + s.frame());
				}
			}
		});
		dismountPlayer(server, context, clientWorld);

		// 3b. Max-reach horizontal clamp (3.8 blocks -> clamped to 1.5 blocks)
		cfg.setMaxHorizontalOffset(1.5);
		teleportPlayer(server, context, clientWorld, 1.7, 121.0, 0.5);
		List<CushionTelemetryLogger.Sample> clampSamples = recordSitOnly(
				context, server, clientWorld, cushionC, traceDir, "exp3-reach-clamp", 12);
		double maxHorizObserved = clampSamples.stream()
				.mapToDouble(s -> Math.hypot(s.offsetX(), s.offsetZ()))
				.max()
				.orElse(0.0);
		LOGGER.info("EXP3-CLAMP (limit=1.5): maxHorizObserved={}", fmt(maxHorizObserved));
		assertTrue(maxHorizObserved <= 1.5005 && maxHorizObserved >= 1.45,
				"Max-reach horizontal offset must clamp cleanly to 1.5 blocks, got " + maxHorizObserved);
		dismountPlayer(server, context, clientWorld);

		// === EXPERIMENT 4: Cushion-to-cushion swap, F5 third-person, and Minecart control ===
		// 4a. Cushion A -> Cushion B swap
		cfg.resetToDefaults();
		teleportPlayer(server, context, clientWorld, 1.6, 121.0, 0.5);
		mountEntity(server, context, clientWorld, cushionA);
		context.waitTicks(8);
		context.runOnClient(mc -> ctrl.getTelemetry().start(Util.getNanos()));
		mountEntity(server, context, clientWorld, cushionB);
		waitRealTimeTicks(context, 10);
		List<CushionTelemetryLogger.Sample> swapSamples = stopTrace(context, traceDir, "exp4-cushion-swap");
		boolean sawSwap = swapSamples.stream().anyMatch(s -> "swap_cushion".equals(s.event()));
		LOGGER.info("EXP4-SWAP: sawSwap={} frames={}", sawSwap, swapSamples.size());
		assertTrue(sawSwap, "Cushion-to-cushion swap must fire swap_cushion transition");
		dismountPlayer(server, context, clientWorld);

		// 4b. Third-person (F5) sit & stand
		context.runOnClient(mc -> mc.options.setCameraType(CameraType.THIRD_PERSON_BACK));
		teleportPlayer(server, context, clientWorld, 1.6, 121.0, 0.5);
		List<CushionTelemetryLogger.Sample> f5Samples = recordSitAndStand(
				context, server, clientWorld, cushionA, traceDir, "exp4-f5-third-person", 12);
		analyzeSitStandTrace("EXP4-F5", f5Samples, true, true);
		context.runOnClient(mc -> mc.options.setCameraType(CameraType.FIRST_PERSON));

		// 4c. Non-cushion vehicle control (Minecart must trigger ZERO offset)
		teleportPlayer(server, context, clientWorld, 7.5, 121.0, 0.5);
		context.runOnClient(mc -> ctrl.getTelemetry().start(Util.getNanos()));
		mountEntity(server, context, clientWorld, minecartId);
		waitRealTimeTicks(context, 8);
		dismountPlayer(server, context, clientWorld);
		waitRealTimeTicks(context, 8);
		List<CushionTelemetryLogger.Sample> cartSamples = stopTrace(context, traceDir, "exp4-minecart-control");
		double maxCartOffset = cartSamples.stream().mapToDouble(CushionTelemetryLogger.Sample::offsetLen).max().orElse(0.0);
		LOGGER.info("EXP4-MINECART: frames={} maxOffset={}", cartSamples.size(), fmt(maxCartOffset));
		assertTrue(maxCartOffset == 0.0, "Minecart mount/dismount must produce 0.0 offset, got " + maxCartOffset);

		// Restore defaults before finishing
		cfg.resetToDefaults();
		cfg.save();
		LOGGER.info("ALL LIVE CLIENT EXPERIMENTS PASSED");
	}

	private static Cushion spawnCushion(ServerLevel level, double x, double y, double z, DyeColor color) {
		Cushion cushion = EntityTypes.CUSHION.create(level, EntitySpawnReason.COMMAND);
		assertTrue(cushion != null, "Cushion creation failed");
		cushion.setPos(x, y, z);
		cushion.setColor(color);
		level.addFreshEntity(cushion);
		return cushion;
	}

	private static void teleportPlayer(
			net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext server,
			ClientGameTestContext context,
			net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection clientWorld,
			double x, double y, double z
	) {
		server.runOnServer(srv -> {
			ServerPlayer player = srv.getPlayerList().getPlayers().getFirst();
			if (player.isPassenger()) {
				player.stopRiding();
			}
			player.teleportTo(x, y, z);
		});
		clientWorld.waitForClientboundPackets();
		context.waitTicks(4);
		context.runOnClient(mc -> CussionAnimationClient.getController().reset());
		context.waitTicks(2);
	}

	private static void mountEntity(
			net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext server,
			ClientGameTestContext context,
			net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection clientWorld,
			int entityId
	) {
		server.runOnServer(srv -> {
			ServerPlayer player = srv.getPlayerList().getPlayers().getFirst();
			var target = srv.overworld().getEntity(entityId);
			assertTrue(target != null, "Target entity " + entityId + " missing");
			if (target instanceof Cushion cushion) {
				cushion.interact(player, InteractionHand.MAIN_HAND, Vec3.ZERO);
			} else {
				player.startRiding(target, true, true);
			}
		});
		clientWorld.waitForClientboundPackets();
	}

	private static void dismountPlayer(
			net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext server,
			ClientGameTestContext context,
			net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection clientWorld
	) {
		server.runOnServer(srv -> {
			ServerPlayer player = srv.getPlayerList().getPlayers().getFirst();
			player.stopRiding();
		});
		clientWorld.waitForClientboundPackets();
		context.waitTicks(4);
	}

	private static List<CushionTelemetryLogger.Sample> recordSitOnly(
			ClientGameTestContext context,
			net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext server,
			net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection clientWorld,
			int cushionId,
			Path traceDir,
			String name,
			int ticks
	) {
		context.runOnClient(mc -> CussionAnimationClient.getController().getTelemetry().start(Util.getNanos()));
		context.waitTicks(2);
		mountEntity(server, context, clientWorld, cushionId);
		waitRealTimeTicks(context, ticks);
		return stopTrace(context, traceDir, name);
	}

	private static List<CushionTelemetryLogger.Sample> recordSitAndStand(
			ClientGameTestContext context,
			net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext server,
			net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection clientWorld,
			int cushionId,
			Path traceDir,
			String name,
			int settleTicks
	) {
		context.runOnClient(mc -> CussionAnimationClient.getController().getTelemetry().start(Util.getNanos()));
		context.waitTicks(2);
		mountEntity(server, context, clientWorld, cushionId);
		waitRealTimeTicks(context, settleTicks);
		server.runOnServer(srv -> srv.getPlayerList().getPlayers().getFirst().stopRiding());
		clientWorld.waitForClientboundPackets();
		waitRealTimeTicks(context, settleTicks);
		return stopTrace(context, traceDir, name);
	}

	private static List<CushionTelemetryLogger.Sample> recordRapidInterrupt(
			ClientGameTestContext context,
			net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext server,
			net.fabricmc.fabric.api.client.gametest.v1.context.TestServerConnection clientWorld,
			int cushionId,
			Path traceDir,
			String name
	) {
		context.runOnClient(mc -> CussionAnimationClient.getController().getTelemetry().start(Util.getNanos()));
		context.waitTicks(2);
		mountEntity(server, context, clientWorld, cushionId);
		waitRealTimeTicks(context, 2); // interrupt mid-flight!
		server.runOnServer(srv -> srv.getPlayerList().getPlayers().getFirst().stopRiding());
		clientWorld.waitForClientboundPackets();
		waitRealTimeTicks(context, 12);
		return stopTrace(context, traceDir, name);
	}

	/**
	 * Pace ticks near real-time (~25-40ms per tick) so wall-clock NANOS transitions capture smooth multi-frame curves
	 * even inside a fast unthrottled client gametest runner.
	 */
	private static void waitRealTimeTicks(ClientGameTestContext context, int ticks) {
		for (int i = 0; i < ticks; i++) {
			context.waitTick();
			try {
				Thread.sleep(30L);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				break;
			}
		}
	}

	private static List<CushionTelemetryLogger.Sample> stopTrace(ClientGameTestContext context, Path traceDir, String name) {
		return context.computeOnClient(mc -> {
			CushionTelemetryLogger logger = CussionAnimationClient.getController().getTelemetry();
			List<CushionTelemetryLogger.Sample> snapshot = logger.stopAndGetSamples();
			// Re-write CSV for offline inspection
			logger.start(Util.getNanos());
			// Instead of re-recording, write snapshot directly
			writeCsv(traceDir.resolve(name + ".csv"), snapshot);
			logger.stopAndGetSamples();
			return snapshot;
		});
	}

	private static void writeCsv(Path path, List<CushionTelemetryLogger.Sample> samples) {
		try {
			java.nio.file.Files.createDirectories(path.getParent());
			try (var w = java.nio.file.Files.newBufferedWriter(path, java.nio.charset.StandardCharsets.UTF_8)) {
				w.write("frame,elapsed_ms,dt_ms,event,style,dt_source,camera_type,vehicle,"
						+ "anchor_x,anchor_y,anchor_z,visual_x,visual_y,visual_z,"
						+ "offset_x,offset_y,offset_z,offset_len,clipped");
				w.newLine();
				for (var s : samples) {
					w.write(s.toCsvLine());
					w.newLine();
				}
			}
		} catch (Exception e) {
			LOGGER.warn("Failed writing CSV {}: {}", path, e.getMessage());
		}
	}

	private static void analyzeSitStandTrace(
			String label,
			List<CushionTelemetryLogger.Sample> samples,
			boolean expectSit,
			boolean expectStand
	) {
		int sitIdx = -1;
		int standIdx = -1;
		for (int i = 0; i < samples.size(); i++) {
			String ev = samples.get(i).event();
			if (sitIdx < 0 && "sit_down".equals(ev)) {
				sitIdx = i;
			}
			if (standIdx < 0 && ("stand_up".equals(ev) || "stand_up_deferred".equals(ev))) {
				standIdx = i;
			}
		}
		if (expectSit) {
			assertTrue(sitIdx > 0, label + ": expected sit_down event in trace");
			var before = samples.get(sitIdx - 1);
			var atSit = samples.get(sitIdx);
			double frame0Pop = dist(before.visualX(), before.visualY(), before.visualZ(),
					atSit.visualX(), atSit.visualY(), atSit.visualZ());
			LOGGER.info("{} SIT: frame={} anchorJump={} frame0Pop={} initOff={}",
					label, atSit.frame(),
					fmt(dist(before.anchorX(), before.anchorY(), before.anchorZ(), atSit.anchorX(), atSit.anchorY(), atSit.anchorZ())),
					fmt(frame0Pop), fmt(atSit.offsetLen()));
			assertTrue(frame0Pop < 0.02, label + ": frame-0 sit pop too large: " + frame0Pop);
		}
		if (expectStand) {
			assertTrue(standIdx > 0, label + ": expected stand_up event in trace");
			var before = samples.get(standIdx - 1);
			var atStand = samples.get(standIdx);
			double frame0Pop = dist(before.visualX(), before.visualY(), before.visualZ(),
					atStand.visualX(), atStand.visualY(), atStand.visualZ());
			LOGGER.info("{} STAND: frame={} anchorJump={} frame0Pop={} initOff={}",
					label, atStand.frame(),
					fmt(dist(before.anchorX(), before.anchorY(), before.anchorZ(), atStand.anchorX(), atStand.anchorY(), atStand.anchorZ())),
					fmt(frame0Pop), fmt(atStand.offsetLen()));
			assertTrue(frame0Pop < 0.02, label + ": frame-0 stand pop too large: " + frame0Pop);
		}
		// Final frame must be settled back to exact 0.0
		var last = samples.getLast();
		assertTrue(last.offsetLen() == 0.0, label + ": final frame must be settled to 0.0, got " + last.offsetLen());
	}

	private static void verifyNoHugeJumpOnInterrupt(String label, List<CushionTelemetryLogger.Sample> samples) {
		double maxStep = 0.0;
		for (int i = 1; i < samples.size(); i++) {
			var a = samples.get(i - 1);
			var b = samples.get(i);
			double step = dist(a.visualX(), a.visualY(), a.visualZ(), b.visualX(), b.visualY(), b.visualZ());
			maxStep = Math.max(maxStep, step);
		}
		LOGGER.info("{}: frames={} maxSingleFrameVisualStep={}", label, samples.size(), fmt(maxStep));
		// With 0.15s animation and ~30ms pacing, single-frame step stays far below raw ~0.95 block teleport!
		assertTrue(maxStep < 0.65, label + ": rapid interrupt had teleport-sized visual pop: " + maxStep);
	}

	private static double dist(double x1, double y1, double z1, double x2, double y2, double z2) {
		double dx = x1 - x2;
		double dy = y1 - y2;
		double dz = z1 - z2;
		return Math.sqrt(dx * dx + dy * dy + dz * dz);
	}

	private static String fmt(double v) {
		return String.format(Locale.ROOT, "%.4f", v);
	}

	private static void assertTrue(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}
}
