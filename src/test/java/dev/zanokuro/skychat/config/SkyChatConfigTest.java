package dev.zanokuro.skychat.config;

import dev.zanokuro.skychat.hud.ChatWindow;
import dev.zanokuro.skychat.hud.ChatWindowManager;
import dev.zanokuro.skychat.model.ChatChannel;
import dev.zanokuro.skychat.model.OverlayDisplayMode;
import dev.zanokuro.skychat.model.TimestampDisplayMode;
import dev.zanokuro.skychat.model.TimestampFormat;
import dev.zanokuro.skychat.model.VanillaChatMode;
import dev.zanokuro.skychat.model.WindowBounds;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkyChatConfigTest {

	@Test
	@DisplayName("Persists and restores normalized (0.0f - 1.0f) HUD window layouts in config/skychat.json")
	void persistsAndRestoresNormalizedWindowLayouts(@TempDir Path tempDir) {
		Path file = tempDir.resolve(SkyChatConfig.FILE_NAME);
		ChatWindowManager manager = new ChatWindowManager();

		// First load auto-creates config/skychat.json from defaults
		SkyChatConfig config = SkyChatConfig.load(file, manager);
		assertTrue(Files.exists(file));
		assertEquals(3, config.getWindows().size());

		// Drag and resize the Guild window, toggle visibility on DM
		ChatWindow guild = manager.getWindow(ChatWindowManager.GUILD_WINDOW_ID).orElseThrow();
		WindowBounds moved = guild.getBounds().translatedByPixels(-100, 50, 1000, 1000);
		WindowBounds resized = moved.resizedByPixels(40, 20, 1000, 1000);
		guild.setBounds(resized);
		guild.setOpacity(0.60f);

		ChatWindow dm = manager.getWindow(ChatWindowManager.DM_WINDOW_ID).orElseThrow();
		dm.setVisible(false);
		dm.setSubscribedChannels(Set.of(ChatChannel.DM, ChatChannel.SKYBLOCK_SYSTEM));

		manager.setTimestampFormat(TimestampFormat.LONG);
		manager.setHideRoutedFromVanilla(false);
		config.captureFrom(manager);
		SkyChatConfig.save(file, config);

		// Reload into a fresh manager
		ChatWindowManager reloadedManager = new ChatWindowManager();
		SkyChatConfig reloaded = SkyChatConfig.load(file, reloadedManager);
		reloaded.applyTo(reloadedManager);

		assertEquals(TimestampFormat.LONG, reloaded.getTimestampFormat());
		assertFalse(reloadedManager.isHideRoutedFromVanilla());

		ChatWindow reloadedGuild = reloadedManager.getWindow(ChatWindowManager.GUILD_WINDOW_ID).orElseThrow();
		assertEquals(resized.xRatio(), reloadedGuild.getBounds().xRatio(), 0.0001f);
		assertEquals(resized.yRatio(), reloadedGuild.getBounds().yRatio(), 0.0001f);
		assertEquals(resized.widthRatio(), reloadedGuild.getBounds().widthRatio(), 0.0001f);
		assertEquals(resized.heightRatio(), reloadedGuild.getBounds().heightRatio(), 0.0001f);
		assertEquals(0.60f, reloadedGuild.getOpacity(), 0.0001f);

		ChatWindow reloadedDm = reloadedManager.getWindow(ChatWindowManager.DM_WINDOW_ID).orElseThrow();
		assertFalse(reloadedDm.isVisible());
		assertEquals(Set.of(ChatChannel.DM, ChatChannel.SKYBLOCK_SYSTEM), reloadedDm.getSubscribedChannels());
	}

	@Test
	@DisplayName("Falls back safely to default layout when config/skychat.json is malformed")
	void fallsBackOnCorruptConfig(@TempDir Path tempDir) throws IOException {
		Path file = tempDir.resolve(SkyChatConfig.FILE_NAME);
		Files.writeString(file, "{ broken json");

		ChatWindowManager manager = new ChatWindowManager();
		SkyChatConfig loaded = SkyChatConfig.load(file, manager);
		assertEquals(3, loaded.getWindows().size());
	}

	@Test
	@DisplayName("Persists and restores all global visibility and overlay appearance settings")
	void persistsVisibilityAndOverlaySettings(@TempDir Path tempDir) {
		Path file = tempDir.resolve(SkyChatConfig.FILE_NAME);
		ChatWindowManager manager = new ChatWindowManager();
		SkyChatConfig config = SkyChatConfig.load(file, manager);

		manager.setHudEnabled(false);
		manager.setVanillaChatMode(VanillaChatMode.HIDE_ALL);
		manager.setOverlayDisplayMode(OverlayDisplayMode.ALWAYS_VISIBLE);
		manager.setOverlayOpacity(0.35f);
		manager.setFontScale(1.65f);
		manager.setLineSpacing(4);
		manager.setCompactOverlayMode(true);
		manager.setHideInDebugScreen(false);
		manager.setShowInContainerScreens(true);
		manager.setHideChannelPrefix(true);
		manager.setHidePlayerRanks(true);
		manager.setHideGuildRanks(true);
		manager.setTimestampMode(TimestampDisplayMode.BOTH);
		manager.setTimeDividerGapMinutes(15);
		manager.setPersistChatHistory(false);
		manager.setMaxSavedMessagesPerWindow(400);
		manager.setHistoryRetentionDays(14);
		ChatWindow guild = manager.getWindow(ChatWindowManager.GUILD_WINDOW_ID).orElseThrow();
		guild.setDisplayModeOverride(OverlayDisplayMode.CHAT_OPEN_ONLY);
		guild.setFontScaleOverride(0.75f);

		config.captureFrom(manager);
		SkyChatConfig.save(file, config);

		ChatWindowManager restoredManager = new ChatWindowManager();
		SkyChatConfig restoredConfig = SkyChatConfig.load(file, restoredManager);
		restoredConfig.applyTo(restoredManager);

		assertFalse(restoredManager.isHudEnabled());
		assertEquals(VanillaChatMode.HIDE_ALL, restoredManager.getVanillaChatMode());
		assertEquals(OverlayDisplayMode.ALWAYS_VISIBLE, restoredManager.getOverlayDisplayMode());
		assertEquals(0.35f, restoredManager.getOverlayOpacity(), 0.0001f);
		assertEquals(1.65f, restoredManager.getFontScale(), 0.0001f);
		assertEquals(4, restoredManager.getLineSpacing());
		assertTrue(restoredManager.isCompactOverlayMode());
		assertFalse(restoredManager.isHideInDebugScreen());
		assertTrue(restoredManager.isShowInContainerScreens());
		assertTrue(restoredManager.isHideChannelPrefix());
		assertTrue(restoredManager.isHidePlayerRanks());
		assertTrue(restoredManager.isHideGuildRanks());
		assertEquals(TimestampDisplayMode.BOTH, restoredManager.getTimestampMode());
		assertEquals(15, restoredManager.getTimeDividerGapMinutes());
		assertFalse(restoredManager.isPersistChatHistory());
		assertEquals(400, restoredManager.getMaxSavedMessagesPerWindow());
		assertEquals(14, restoredManager.getHistoryRetentionDays());
		ChatWindow restoredGuild = restoredManager.getWindow(ChatWindowManager.GUILD_WINDOW_ID).orElseThrow();
		assertEquals(OverlayDisplayMode.CHAT_OPEN_ONLY, restoredGuild.getDisplayModeOverride());
		assertEquals(0.75f, restoredGuild.getFontScaleOverride(), 0.0001f);
		assertEquals(0.75f, restoredGuild.resolveFontScale(restoredManager.getFontScale()), 0.0001f);
	}
}
