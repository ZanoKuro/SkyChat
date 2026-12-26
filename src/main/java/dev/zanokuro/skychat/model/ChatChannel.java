package dev.zanokuro.skychat.model;

/**
 * Supported Hypixel SkyBlock chat channels for message classification and HUD routing.
 */
public enum ChatChannel {
	GUILD("Guild", 0xFF22C55E),
	OFFICER("Officer", 0xFF10B981),
	PARTY("Party", 0xFF3B82F6),
	COOP("Co-op", 0xFF06B6D4),
	DM("DM", 0xFFEC4899),
	SKYBLOCK_SYSTEM("SkyBlock", 0xFFF59E0B),
	PUBLIC("Public", 0xFF94A3B8);

	private final String displayName;
	private final int accentColor;

	ChatChannel(String displayName, int accentColor) {
		this.displayName = displayName;
		this.accentColor = accentColor;
	}

	/**
	 * Human-readable label shown in HUD headers and filter editors.
	 */
	public String displayName() {
		return displayName;
	}

	/**
	 * Default ARGB accent color used for channel bars and badges.
	 */
	public int accentColor() {
		return accentColor;
	}
}
