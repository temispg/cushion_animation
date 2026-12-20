package com.anicus.client.config;

import com.anicus.client.motion.TransitionParams;
import com.anicus.client.motion.TransitionStyle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class CushionAnimationConfigTest {
	@Test
	void roundTripPersistenceAndClamping(@TempDir Path tempDir) throws Exception {
		Path file = tempDir.resolve(CushionAnimationConfig.FILE_NAME);
		CushionAnimationConfig config = CushionAnimationConfig.load(file);
		assertTrue(Files.exists(file), "Default config should be created on first load");
		assertTrue(config.isEnabled());
		assertTrue(config.isAnimateSit());
		assertTrue(config.isAnimateStandUp());
		assertEquals(TransitionStyle.SOFT_CUSHION, config.getStyle());

		config.setStyle(TransitionStyle.NEUTRAL_SPRING);
		config.setDurationSeconds(0.18);
		config.setCushionGiveBlocks(0.035);
		config.setMaxHorizontalOffset(2.2);
		config.setAnimateStandUp(false);
		config.save();

		CushionAnimationConfig reloaded = CushionAnimationConfig.load(file);
		assertEquals(TransitionStyle.NEUTRAL_SPRING, reloaded.getStyle());
		assertEquals(0.18, reloaded.getDurationSeconds(), 1e-6);
		assertEquals(0.035, reloaded.getCushionGiveBlocks(), 1e-6);
		assertEquals(2.2, reloaded.getMaxHorizontalOffset(), 1e-6);
		assertFalse(reloaded.isAnimateStandUp());

		// Corrupt/out-of-range JSON values must sanitize cleanly instead of crashing
		Files.writeString(file, """
				{
				  "enabled": true,
				  "style": "underdamped_y",
				  "durationSeconds": 99.0,
				  "cushionGiveBlocks": -5.0,
				  "maxHorizontalOffset": 0.01
				}
				""", StandardCharsets.UTF_8);
		CushionAnimationConfig sanitized = CushionAnimationConfig.load(file);
		assertEquals(TransitionStyle.SOFT_CUSHION, sanitized.getStyle());
		assertEquals(TransitionParams.MAX_DURATION_SECONDS, sanitized.getDurationSeconds(), 1e-6);
		assertEquals(TransitionParams.MIN_CUSHION_GIVE_BLOCKS, sanitized.getCushionGiveBlocks(), 1e-6);
		assertEquals(TransitionParams.MIN_HORIZONTAL_CLAMP, sanitized.getMaxHorizontalOffset(), 1e-6);
	}
}
