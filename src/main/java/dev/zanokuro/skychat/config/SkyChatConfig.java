package dev.zanokuro.skychat.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import dev.zanokuro.skychat.SkyChatClient;
import dev.zanokuro.skychat.hud.ChatWindow;
import dev.zanokuro.skychat.hud.ChatWindowManager;
import dev.zanokuro.skychat.model.ChatChannel;
import dev.zanokuro.skychat.model.OverlayDisplayMode;
import dev.zanokuro.skychat.model.TimestampDisplayMode;
import dev.zanokuro.skychat.model.TimestampFormat;
import dev.zanokuro.skychat.model.VanillaChatMode;
import dev.zanokuro.skychat.model.WindowBounds;
import dev.zanokuro.skychat.parser.TimeDividerPlanner;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Persistent configuration for SkyChat visibility controls, on-screen overlay appearance,
 * and normalized {@code 0.0f - 1.0f} HUD window layouts in {@code config/skychat.json}.
 */
public final class SkyChatConfig {

	public static final String FILE_NAME = "skychat.json";
	public static final float MIN_FONT_SCALE = 0.50f;
	public static final float MAX_FONT_SCALE = 2.00f;
	public static final float FONT_SCALE_STEP = 0.05f;
	public static final int MIN_LINE_SPACING = 0;
	public static final int MAX_LINE_SPACING = 6;
	public static final int DEFAULT_LINE_SPACING = 2;

	private static final Gson GSON = new GsonBuilder()
			.setPrettyPrinting()
			.disableHtmlEscaping()
			.create();

	private boolean enabled = true;
	private TimestampDisplayMode timestampMode = TimestampDisplayMode.GROUPED_DIVIDER;
	private TimestampFormat timestampFormat = TimestampFormat.SHORT;
	private int timeDividerGapMinutes = TimeDividerPlanner.DEFAULT_GAP_MINUTES;
	private boolean persistChatHistory = true;
	private int maxSavedMessagesPerWindow = ChatHistoryStorage.DEFAULT_MAX_SAVED_MESSAGES;
	private int historyRetentionDays = ChatHistoryStorage.DEFAULT_RETENTION_DAYS;
	private VanillaChatMode vanillaChatMode = VanillaChatMode.HIDE_ROUTED_ONLY;
	private OverlayDisplayMode overlayDisplayMode = OverlayDisplayMode.AUTO_FADE;
	private float overlayOpacity = ChatWindow.DEFAULT_OPACITY;
	private float fontScale = 1.00f;
	private int lineSpacing = DEFAULT_LINE_SPACING;
	private boolean compactOverlayMode = false;
	private boolean hideInDebugScreen = true;
	private boolean showInContainerScreens = false;
	private boolean hideChannelPrefix = false;
	private boolean hidePlayerRanks = false;
	private boolean hideGuildRanks = false;
	private int defaultFadeTimeoutSeconds = ChatWindow.DEFAULT_FADE_TIMEOUT_SECONDS;
	private List<WindowConfig> windows = new ArrayList<>();

