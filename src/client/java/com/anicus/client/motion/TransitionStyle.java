package com.anicus.client.motion;

/**
 * Available camera transition motion laws for cushion sitting and standing.
 */
public enum TransitionStyle {
	/**
	 * Critically damped travel with a subtle arrival-timed downward cushion settle on sit (zero horizontal sway).
	 */
	SOFT_CUSHION("soft_cushion"),

	/**
	 * Critically damped spring on all three axes (zero overshoot, C1 velocity continuity on interruption).
	 */
	NEUTRAL_SPRING("neutral_spring"),

	/**
	 * Fixed-duration cubic ease-out residual decay (exact completion at duration, zero trailing tail).
	 */
	EASE_OUT("ease_out");

	private final String serializedName;

	TransitionStyle(String serializedName) {
		this.serializedName = serializedName;
	}

	public String serializedName() {
		return serializedName;
	}

	public static TransitionStyle fromSerializedName(String name) {
		if (name == null) {
			return SOFT_CUSHION;
		}
		for (TransitionStyle style : values()) {
			if (style.serializedName.equalsIgnoreCase(name) || style.name().equalsIgnoreCase(name)) {
				return style;
			}
		}
		return SOFT_CUSHION;
	}
}
