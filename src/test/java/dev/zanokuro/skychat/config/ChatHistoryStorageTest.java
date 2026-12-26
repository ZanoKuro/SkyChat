package dev.zanokuro.skychat.config;

import com.mojang.serialization.JsonOps;
import dev.zanokuro.skychat.model.ChatChannel;
import dev.zanokuro.skychat.model.ChatMessage;
import dev.zanokuro.skychat.model.TimestampFormat;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatHistoryStorageTest {

	private static final Instant NOW = Instant.parse("2026-12-26T17:00:00Z");
	private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

	@BeforeAll
	static void bootstrapMinecraftCodecs() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	@DisplayName("Round-trips styled Component (colors, ClickEvent, HoverEvent), highlightColor, and reactions")
	void roundTripsFullMessageMetadata(@TempDir Path tempDir) {
		ChatHistoryStorage storage = new ChatHistoryStorage(tempDir, FIXED_CLOCK, () -> JsonOps.INSTANCE, 50L);
		try {
			ClickEvent click = new ClickEvent.RunCommand("/pv ZanoKuro");
			HoverEvent hover = new HoverEvent.ShowText(Component.literal("SkyBlock Level 320"));

			MutableComponent original = Component.literal("Guild > ")
					.withStyle(ChatFormatting.DARK_GREEN)
					.append(Component.literal("[MVP++] ZanoKuro")
							.withStyle(Style.EMPTY
									.withColor(ChatFormatting.GOLD)
									.withClickEvent(click)
									.withHoverEvent(hover)))
					.append(Component.literal(": gg!").withStyle(ChatFormatting.WHITE));

			UUID id = UUID.randomUUID();
			ChatMessage msg = new ChatMessage(
					id,
					ChatChannel.GUILD,
					NOW.minus(Duration.ofMinutes(30)),
					NOW.minus(Duration.ofMinutes(30)).atZone(ZoneOffset.UTC).toLocalTime(),
					original,
					original,
					"Guild > [MVP++] ZanoKuro: gg!",
					Map.of("🔥", 1, "👍", 1),
					0x55F59E0B,
					false
			);

			storage.saveWindowSync("guild_window", List.of(msg), 200, 7);
			assertTrue(Files.exists(storage.resolveWindowFile("guild_window")));

			List<ChatMessage> loaded = storage.loadWindowSync("guild_window", 200, 7, TimestampFormat.SHORT);
			assertEquals(1, loaded.size());

			ChatMessage restored = loaded.get(0);
			assertEquals(id, restored.messageId());
			assertEquals(ChatChannel.GUILD, restored.channel());
			assertEquals(msg.receivedAt(), restored.receivedAt());
			assertEquals("Guild > [MVP++] ZanoKuro: gg!", restored.originalText().getString());
			assertEquals(0x55F59E0B, restored.highlightColor());
			assertEquals(Map.of("🔥", 1, "👍", 1), restored.reactions());
			assertTrue(restored.fromPreviousSession());

			// Verify nested Style, ClickEvent, and HoverEvent survived ComponentSerialization.CODEC round-trip
			Component nameSibling = restored.originalText().getSiblings().get(0);
			assertEquals(TextColor.fromLegacyFormat(ChatFormatting.GOLD), nameSibling.getStyle().getColor());
			assertEquals(click, nameSibling.getStyle().getClickEvent());
			assertEquals(hover, nameSibling.getStyle().getHoverEvent());
		} finally {
			storage.shutdown();
		}
	}

	@Test
	@DisplayName("Trims saved history to maxSavedMessagesPerWindow keeping newest entries")
	void trimsToMaxSavedMessages(@TempDir Path tempDir) {
		ChatHistoryStorage storage = new ChatHistoryStorage(tempDir, FIXED_CLOCK, () -> JsonOps.INSTANCE, 50L);
		try {
			List<ChatMessage> batch = new ArrayList<>();
			for (int i = 1; i <= 80; i++) {
				Instant t = NOW.minus(Duration.ofMinutes(100 - i));
				Component text = Component.literal("Guild > Steve: message #" + i);
				batch.add(new ChatMessage(
						UUID.randomUUID(),
						ChatChannel.GUILD,
						t,
						t.atZone(ZoneOffset.UTC).toLocalTime(),
						text,
						text,
						text.getString()
				));
			}

			storage.saveWindowSync("guild_window", batch, 50, 7);
			List<ChatMessage> loaded = storage.loadWindowSync("guild_window", 50, 7, TimestampFormat.SHORT);

			assertEquals(50, loaded.size());
			assertEquals("Guild > Steve: message #31", loaded.get(0).plainText());
			assertEquals("Guild > Steve: message #80", loaded.get(49).plainText());
		} finally {
			storage.shutdown();
		}
	}

	@Test
	@DisplayName("Prunes messages older than historyRetentionDays and keeps all when retentionDays == 0")
	void prunesExpiredEntriesByRetentionDays(@TempDir Path tempDir) {
		ChatHistoryStorage storage = new ChatHistoryStorage(tempDir, FIXED_CLOCK, () -> JsonOps.INSTANCE, 50L);
		try {
			Instant oldTime = NOW.minus(Duration.ofDays(10));
			Instant recentTime = NOW.minus(Duration.ofDays(2));

			ChatMessage expired = new ChatMessage(
					UUID.randomUUID(), ChatChannel.PARTY, oldTime,
					oldTime.atZone(ZoneOffset.UTC).toLocalTime(),
					Component.literal("Party > Old: expired"),
					Component.literal("Party > Old: expired"),
					"Party > Old: expired"
			);
			ChatMessage recent = new ChatMessage(
					UUID.randomUUID(), ChatChannel.PARTY, recentTime,
					recentTime.atZone(ZoneOffset.UTC).toLocalTime(),
					Component.literal("Party > New: recent"),
					Component.literal("Party > New: recent"),
					"Party > New: recent"
			);

			// Save with retention = 0 (keep forever)
			storage.saveWindowSync("party_coop_window", List.of(expired, recent), 200, 0);
			List<ChatMessage> keepForever = storage.loadWindowSync("party_coop_window", 200, 0, TimestampFormat.SHORT);
			assertEquals(2, keepForever.size());

			// Load with 7-day retention prunes the 10-day-old message
			List<ChatMessage> pruned = storage.loadWindowSync("party_coop_window", 200, 7, TimestampFormat.SHORT);
			assertEquals(1, pruned.size());
			assertEquals("Party > New: recent", pruned.get(0).plainText());
		} finally {
			storage.shutdown();
		}
	}

	@Test
	@DisplayName("Recovers gracefully from malformed JSON files and corrupt textJson entries via plainText fallback")
	void recoversGracefullyFromCorruptHistory(@TempDir Path tempDir) throws IOException {
		ChatHistoryStorage storage = new ChatHistoryStorage(tempDir, FIXED_CLOCK, () -> JsonOps.INSTANCE, 50L);
		try {
			// 1. Completely corrupt JSON file -> empty list, no exception
			Path brokenFile = storage.resolveWindowFile("broken_window");
			Files.writeString(brokenFile, "{ not valid json [!!!");
			assertTrue(storage.loadWindowSync("broken_window", 200, 7, TimestampFormat.SHORT).isEmpty());

			// 2. Entry with corrupt textJson falls back cleanly to plainText
			Path partialFile = storage.resolveWindowFile("dm_window");
			String jsonWithCorruptText = """
					[
					  {
					    "messageId": "not-a-uuid",
					    "epochMillis": %d,
					    "channel": "DM",
					    "textJson": {"invalid_nbt_tag": 12345},
					    "plainText": "From Steve: recovered via plainText"
					  }
					]
					""".formatted(NOW.minus(Duration.ofHours(1)).toEpochMilli());
			Files.writeString(partialFile, jsonWithCorruptText);

			List<ChatMessage> loaded = storage.loadWindowSync("dm_window", 200, 7, TimestampFormat.SHORT);
			assertEquals(1, loaded.size());
			assertEquals(ChatChannel.DM, loaded.get(0).channel());
			assertEquals("From Steve: recovered via plainText", loaded.get(0).originalText().getString());
		} finally {
			storage.shutdown();
		}
	}

	@Test
	@DisplayName("Debounced async scheduleSave + flushNow + clearAllSync work reliably off-thread")
	void asyncSaveFlushAndClearWork(@TempDir Path tempDir) throws Exception {
		ChatHistoryStorage storage = new ChatHistoryStorage(tempDir, FIXED_CLOCK, () -> JsonOps.INSTANCE, 200L);
		try {
			ChatMessage msg = new ChatMessage(
					UUID.randomUUID(), ChatChannel.DM, NOW,
					NOW.atZone(ZoneOffset.UTC).toLocalTime(),
					Component.literal("From Alex: async test"),
					Component.literal("From Alex: async test"),
					"From Alex: async test"
			);
			storage.scheduleSave("dm_window", List.of(msg), 200, 7);
			storage.flushNow();

			Map<String, List<ChatMessage>> loadedAll = storage
					.loadAllAsync(List.of("dm_window"), 200, 7, TimestampFormat.SHORT)
					.get();
			assertEquals(1, loadedAll.size());
			assertEquals("From Alex: async test", loadedAll.get("dm_window").get(0).plainText());

			storage.clearAllSync();
			assertFalse(Files.exists(storage.resolveWindowFile("dm_window")));
		} finally {
			storage.shutdown();
		}
	}
}
