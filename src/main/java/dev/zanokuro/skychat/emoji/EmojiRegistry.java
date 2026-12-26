package dev.zanokuro.skychat.emoji;

import dev.zanokuro.skychat.model.EmojiEntry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Curated pure-Java registry of Unicode emojis that render cleanly in Minecraft's default font.
 */
public final class EmojiRegistry {

	/**
	 * Quick-reaction glyphs displayed in the floating hover bar on chat messages.
	 */
	public static final List<String> QUICK_REACT_EMOJIS = List.of("👍", "❤️", "😂", "🔥", "💀");

	private static final List<EmojiEntry> ALL_ENTRIES;
	private static final Map<String, EmojiEntry> BY_SHORTCODE;
	private static final Map<EmojiCategory, List<EmojiEntry>> BY_CATEGORY;

	static {
		List<EmojiEntry> entries = List.of(
				// Faces
				new EmojiEntry("joy", "😂", "Joy", EmojiCategory.FACES, List.of("laugh", "lol")),
				new EmojiEntry("skull", "💀", "Skull", EmojiCategory.FACES, List.of("dead", "rip")),
				new EmojiEntry("eyes", "👀", "Eyes", EmojiCategory.FACES, List.of("look")),
				new EmojiEntry("thumbsup", "👍", "Thumbs Up", EmojiCategory.FACES, List.of("+1", "like", "gg")),
				new EmojiEntry("thumbsdown", "👎", "Thumbs Down", EmojiCategory.FACES, List.of("-1", "dislike")),
				new EmojiEntry("smile", "☺", "Smile", EmojiCategory.FACES, List.of("happy")),
				new EmojiEntry("sob", "😭", "Sob", EmojiCategory.FACES, List.of("cry")),
				new EmojiEntry("sunglasses", "😎", "Cool", EmojiCategory.FACES, List.of("cool")),

				// Combat / SkyBlock
				new EmojiEntry("fire", "🔥", "Fire", EmojiCategory.COMBAT_SKYBLOCK, List.of("lit", "flame")),
				new EmojiEntry("sword", "⚔", "Crossed Swords", EmojiCategory.COMBAT_SKYBLOCK, List.of("swords", "combat")),
				new EmojiEntry("shield", "🛡", "Shield", EmojiCategory.COMBAT_SKYBLOCK, List.of("defense", "tank")),
				new EmojiEntry("gem", "💎", "Gem", EmojiCategory.COMBAT_SKYBLOCK, List.of("diamond", "rng")),
				new EmojiEntry("star", "⭐", "Star", EmojiCategory.COMBAT_SKYBLOCK, List.of("dungeon_star")),
				new EmojiEntry("tada", "🎉", "Party", EmojiCategory.COMBAT_SKYBLOCK, List.of("party", "gz")),
				new EmojiEntry("bow", "🏹", "Bow", EmojiCategory.COMBAT_SKYBLOCK, List.of("archer")),
				new EmojiEntry("crown", "👑", "Crown", EmojiCategory.COMBAT_SKYBLOCK, List.of("king", "mvp")),

				// Symbols
				new EmojiEntry("heart", "❤", "Heart", EmojiCategory.SYMBOLS, List.of("love", "red_heart")),
				new EmojiEntry("check", "✅", "Check", EmojiCategory.SYMBOLS, List.of("white_check_mark", "yes")),
				new EmojiEntry("x", "❌", "Cross", EmojiCategory.SYMBOLS, List.of("cross", "no")),
				new EmojiEntry("sparkle", "✦", "Sparkle", EmojiCategory.SYMBOLS, List.of("glint")),
				new EmojiEntry("magic", "✯", "Magic Find", EmojiCategory.SYMBOLS, List.of("mf", "magic_find")),
				new EmojiEntry("warning", "⚠", "Warning", EmojiCategory.SYMBOLS, List.of("warn", "alert")),
				new EmojiEntry("music", "♫", "Music", EmojiCategory.SYMBOLS, List.of("note")),
				new EmojiEntry("zap", "⚡", "Lightning", EmojiCategory.SYMBOLS, List.of("lightning", "speed"))
		);

		ALL_ENTRIES = List.copyOf(entries);

		Map<String, EmojiEntry> lookup = new LinkedHashMap<>();
		Map<EmojiCategory, List<EmojiEntry>> grouped = new EnumMap<>(EmojiCategory.class);
		for (EmojiCategory category : EmojiCategory.values()) {
			grouped.put(category, new ArrayList<>());
		}

		for (EmojiEntry entry : entries) {
			lookup.put(entry.shortcode().toLowerCase(Locale.ROOT), entry);
			for (String alias : entry.aliases()) {
				lookup.putIfAbsent(alias.toLowerCase(Locale.ROOT), entry);
			}
			grouped.get(entry.category()).add(entry);
		}

		BY_SHORTCODE = Collections.unmodifiableMap(lookup);
		Map<EmojiCategory, List<EmojiEntry>> immutableGroups = new EnumMap<>(EmojiCategory.class);
		for (Map.Entry<EmojiCategory, List<EmojiEntry>> e : grouped.entrySet()) {
			immutableGroups.put(e.getKey(), List.copyOf(e.getValue()));
		}
		BY_CATEGORY = Collections.unmodifiableMap(immutableGroups);
	}

	private EmojiRegistry() {
	}

	public static List<EmojiEntry> getAll() {
		return ALL_ENTRIES;
	}

	public static List<EmojiEntry> getByCategory(EmojiCategory category) {
		if (category == null) {
			return List.of();
		}
		return BY_CATEGORY.getOrDefault(category, List.of());
	}

	/**
	 * Looks up an emoji by shortcode (with or without surrounding colons, case-insensitive).
	 */
	public static Optional<EmojiEntry> findByShortcode(String shortcode) {
		if (shortcode == null || shortcode.isBlank()) {
			return Optional.empty();
		}
		String key = shortcode.trim();
		if (key.startsWith(":") && key.endsWith(":") && key.length() > 2) {
			key = key.substring(1, key.length() - 1);
		}
		return Optional.ofNullable(BY_SHORTCODE.get(key.toLowerCase(Locale.ROOT)));
	}
}
