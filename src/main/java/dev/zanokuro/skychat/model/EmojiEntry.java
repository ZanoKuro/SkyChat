package dev.zanokuro.skychat.model;

import dev.zanokuro.skychat.emoji.EmojiCategory;

import java.util.List;
import java.util.Objects;

/**
 * Immutable entry in the curated SkyChat emoji registry.
 *
 * @param shortcode canonical shortcode name without colons (e.g. {@code "fire"})
 * @param glyph     Unicode character rendered cleanly in Minecraft's default font
 * @param label     human-readable label shown in the Emoji Picker
 * @param category  picker category tab
 * @param aliases   additional supported shortcodes without colons
 */
public record EmojiEntry(
		String shortcode,
		String glyph,
		String label,
		EmojiCategory category,
		List<String> aliases
) {
	public EmojiEntry {
		Objects.requireNonNull(shortcode, "shortcode must not be null");
		Objects.requireNonNull(glyph, "glyph must not be null");
		Objects.requireNonNull(label, "label must not be null");
		Objects.requireNonNull(category, "category must not be null");
		aliases = aliases == null ? List.of() : List.copyOf(aliases);
	}

	public String formattedShortcode() {
		return ":" + shortcode + ":";
	}
}
