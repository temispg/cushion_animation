package com.anicus.client;

import com.anicus.client.camera.CushionCameraController;
import com.anicus.client.config.CushionAnimationConfig;
import com.anicus.client.dev.CushionDevCommand;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

public final class CussionAnimationClient implements ClientModInitializer {
	public static final String MOD_ID = "cussion-animation";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private static CushionAnimationConfig config;
	private static CushionCameraController controller;

	@Override
	public void onInitializeClient() {
		Path configPath = FabricLoader.getInstance().getConfigDir().resolve(CushionAnimationConfig.FILE_NAME);
		config = CushionAnimationConfig.load(configPath);
		controller = new CushionCameraController(config);

		if (FabricLoader.getInstance().isDevelopmentEnvironment()) {
			CushionDevCommand.register();
		}

		LOGGER.info("Cushion Animation initialized (style={}, duration={}s, give={}cm)",
				config.getStyle().serializedName(),
				config.getDurationSeconds(),
				String.format(java.util.Locale.ROOT, "%.1f", config.getCushionGiveBlocks() * 100.0));
	}

	public static CushionAnimationConfig getConfig() {
		if (config == null) {
			config = new CushionAnimationConfig();
		}
		return config;
	}

	public static CushionCameraController getController() {
		if (controller == null) {
			controller = new CushionCameraController(getConfig());
		}
		return controller;
	}
}
