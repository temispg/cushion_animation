package com.anicus.client.gui;

import com.anicus.client.CussionAnimationClient;
import com.anicus.client.config.CushionAnimationConfig;
import com.anicus.client.motion.TransitionParams;
import com.anicus.client.motion.TransitionStyle;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;

/**
 * Vanilla-styled configuration screen opened from Mod Menu.
 */
public final class CushionConfigScreen extends OptionsSubScreen {
	private static final List<TransitionStyle> USER_STYLES = List.of(
			TransitionStyle.SOFT_CUSHION,
			TransitionStyle.NEUTRAL_SPRING,
			TransitionStyle.EASE_OUT
	);

	private final CushionAnimationConfig config;
	private AbstractSliderButton cushionGiveSlider;

	public CushionConfigScreen(Screen parent) {
		super(parent, Minecraft.getInstance().options, Component.translatable("cussion-animation.config.title"));
		this.config = CussionAnimationClient.getConfig();
	}

	@Override
	protected void addOptions() {
		if (this.list == null) {
			return;
		}

		// --- General toggles ---
		this.list.addHeader(Component.translatable("cussion-animation.config.section.general"));

		CycleButton<Boolean> enabledButton = CycleButton.onOffBuilder(config.isEnabled())
				.withTooltip(value -> Tooltip.create(Component.translatable("cussion-animation.config.enabled.tooltip")))
				.create(
						Component.translatable("cussion-animation.config.enabled"),
						(button, value) -> config.setEnabled(value)
				);

		this.list.addBig(enabledButton);

		CycleButton<Boolean> sitButton = CycleButton.onOffBuilder(config.isAnimateSit())
				.withTooltip(value -> Tooltip.create(Component.translatable("cussion-animation.config.animate_sit.tooltip")))
				.create(
						Component.translatable("cussion-animation.config.animate_sit"),
						(button, value) -> config.setAnimateSit(value)
				);

		CycleButton<Boolean> standButton = CycleButton.onOffBuilder(config.isAnimateStandUp())
				.withTooltip(value -> Tooltip.create(Component.translatable("cussion-animation.config.animate_stand_up.tooltip")))
				.create(
						Component.translatable("cussion-animation.config.animate_stand_up"),
						(button, value) -> config.setAnimateStandUp(value)
				);

		this.list.addSmall(sitButton, standButton);

		// --- Motion feel & timing ---
		this.list.addHeader(Component.translatable("cussion-animation.config.section.motion"));

		TransitionStyle initialStyle = config.getStyle();

		CycleButton<TransitionStyle> styleButton = CycleButton.<TransitionStyle>builder(
						CushionConfigScreen::styleLabel,
						() -> initialStyle
				)
				.withValues(USER_STYLES)
				.withTooltip(style -> Tooltip.create(styleTooltip(style)))
				.create(
						Component.translatable("cussion-animation.config.style"),
						(button, value) -> {
							config.setStyle(value);
							refreshGiveSliderState();
						}
				);
		this.list.addBig(styleButton);

		AbstractSliderButton durationSlider = new ConfigSlider(
				TransitionParams.MIN_DURATION_SECONDS,
				TransitionParams.MAX_DURATION_SECONDS,
				0.01,
				config.getDurationSeconds(),
				value -> Component.translatable(
						"cussion-animation.config.duration",
						String.format(Locale.ROOT, "%.2f", value)
				),
				config::setDurationSeconds
		);
		durationSlider.setTooltip(Tooltip.create(Component.translatable("cussion-animation.config.duration.tooltip")));
		this.list.addBig(durationSlider);

		this.cushionGiveSlider = new ConfigSlider(
				TransitionParams.MIN_CUSHION_GIVE_BLOCKS,
				TransitionParams.MAX_CUSHION_GIVE_BLOCKS,
				0.005,
				config.getCushionGiveBlocks(),
				value -> Component.translatable(
						"cussion-animation.config.cushion_give",
						String.format(Locale.ROOT, "%.1f", value * 100.0)
				),
				config::setCushionGiveBlocks
		);
		this.cushionGiveSlider.setTooltip(Tooltip.create(Component.translatable("cussion-animation.config.cushion_give.tooltip")));
		refreshGiveSliderState();
		this.list.addBig(this.cushionGiveSlider);

		AbstractSliderButton maxReachSlider = new ConfigSlider(
				TransitionParams.MIN_HORIZONTAL_CLAMP,
				TransitionParams.MAX_HORIZONTAL_CLAMP,
				0.1,
				config.getMaxHorizontalOffset(),
				value -> Component.translatable(
						"cussion-animation.config.max_horizontal",
						String.format(Locale.ROOT, "%.1f", value)
				),
				config::setMaxHorizontalOffset
		);
		maxReachSlider.setTooltip(Tooltip.create(Component.translatable("cussion-animation.config.max_horizontal.tooltip")));
		this.list.addBig(maxReachSlider);
	}

	@Override
	protected void addFooter() {
		LinearLayout footer = this.layout.addToFooter(LinearLayout.horizontal().spacing(8));
		footer.addChild(Button.builder(
				Component.translatable("cussion-animation.config.reset"),
				button -> {
					config.resetToDefaults();
					config.save();
					if (this.minecraft != null) {
						this.minecraft.gui.setScreen(new CushionConfigScreen(this.lastScreen));
					}
				}
		).width(150).build());
		footer.addChild(Button.builder(
				CommonComponents.GUI_DONE,
				button -> this.onClose()
		).width(150).build());
	}

	@Override
	public void removed() {
		config.save();
		super.removed();
	}

	private void refreshGiveSliderState() {
		if (this.cushionGiveSlider != null) {
			this.cushionGiveSlider.active = config.getStyle() == TransitionStyle.SOFT_CUSHION;
		}
	}

	private static Component styleLabel(TransitionStyle style) {
		return Component.translatable("cussion-animation.config.style." + style.serializedName());
	}

	private static Component styleTooltip(TransitionStyle style) {
		return Component.translatable("cussion-animation.config.style." + style.serializedName() + ".tooltip");
	}

	private static final class ConfigSlider extends AbstractSliderButton {
		private final double min;
		private final double max;
		private final double step;
		private final DoubleFunction<Component> labelFactory;
		private final DoubleConsumer onApply;

		ConfigSlider(
				double min,
				double max,
				double step,
				double initialValue,
				DoubleFunction<Component> labelFactory,
				DoubleConsumer onApply
		) {
			super(0, 0, 310, 20, CommonComponents.EMPTY, normalize(initialValue, min, max));
			this.min = min;
			this.max = max;
			this.step = step;
			this.labelFactory = labelFactory;
			this.onApply = onApply;
			updateMessage();
		}

		private double denormalize() {
			double raw = min + this.value * (max - min);
			double snapped = Math.round(raw / step) * step;
			return Math.max(min, Math.min(max, snapped));
		}

		@Override
		protected void updateMessage() {
			setMessage(labelFactory.apply(denormalize()));
		}

		@Override
		protected void applyValue() {
			onApply.accept(denormalize());
		}

		private static double normalize(double val, double min, double max) {
			if (max <= min) {
				return 0.0;
			}
			return Math.max(0.0, Math.min(1.0, (val - min) / (max - min)));
		}
	}
}
