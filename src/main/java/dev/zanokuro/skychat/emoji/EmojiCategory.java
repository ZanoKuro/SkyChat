package dev.zanokuro.skychat.emoji;

/**
 * Categories shown as tabs inside {@link EmojiPickerWidget}.
 */
public enum EmojiCategory {
	FACES("Faces"),
	COMBAT_SKYBLOCK("Combat"),
	SYMBOLS("Symbols");

	private final String displayName;

	EmojiCategory(String displayName) {
		this.displayName = displayName;
	}

	public String displayName() {
		return displayName;
	}
}