	public boolean isEnabled() {
		return enabled;
	}

	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
	}

	public TimestampDisplayMode getTimestampMode() {
		return timestampMode == null ? TimestampDisplayMode.GROUPED_DIVIDER : timestampMode;
	}

	public void setTimestampMode(TimestampDisplayMode timestampMode) {
		this.timestampMode = timestampMode == null ? TimestampDisplayMode.GROUPED_DIVIDER : timestampMode;
	}

	public TimestampFormat getTimestampFormat() {
		return timestampFormat == null ? TimestampFormat.SHORT : timestampFormat;
	}

	public void setTimestampFormat(TimestampFormat timestampFormat) {
		this.timestampFormat = timestampFormat == null ? TimestampFormat.SHORT : timestampFormat;
	}

	public int getTimeDividerGapMinutes() {
		return timeDividerGapMinutes;
	}

	public void setTimeDividerGapMinutes(int timeDividerGapMinutes) {
		this.timeDividerGapMinutes = TimeDividerPlanner.clampGapMinutes(timeDividerGapMinutes);
	}

	public boolean isPersistChatHistory() {
		return persistChatHistory;
	}

	public void setPersistChatHistory(boolean persistChatHistory) {
		this.persistChatHistory = persistChatHistory;
	}

	public int getMaxSavedMessagesPerWindow() {
		return maxSavedMessagesPerWindow;
	}

	public void setMaxSavedMessagesPerWindow(int maxSavedMessagesPerWindow) {
		this.maxSavedMessagesPerWindow = ChatHistoryStorage.clampMaxSaved(maxSavedMessagesPerWindow);
	}

	public int getHistoryRetentionDays() {
		return historyRetentionDays;
	}

	public void setHistoryRetentionDays(int historyRetentionDays) {
		this.historyRetentionDays = ChatHistoryStorage.clampRetentionDays(historyRetentionDays);
	}

	public VanillaChatMode getVanillaChatMode() {
		return vanillaChatMode == null ? VanillaChatMode.HIDE_ROUTED_ONLY : vanillaChatMode;
	}

	public void setVanillaChatMode(VanillaChatMode vanillaChatMode) {
		this.vanillaChatMode = vanillaChatMode == null ? VanillaChatMode.HIDE_ROUTED_ONLY : vanillaChatMode;
	}

	public boolean isHideRoutedFromVanilla() {
		return getVanillaChatMode() != VanillaChatMode.KEEP_ALL;
	}

	public void setHideRoutedFromVanilla(boolean hideRoutedFromVanilla) {
		this.vanillaChatMode = hideRoutedFromVanilla
				? VanillaChatMode.HIDE_ROUTED_ONLY
				: VanillaChatMode.KEEP_ALL;
	}

	public OverlayDisplayMode getOverlayDisplayMode() {
		return overlayDisplayMode == null ? OverlayDisplayMode.AUTO_FADE : overlayDisplayMode;
	}

	public void setOverlayDisplayMode(OverlayDisplayMode overlayDisplayMode) {
		this.overlayDisplayMode = overlayDisplayMode == null ? OverlayDisplayMode.AUTO_FADE : overlayDisplayMode;
	}

	public float getOverlayOpacity() {
		return overlayOpacity;
	}

	public void setOverlayOpacity(float overlayOpacity) {
		this.overlayOpacity = clamp(overlayOpacity, 0.0f, 1.0f, ChatWindow.DEFAULT_OPACITY);
	}

	public float getGlobalOpacity() {
		return getOverlayOpacity();
	}

	public void setGlobalOpacity(float globalOpacity) {
		setOverlayOpacity(globalOpacity);
	}

	public float getFontScale() {
		return fontScale;
	}

	public void setFontScale(float fontScale) {
		this.fontScale = clampFontScale(fontScale);
	}

	public float getTextScale() {
		return getFontScale();
	}

	public void setTextScale(float textScale) {
		setFontScale(textScale);
	}

	public int getLineSpacing() {
		return lineSpacing;
	}

	public void setLineSpacing(int lineSpacing) {
		this.lineSpacing = clampLineSpacing(lineSpacing);
	}

	public static float clampFontScale(float value) {
		return clamp(value, MIN_FONT_SCALE, MAX_FONT_SCALE, 1.00f);
	}

	public static int clampLineSpacing(int value) {
		return Math.max(MIN_LINE_SPACING, Math.min(MAX_LINE_SPACING, value));
	}

	public boolean isCompactOverlayMode() {
		return compactOverlayMode;
	}

	public void setCompactOverlayMode(boolean compactOverlayMode) {
		this.compactOverlayMode = compactOverlayMode;
	}

	public boolean isHideInDebugScreen() {
		return hideInDebugScreen;
	}

	public void setHideInDebugScreen(boolean hideInDebugScreen) {
		this.hideInDebugScreen = hideInDebugScreen;
	}

	public boolean isShowInContainerScreens() {
		return showInContainerScreens;
	}

	public void setShowInContainerScreens(boolean showInContainerScreens) {
		this.showInContainerScreens = showInContainerScreens;
	}

	public boolean isHideChannelPrefix() {
		return hideChannelPrefix;
	}

	public void setHideChannelPrefix(boolean hideChannelPrefix) {
		this.hideChannelPrefix = hideChannelPrefix;
	}

	public boolean isHidePlayerRanks() {
		return hidePlayerRanks;
	}

	public void setHidePlayerRanks(boolean hidePlayerRanks) {
		this.hidePlayerRanks = hidePlayerRanks;
	}

	public boolean isHideGuildRanks() {
		return hideGuildRanks;
	}

	public void setHideGuildRanks(boolean hideGuildRanks) {
		this.hideGuildRanks = hideGuildRanks;
	}

	public int getDefaultFadeTimeoutSeconds() {
		return defaultFadeTimeoutSeconds;
	}

	public void setDefaultFadeTimeoutSeconds(int defaultFadeTimeoutSeconds) {
		this.defaultFadeTimeoutSeconds = Math.max(0, defaultFadeTimeoutSeconds);
	}

	public List<WindowConfig> getWindows() {
		return windows;
	}

	public void setWindows(List<WindowConfig> windows) {
		this.windows = windows == null ? new ArrayList<>() : new ArrayList<>(windows);
	}

	/**
	 * Applies this configuration's visibility, overlay settings, and normalized window layouts
	 * to the given {@link ChatWindowManager}.
	 */
	public void applyTo(ChatWindowManager manager) {
		if (manager == null) {
			return;
		}
		manager.setHudEnabled(enabled);
		manager.setTimestampMode(getTimestampMode());
		manager.setTimestampFormat(getTimestampFormat());
		manager.setTimeDividerGapMinutes(timeDividerGapMinutes);
		manager.setPersistChatHistory(persistChatHistory);
		manager.setMaxSavedMessagesPerWindow(maxSavedMessagesPerWindow);
		manager.setHistoryRetentionDays(historyRetentionDays);
		manager.setVanillaChatMode(getVanillaChatMode());
		manager.setOverlayDisplayMode(getOverlayDisplayMode());
		manager.setOverlayOpacity(overlayOpacity);
		manager.setFontScale(fontScale);
		manager.setLineSpacing(lineSpacing);
		manager.setCompactOverlayMode(compactOverlayMode);
		manager.setHideInDebugScreen(hideInDebugScreen);
		manager.setShowInContainerScreens(showInContainerScreens);
		manager.setHideChannelPrefix(hideChannelPrefix);
		manager.setHidePlayerRanks(hidePlayerRanks);
		manager.setHideGuildRanks(hideGuildRanks);

		if (windows == null || windows.isEmpty()) {
			return;
		}

		List<ChatWindow> existing = new ArrayList<>(manager.getWindows());
		for (ChatWindow old : existing) {
			manager.removeWindow(old.getId());
		}

		for (WindowConfig dto : windows) {
			if (dto != null && dto.id != null && !dto.id.isBlank()) {
				manager.addWindow(dto.toChatWindow());
			}
		}

		if (manager.getWindows().isEmpty()) {
			manager.loadDefaultWindows();
		}
	}

	/**
	 * Captures the current window layouts and runtime overlay state from {@link ChatWindowManager}.
	 */
	public void captureFrom(ChatWindowManager manager) {
		if (manager == null) {
			return;
		}
		this.enabled = manager.isHudEnabled();
		this.timestampMode = manager.getTimestampMode();
		this.timestampFormat = manager.getTimestampFormat();
		this.timeDividerGapMinutes = manager.getTimeDividerGapMinutes();
		this.persistChatHistory = manager.isPersistChatHistory();
		this.maxSavedMessagesPerWindow = manager.getMaxSavedMessagesPerWindow();
		this.historyRetentionDays = manager.getHistoryRetentionDays();
		this.vanillaChatMode = manager.getVanillaChatMode();
		this.overlayDisplayMode = manager.getOverlayDisplayMode();
		this.overlayOpacity = manager.getOverlayOpacity();
		this.fontScale = manager.getFontScale();
		this.lineSpacing = manager.getLineSpacing();
		this.compactOverlayMode = manager.isCompactOverlayMode();
		this.hideInDebugScreen = manager.isHideInDebugScreen();
		this.showInContainerScreens = manager.isShowInContainerScreens();
		this.hideChannelPrefix = manager.isHideChannelPrefix();
		this.hidePlayerRanks = manager.isHidePlayerRanks();
		this.hideGuildRanks = manager.isHideGuildRanks();

		List<WindowConfig> captured = new ArrayList<>();
		for (ChatWindow window : manager.getWindows()) {
			captured.add(WindowConfig.fromChatWindow(window));
		}
		this.windows = captured;
	}

	/**
	 * Loads {@code config/skychat.json}, creating a default file populated from {@code defaultManager}
	 * if it does not exist yet.
	 */
	public static SkyChatConfig load(Path filePath, ChatWindowManager defaultManager) {
		if (filePath == null) {
			return createDefault(defaultManager);
		}
		if (!Files.exists(filePath)) {
			SkyChatConfig defaults = createDefault(defaultManager);
			save(filePath, defaults);
			return defaults;
		}

		try (Reader reader = Files.newBufferedReader(filePath, StandardCharsets.UTF_8)) {
			ConfigDto dto = GSON.fromJson(reader, ConfigDto.class);
			if (dto == null) {
				return createDefault(defaultManager);
			}
			return dto.toConfig();
		} catch (IOException | JsonParseException ex) {
			SkyChatClient.LOGGER.warn("Failed to load SkyChat config from {}, using defaults: {}",
					filePath, ex.getMessage());
			return createDefault(defaultManager);
		}
	}

	/**
	 * Persists {@link SkyChatConfig} to {@code config/skychat.json}.
	 */
	public static void save(Path filePath, SkyChatConfig config) {
		if (filePath == null || config == null) {
			return;
		}
		try {
			Path parent = filePath.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			try (Writer writer = Files.newBufferedWriter(filePath, StandardCharsets.UTF_8)) {
				GSON.toJson(ConfigDto.fromConfig(config), writer);
			}
		} catch (IOException ex) {
			SkyChatClient.LOGGER.warn("Failed to save SkyChat config to {}: {}", filePath, ex.getMessage());
		}
	}

	private static SkyChatConfig createDefault(ChatWindowManager manager) {
		SkyChatConfig config = new SkyChatConfig();
		if (manager != null) {
			config.captureFrom(manager);
		}
		return config;
	}

	private static float clamp(float value, float min, float max, float fallback) {
		if (Float.isNaN(value) || Float.isInfinite(value)) {
			return fallback;
		}
		return Math.max(min, Math.min(max, value));
	}

	public static final class WindowConfig {
		public String id;
		public String title;
		public int accentColor;
		public List<String> subscribedChannels;
		public float xRatio;
		public float yRatio;
		public float widthRatio;
		public float heightRatio;
		public float opacity;
		public int fadeTimeoutSeconds;
		public int maxMessages;
		public boolean visible;
		public String displayModeOverride;
		public Float fontScaleOverride;

		public static WindowConfig fromChatWindow(ChatWindow window) {
			WindowConfig dto = new WindowConfig();
			WindowBounds bounds = window.getBounds();
			dto.id = window.getId();
			dto.title = window.getTitle();
			dto.accentColor = window.getAccentColor();
			dto.subscribedChannels = window.getSubscribedChannels().stream()
					.map(Enum::name)
					.sorted()
					.toList();
			dto.xRatio = bounds.xRatio();
			dto.yRatio = bounds.yRatio();
			dto.widthRatio = bounds.widthRatio();
			dto.heightRatio = bounds.heightRatio();
			dto.opacity = window.getOpacity();
			dto.fadeTimeoutSeconds = window.getFadeTimeoutSeconds();
			dto.maxMessages = window.getMaxMessages();
			dto.visible = window.isVisible();
			dto.displayModeOverride = window.getDisplayModeOverride() == null
					? null
					: window.getDisplayModeOverride().name();
			dto.fontScaleOverride = window.getFontScaleOverride();
			return dto;
		}

		public ChatWindow toChatWindow() {
			Set<ChatChannel> channels = EnumSet.noneOf(ChatChannel.class);
			if (subscribedChannels != null) {
				for (String name : subscribedChannels) {
					try {
						if (name != null) {
							channels.add(ChatChannel.valueOf(name));
						}
					} catch (IllegalArgumentException ignored) {
						// Ignore unrecognized channel values
					}
				}
			}

			WindowBounds bounds = new WindowBounds(
					xRatio,
					yRatio,
					widthRatio <= 0.0f ? 0.30f : widthRatio,
					heightRatio <= 0.0f ? 0.28f : heightRatio
			);

			ChatWindow window = new ChatWindow(
					id,
					title == null ? id : title,
					accentColor == 0 ? ChatWindowManager.CUSTOM_WINDOW_ACCENT_COLOR : accentColor,
					channels,
					bounds,
					opacity,
					fadeTimeoutSeconds,
					maxMessages <= 0 ? ChatWindow.DEFAULT_MAX_MESSAGES : maxMessages,
					visible
			);

			if (displayModeOverride != null && !displayModeOverride.isBlank()) {
				try {
					window.setDisplayModeOverride(OverlayDisplayMode.valueOf(displayModeOverride));
				} catch (IllegalArgumentException ignored) {
					// Keep inherit (null)
				}
			}
			if (fontScaleOverride != null) {
				window.setFontScaleOverride(fontScaleOverride);
			}
			return window;
		}
	}

	private static final class ConfigDto {
		Boolean enabled;
		String timestampMode;
		String timestampFormat;
		Integer timeDividerGapMinutes;
		Boolean persistChatHistory;
		Integer maxSavedMessagesPerWindow;
		Integer historyRetentionDays;
		String vanillaChatMode;
		Boolean hideRoutedFromVanilla; // Legacy field fallback
		String overlayDisplayMode;
		Float overlayOpacity;
		Float globalOpacity; // Legacy field fallback
		Float fontScale;
		Float textScale; // Legacy field fallback
		Integer lineSpacing;
		Boolean compactOverlayMode;
		Boolean hideInDebugScreen;
		Boolean showInContainerScreens;
		Boolean hideChannelPrefix;
		Boolean hidePlayerRanks;
		Boolean hideGuildRanks;
		Integer defaultFadeTimeoutSeconds;
		List<WindowConfig> windows;

		static ConfigDto fromConfig(SkyChatConfig config) {
			ConfigDto dto = new ConfigDto();
			dto.enabled = config.isEnabled();
			dto.timestampMode = config.getTimestampMode().name();
			dto.timestampFormat = config.getTimestampFormat().name();
			dto.timeDividerGapMinutes = config.getTimeDividerGapMinutes();
			dto.persistChatHistory = config.isPersistChatHistory();
			dto.maxSavedMessagesPerWindow = config.getMaxSavedMessagesPerWindow();
			dto.historyRetentionDays = config.getHistoryRetentionDays();
			dto.vanillaChatMode = config.getVanillaChatMode().name();
			dto.overlayDisplayMode = config.getOverlayDisplayMode().name();
			dto.overlayOpacity = config.getOverlayOpacity();
			dto.fontScale = config.getFontScale();
			dto.lineSpacing = config.getLineSpacing();
			dto.compactOverlayMode = config.isCompactOverlayMode();
			dto.hideInDebugScreen = config.isHideInDebugScreen();
			dto.showInContainerScreens = config.isShowInContainerScreens();
			dto.hideChannelPrefix = config.isHideChannelPrefix();
			dto.hidePlayerRanks = config.isHidePlayerRanks();
			dto.hideGuildRanks = config.isHideGuildRanks();
			dto.defaultFadeTimeoutSeconds = config.getDefaultFadeTimeoutSeconds();
			dto.windows = config.getWindows();
			return dto;
		}

		SkyChatConfig toConfig() {
			SkyChatConfig config = new SkyChatConfig();
			config.setEnabled(enabled == null || enabled);
			if (timestampMode != null) {
				try {
					config.setTimestampMode(TimestampDisplayMode.valueOf(timestampMode));
				} catch (IllegalArgumentException ignored) {
					config.setTimestampMode(TimestampDisplayMode.GROUPED_DIVIDER);
				}
			}
			if (timestampFormat != null) {
				try {
					config.setTimestampFormat(TimestampFormat.valueOf(timestampFormat));
				} catch (IllegalArgumentException ignored) {
					config.setTimestampFormat(TimestampFormat.SHORT);
				}
			}
			if (timeDividerGapMinutes != null) {
				config.setTimeDividerGapMinutes(timeDividerGapMinutes);
			}
			config.setPersistChatHistory(persistChatHistory == null || persistChatHistory);
			if (maxSavedMessagesPerWindow != null) {
				config.setMaxSavedMessagesPerWindow(maxSavedMessagesPerWindow);
			}
			if (historyRetentionDays != null) {
				config.setHistoryRetentionDays(historyRetentionDays);
			}
			if (vanillaChatMode != null) {
				try {
					config.setVanillaChatMode(VanillaChatMode.valueOf(vanillaChatMode));
				} catch (IllegalArgumentException ignored) {
					config.setVanillaChatMode(VanillaChatMode.HIDE_ROUTED_ONLY);
				}
			} else if (hideRoutedFromVanilla != null) {
				config.setHideRoutedFromVanilla(hideRoutedFromVanilla);
			}
			if (overlayDisplayMode != null) {
				try {
					config.setOverlayDisplayMode(OverlayDisplayMode.valueOf(overlayDisplayMode));
				} catch (IllegalArgumentException ignored) {
					config.setOverlayDisplayMode(OverlayDisplayMode.AUTO_FADE);
				}
			}
			if (overlayOpacity != null) {
				config.setOverlayOpacity(overlayOpacity);
			} else if (globalOpacity != null) {
				config.setOverlayOpacity(globalOpacity);
			}
			if (fontScale != null) {
				config.setFontScale(fontScale);
			} else if (textScale != null) {
				config.setFontScale(textScale);
			}
			if (lineSpacing != null) {
				config.setLineSpacing(lineSpacing);
			}
			config.setCompactOverlayMode(Boolean.TRUE.equals(compactOverlayMode));
			config.setHideInDebugScreen(hideInDebugScreen == null || hideInDebugScreen);
			config.setShowInContainerScreens(Boolean.TRUE.equals(showInContainerScreens));
			config.setHideChannelPrefix(Boolean.TRUE.equals(hideChannelPrefix));
			config.setHidePlayerRanks(Boolean.TRUE.equals(hidePlayerRanks));
			config.setHideGuildRanks(Boolean.TRUE.equals(hideGuildRanks));
			if (defaultFadeTimeoutSeconds != null) {
				config.setDefaultFadeTimeoutSeconds(defaultFadeTimeoutSeconds);
			}
			config.setWindows(windows == null ? new ArrayList<>() : windows);
			return config;
		}
	}
}
