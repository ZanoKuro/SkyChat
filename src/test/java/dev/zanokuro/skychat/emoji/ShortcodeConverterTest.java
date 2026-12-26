package dev.zanokuro.skychat.emoji;

import dev.zanokuro.skychat.hud.ChatWindow;
import dev.zanokuro.skychat.hud.ChatWindowManager;
import dev.zanokuro.skychat.model.ChatMessage;
import dev.zanokuro.skychat.model.EmojiEntry;
import dev.zanokuro.skychat.model.TimestampFormat;
import dev.zanokuro.skychat.parser.HypixelChatParser;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShortcodeConverterTest {

	@Test
	@DisplayName("EmojiRegistry contains all required Minecraft-safe glyphs and all 3 categories")
	void registryContainsRequiredEmojisAndCategories() {
		Set<String> glyphs = EmojiRegistry.getAll().stream()
				.map(EmojiEntry::glyph)
				.collect(Collectors.toSet());

		List<String> required = List.of("❤", "🔥", "💀", "👍", "👎", "😂", "⭐", "⚔", "🛡", "💎", "🎉", "👀", "✅", "❌");
		for (String glyph : required) {
			assertTrue(glyphs.contains(glyph), () -> "Missing required glyph: " + glyph);
		}

		for (EmojiCategory category : EmojiCategory.values()) {
			assertFalse(EmojiRegistry.getByCategory(category).isEmpty(),
					() -> "Category should not be empty: " + category);
		}
		assertEquals(List.of("👍", "❤️", "😂", "🔥", "💀"), EmojiRegistry.QUICK_REACT_EMOJIS);
	}

	@Test
	@DisplayName("Converts known shortcodes and aliases case-insensitively on send")
	void convertsKnownShortcodesAndAliases() {
		assertEquals("GG 🔥 💀 ❤", ShortcodeConverter.convertAll("GG :fire: :skull: :heart:"));
		assertEquals("Nice run 👍 😂 ⭐", ShortcodeConverter.convertAll("Nice run :+1: :JOY: :star:"));
		assertEquals("🔥💀⚔", ShortcodeConverter.convertAll(":fire::skull::swords:"));
		assertEquals("/gc Hyperion drop 🎉 💎", ShortcodeConverter.convertAll("/gc Hyperion drop :tada: :gem:"));
	}

	@Test
	@DisplayName("Leaves unknown shortcodes, timestamps, URLs, and plain colons untouched")
	void preservesUnknownShortcodesAndColons() {
		assertEquals("Hello :not_a_real_emoji: world", ShortcodeConverter.convertAll("Hello :not_a_real_emoji: world"));
		assertEquals("Time is 15:42:09 right now", ShortcodeConverter.convertAll("Time is 15:42:09 right now"));
		assertEquals("https://hypixel.net/skyblock", ShortcodeConverter.convertAll("https://hypixel.net/skyblock"));
		assertEquals("foo:fire:bar", ShortcodeConverter.convertAll("foo:fire:bar"));
		assertEquals("", ShortcodeConverter.convertAll(""));
		assertEquals("", ShortcodeConverter.convertAll(null));
	}

	@Test
	@DisplayName("Replaces completed shortcodes on Space while keeping cursor accurate and ignoring incomplete tokens")
	void convertsCompletedShortcodeOnSpaceOnly() {
		// Incomplete without trailing space: unchanged
		ShortcodeConverter.ConversionResult incomplete = ShortcodeConverter.convertCompletedOnSpace("gg :fire:", 9);
		assertFalse(incomplete.changed());
		assertEquals("gg :fire:", incomplete.text());
		assertEquals(9, incomplete.cursorPosition());

		// Followed by Space: replaced and cursor adjusted cleanly
		ShortcodeConverter.ConversionResult completed = ShortcodeConverter.convertCompletedOnSpace("gg :fire: ", 10);
		assertTrue(completed.changed());
		assertEquals("gg 🔥 ", completed.text());
		assertEquals("gg 🔥 ".length(), completed.cursorPosition());

		// Editing in the middle of a sentence preserves trailing text and cursor
		ShortcodeConverter.ConversionResult midSentence = ShortcodeConverter.convertCompletedOnSpace("hi :heart: everyone", 11);
		assertTrue(midSentence.changed());
		assertEquals("hi ❤ everyone", midSentence.text());
		assertEquals("hi ❤ ".length(), midSentence.cursorPosition());
	}

	@Test
	@DisplayName("LocalReactionProvider toggles reactions cleanly and updates ChatWindow messages")
	void localReactionProviderTogglesAndUpdatesWindows() {
		Clock fixedClock = Clock.fixed(Instant.parse("2026-12-26T16:30:00Z"), ZoneOffset.UTC);
		HypixelChatParser parser = new HypixelChatParser(fixedClock, TimestampFormat.SHORT);
		ChatWindowManager manager = new ChatWindowManager(fixedClock, true);
		LocalReactionProvider provider = new LocalReactionProvider();

		ChatMessage msg = parser.parse(Component.literal("Guild > [MVP++] ZanoKuro: dropped handle!"));
		assertTrue(manager.routeMessage(msg));
		ChatWindow guildWindow = manager.getWindow(ChatWindowManager.GUILD_WINDOW_ID).orElseThrow();
		long versionBefore = guildWindow.getContentVersion();

		// Toggle 🔥 ON
		Map<String, Integer> afterAdd = provider.toggleReaction(msg.messageId(), "🔥");
		assertEquals(Map.of("🔥", 1), afterAdd);
		assertTrue(provider.hasReacted(msg.messageId(), "🔥"));
		assertTrue(manager.updateMessageReactions(msg.messageId(), afterAdd));
		assertEquals(versionBefore + 1, guildWindow.getContentVersion());
		assertEquals(Map.of("🔥", 1), guildWindow.getMessages().get(0).reactions());

		// Toggle 👍 ON alongside 🔥
		Map<String, Integer> afterSecond = provider.toggleReaction(msg.messageId(), "👍");
		assertEquals(Map.of("🔥", 1, "👍", 1), afterSecond);

		// Toggle 🔥 OFF removes 🔥 cleanly
		Map<String, Integer> afterRemove = provider.toggleReaction(msg.messageId(), "🔥");
		assertEquals(Map.of("👍", 1), afterRemove);
		assertFalse(provider.hasReacted(msg.messageId(), "🔥"));

		// Null/blank safety
		assertEquals(Map.of(), provider.toggleReaction(null, "🔥"));
		assertEquals(Map.of(), provider.toggleReaction(UUID.randomUUID(), "  "));
	}
}
