package dev.zanokuro.skychat.model;

/**
 * Controls when SkyChat HUD windows remain visible during gameplay.
 */
public enum OverlayDisplayMode {
	AUTO_FADE("Auto-Fade"),
	ALWAYS_VISIBLE("Always Visible"),
	CHAT_OPEN_ONLY("Chat Open Only");

	private final String displayName;

	OverlayDisplayMode(String displayName) {
		this.displayName = displayName;
	}

	public String displayName() {
		return displayName;
	}

	public OverlayDisplayMode next() {
		OverlayDisplayMode[] values = values();
		return values[(ordinal() + 1) % values.length];
	}
}
