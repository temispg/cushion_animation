package com.anicus.client.dev;

import com.anicus.client.CussionAnimationClient;
import com.anicus.client.camera.CushionCameraController;
import com.anicus.client.config.CushionAnimationConfig;
import com.anicus.client.motion.TransitionParams;
import com.anicus.client.motion.TransitionStyle;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import java.nio.file.Path;
import java.util.Locale;

/**
 * Dev-environment-only client command {@code /cushionanim} for side-by-side prototyping and CSV telemetry capture.
 */
public final class CushionDevCommand {
	private CushionDevCommand() {
	}

	public static void register() {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
				dispatcher.register(ClientCommands.literal("cushionanim")
						.then(ClientCommands.literal("status").executes(ctx -> {
							CushionAnimationConfig cfg = CussionAnimationClient.getConfig();
							CushionCameraController ctrl = CussionAnimationClient.getController();
							ctx.getSource().sendFeedback(Component.literal(String.format(Locale.ROOT,
									"[CushionAnim] enabled=%b sit=%b stand=%b style=%s dur=%.2fs give=%.3fb clamp=%.1fb | %s",
									cfg.isEnabled(), cfg.isAnimateSit(), cfg.isAnimateStandUp(),
									cfg.getStyle().serializedName(), cfg.getDurationSeconds(),
									cfg.getCushionGiveBlocks(), cfg.getMaxHorizontalOffset(),
									ctrl.getLastTransitionSummary())));
							return 1;
						}))
						.then(ClientCommands.literal("style")
								.then(ClientCommands.argument("name", StringArgumentType.word()).executes(ctx -> {
									String name = StringArgumentType.getString(ctx, "name");
									TransitionStyle style = TransitionStyle.fromSerializedName(name);
									CussionAnimationClient.getConfig().setStyle(style);
									ctx.getSource().sendFeedback(Component.literal(
											"[CushionAnim] style -> " + style.serializedName()));
									return 1;
								})))
						.then(ClientCommands.literal("duration")
								.then(ClientCommands.argument("seconds",
										DoubleArgumentType.doubleArg(TransitionParams.MIN_DURATION_SECONDS, TransitionParams.MAX_DURATION_SECONDS))
										.executes(ctx -> {
											double seconds = DoubleArgumentType.getDouble(ctx, "seconds");
											CussionAnimationClient.getConfig().setDurationSeconds(seconds);
											ctx.getSource().sendFeedback(Component.literal(String.format(Locale.ROOT,
													"[CushionAnim] duration -> %.2fs", seconds)));
											return 1;
										})))
						.then(ClientCommands.literal("give")
								.then(ClientCommands.argument("blocks",
										DoubleArgumentType.doubleArg(TransitionParams.MIN_CUSHION_GIVE_BLOCKS, TransitionParams.MAX_CUSHION_GIVE_BLOCKS))
										.executes(ctx -> {
											double blocks = DoubleArgumentType.getDouble(ctx, "blocks");
											CussionAnimationClient.getConfig().setCushionGiveBlocks(blocks);
											ctx.getSource().sendFeedback(Component.literal(String.format(Locale.ROOT,
													"[CushionAnim] give -> %.3f blocks (%.1f cm)", blocks, blocks * 100.0)));
											return 1;
										})))
						.then(ClientCommands.literal("clamp")
								.then(ClientCommands.argument("blocks",
										DoubleArgumentType.doubleArg(TransitionParams.MIN_HORIZONTAL_CLAMP, TransitionParams.MAX_HORIZONTAL_CLAMP))
										.executes(ctx -> {
											double blocks = DoubleArgumentType.getDouble(ctx, "blocks");
											CussionAnimationClient.getConfig().setMaxHorizontalOffset(blocks);
											ctx.getSource().sendFeedback(Component.literal(String.format(Locale.ROOT,
													"[CushionAnim] maxHorizontalOffset -> %.2f blocks", blocks)));
											return 1;
										})))
						.then(ClientCommands.literal("dt")
								.then(ClientCommands.argument("source", StringArgumentType.word()).executes(ctx -> {
									String src = StringArgumentType.getString(ctx, "source").toUpperCase(Locale.ROOT);
									CushionCameraController.DeltaTimeSource parsed =
											src.startsWith("D")
													? CushionCameraController.DeltaTimeSource.DELTA_TRACKER
													: CushionCameraController.DeltaTimeSource.NANOS;
									CussionAnimationClient.getController().setDeltaTimeSource(parsed);
									ctx.getSource().sendFeedback(Component.literal(
											"[CushionAnim] dtSource -> " + parsed.name()));
									return 1;
								})))
						.then(ClientCommands.literal("trace")
								.then(ClientCommands.literal("start").executes(ctx -> {
									CussionAnimationClient.getController().getTelemetry().start(Util.getNanos());
									ctx.getSource().sendFeedback(Component.literal(
											"[CushionAnim] telemetry recording started"));
									return 1;
								}))
								.then(ClientCommands.literal("stop").executes(ctx -> {
									Path dir = FabricLoader.getInstance().getGameDir().resolve("cushion-telemetry");
									Path written = CussionAnimationClient.getController().getTelemetry()
											.stopAndWriteCsv(dir, "manual");
									ctx.getSource().sendFeedback(Component.literal(
											written == null
													? "[CushionAnim] failed to save telemetry CSV"
													: "[CushionAnim] saved telemetry -> " + written.toAbsolutePath()));
									return 1;
								})))
				)
		);
	}
}
