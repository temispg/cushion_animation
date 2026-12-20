package com.anicus.client.camera;

import com.anicus.client.motion.TransitionStyle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Lightweight per-frame camera telemetry logger used during development prototyping and automated tests.
 * Zero allocations occur when tracing is disabled.
 */
public final class CushionTelemetryLogger {
	private static final Logger LOGGER = LoggerFactory.getLogger("cussion-animation");
	private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

	public record Sample(
			int frame,
			double elapsedMs,
			double dtMs,
			String event,
			String style,
			String dtSource,
			String cameraType,
			String vehicle,
			double anchorX,
			double anchorY,
			double anchorZ,
			double visualX,
			double visualY,
			double visualZ,
			double offsetX,
			double offsetY,
			double offsetZ,
			double offsetLen,
			boolean clipped
	) {
		public String toCsvLine() {
			return String.format(Locale.ROOT,
					"%d,%.3f,%.3f,%s,%s,%s,%s,%s,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%.5f,%b",
					frame, elapsedMs, dtMs, event, style, dtSource, cameraType, vehicle,
					anchorX, anchorY, anchorZ, visualX, visualY, visualZ,
					offsetX, offsetY, offsetZ, offsetLen, clipped);
		}
	}

	private boolean recording;
	private long startNanos;
	private int frameCounter;
	private final List<Sample> samples = new ArrayList<>();

	public boolean isRecording() {
		return recording;
	}

	public void start(long nowNanos) {
		samples.clear();
		frameCounter = 0;
		startNanos = nowNanos;
		recording = true;
	}

	public void record(
			long nowNanos,
			double dtSeconds,
			String event,
			TransitionStyle style,
			String dtSource,
			String cameraType,
			String vehicle,
			double anchorX,
			double anchorY,
			double anchorZ,
			double visualX,
			double visualY,
			double visualZ,
			double offsetX,
			double offsetY,
			double offsetZ,
			boolean clipped
	) {
		if (!recording) {
			return;
		}
		double elapsedMs = (nowNanos - startNanos) * 1.0e-6;
		double offsetLen = Math.sqrt(offsetX * offsetX + offsetY * offsetY + offsetZ * offsetZ);
		samples.add(new Sample(
				++frameCounter,
				elapsedMs,
				dtSeconds * 1000.0,
				event,
				style.serializedName(),
				dtSource,
				cameraType,
				vehicle,
				anchorX, anchorY, anchorZ,
				visualX, visualY, visualZ,
				offsetX, offsetY, offsetZ,
				offsetLen,
				clipped
		));
	}

	public List<Sample> stopAndGetSamples() {
		recording = false;
		return List.copyOf(samples);
	}

	public Path stopAndWriteCsv(Path directory, String prefix) {
		List<Sample> snapshot = stopAndGetSamples();
		try {
			Files.createDirectories(directory);
			String safePrefix = (prefix == null || prefix.isBlank()) ? "cushion-telemetry" : prefix;
			Path file = directory.resolve(safePrefix + "-" + FILE_TIME.format(LocalDateTime.now()) + ".csv");
			try (BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
				writer.write("frame,elapsed_ms,dt_ms,event,style,dt_source,camera_type,vehicle,"
						+ "anchor_x,anchor_y,anchor_z,visual_x,visual_y,visual_z,"
						+ "offset_x,offset_y,offset_z,offset_len,clipped");
				writer.newLine();
				for (Sample sample : snapshot) {
					writer.write(sample.toCsvLine());
					writer.newLine();
				}
			}
			return file;
		} catch (IOException e) {
			LOGGER.warn("Failed to write telemetry CSV: {}", e.getMessage());
			return null;
		}
	}

	public int sampleCount() {
		return samples.size();
	}
}
