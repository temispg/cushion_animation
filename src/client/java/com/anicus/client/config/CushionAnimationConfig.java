package com.anicus.client.config;

import com.anicus.client.motion.TransitionParams;
import com.anicus.client.motion.TransitionStyle;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Client configuration for Cushion Animation, persisted as JSON in {@code config/cussion-animation.json}.
 */
public final class CushionAnimationConfig {
	private static final Logger LOGGER = LoggerFactory.getLogger("cussion-animation");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	public static final String FILE_NAME = "cussion-animation.json";

	private boolean enabled = true;
	private boolean animateSit = true;
	private boolean animateStandUp = true;
	private String style = TransitionStyle.SOFT_CUSHION.serializedName();
	private double durationSeconds = TransitionParams.DEFAULT_DURATION_SECONDS;
	private double cushionGiveBlocks = TransitionParams.DEFAULT_CUSHION_GIVE_BLOCKS;
	private double maxHorizontalOffset = TransitionParams.DEFAULT_MAX_HORIZONTAL_OFFSET;

	private transient Path backingPath;

	public CushionAnimationConfig() {
	}

	public static CushionAnimationConfig load(Path path) {
		CushionAnimationConfig config = new CushionAnimationConfig();
		if (Files.isRegularFile(path)) {
			try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
				CushionAnimationConfig parsed = GSON.fromJson(reader, CushionAnimationConfig.class);
				if (parsed != null) {
					config = parsed;
				}
			} catch (IOException | JsonParseException e) {
				LOGGER.warn("Failed to read {}; using defaults: {}", path, e.getMessage());
			}
		}
		config.backingPath = path;
		config.sanitize();
		if (!Files.exists(path)) {
			config.save();
		}
		return config;
	}

	public void save() {
		sanitize();
		if (backingPath == null) {
			return;
		}
		try {
			Path parent = backingPath.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			try (Writer writer = Files.newBufferedWriter(backingPath, StandardCharsets.UTF_8)) {
				GSON.toJson(this, writer);
			}
		} catch (IOException e) {
			LOGGER.warn("Failed to save {}: {}", backingPath, e.getMessage());
		}
	}

	public void sanitize() {
		TransitionStyle resolved = TransitionStyle.fromSerializedName(style);
		style = resolved.serializedName();
		durationSeconds = clamp(durationSeconds,
				TransitionParams.MIN_DURATION_SECONDS,
				TransitionParams.MAX_DURATION_SECONDS,
				TransitionParams.DEFAULT_DURATION_SECONDS);
		cushionGiveBlocks = clamp(cushionGiveBlocks,
				TransitionParams.MIN_CUSHION_GIVE_BLOCKS,
				TransitionParams.MAX_CUSHION_GIVE_BLOCKS,
				TransitionParams.DEFAULT_CUSHION_GIVE_BLOCKS);
		maxHorizontalOffset = clamp(maxHorizontalOffset,
				TransitionParams.MIN_HORIZONTAL_CLAMP,
				TransitionParams.MAX_HORIZONTAL_CLAMP,
				TransitionParams.DEFAULT_MAX_HORIZONTAL_OFFSET);
	}

	public void resetToDefaults() {
		this.enabled = true;
		this.animateSit = true;
		this.animateStandUp = true;
		this.style = TransitionStyle.SOFT_CUSHION.serializedName();
		this.durationSeconds = TransitionParams.DEFAULT_DURATION_SECONDS;
		this.cushionGiveBlocks = TransitionParams.DEFAULT_CUSHION_GIVE_BLOCKS;
		this.maxHorizontalOffset = TransitionParams.DEFAULT_MAX_HORIZONTAL_OFFSET;
	}

	public TransitionParams toTransitionParams() {
		return new TransitionParams(
				getStyle(),
				durationSeconds,
				cushionGiveBlocks,
				maxHorizontalOffset,
				TransitionParams.DEFAULT_MAX_VERTICAL_OFFSET,
				TransitionParams.DEFAULT_TELEPORT_CANCEL_DISTANCE
		);
	}

	public boolean isEnabled() {
		return enabled;
	}

	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
	}

	public boolean isAnimateSit() {
		return animateSit;
	}

	public void setAnimateSit(boolean animateSit) {
		this.animateSit = animateSit;
	}

	public boolean isAnimateStandUp() {
		return animateStandUp;
	}

	public void setAnimateStandUp(boolean animateStandUp) {
		this.animateStandUp = animateStandUp;
	}

	public TransitionStyle getStyle() {
		return TransitionStyle.fromSerializedName(style);
	}

	public void setStyle(TransitionStyle style) {
		this.style = (style == null ? TransitionStyle.SOFT_CUSHION : style).serializedName();
	}

	public double getDurationSeconds() {
		return durationSeconds;
	}

	public void setDurationSeconds(double durationSeconds) {
		this.durationSeconds = clamp(durationSeconds,
				TransitionParams.MIN_DURATION_SECONDS,
				TransitionParams.MAX_DURATION_SECONDS,
				TransitionParams.DEFAULT_DURATION_SECONDS);
	}

	public double getCushionGiveBlocks() {
		return cushionGiveBlocks;
	}

	public void setCushionGiveBlocks(double cushionGiveBlocks) {
		this.cushionGiveBlocks = clamp(cushionGiveBlocks,
				TransitionParams.MIN_CUSHION_GIVE_BLOCKS,
				TransitionParams.MAX_CUSHION_GIVE_BLOCKS,
				TransitionParams.DEFAULT_CUSHION_GIVE_BLOCKS);
	}

	public double getMaxHorizontalOffset() {
		return maxHorizontalOffset;
	}

	public void setMaxHorizontalOffset(double maxHorizontalOffset) {
		this.maxHorizontalOffset = clamp(maxHorizontalOffset,
				TransitionParams.MIN_HORIZONTAL_CLAMP,
				TransitionParams.MAX_HORIZONTAL_CLAMP,
				TransitionParams.DEFAULT_MAX_HORIZONTAL_OFFSET);
	}

	private static double clamp(double value, double min, double max, double fallback) {
		if (!Double.isFinite(value)) {
			return fallback;
		}
		return Math.max(min, Math.min(max, value));
	}
}
