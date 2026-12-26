package dev.zanokuro.skychat.model;

/**
 * Controls how SkyChat interacts with the vanilla Minecraft chat box while SkyChat is enabled.
 */
public enum VanillaChatMode {
	KEEP_ALL("Keep All"),
	HIDE_ROUTED_ONLY("Hide Routed Only"),
	HIDE_ALL("Hide All");

	private final String displayName;

	VanillaChatMode(String displayName) {
		this.displayName = displayName;
	}

	public String displayName() {
		return displayName;
	}

	public VanillaChatMode next() {
		VanillaChatMode[] values = values();
		return values[(ordinal() + 1) % values.length];
	}
}
