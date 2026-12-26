package dev.zanokuro.skychat.hud;

import dev.zanokuro.skychat.config.ChatHistoryStorage;
import dev.zanokuro.skychat.config.SkyChatConfig;
import dev.zanokuro.skychat.model.ChatChannel;
import dev.zanokuro.skychat.model.ChatMessage;
import dev.zanokuro.skychat.model.CompactFormatOptions;
import dev.zanokuro.skychat.model.OverlayDisplayMode;
import dev.zanokuro.skychat.model.TimestampDisplayMode;
import dev.zanokuro.skychat.model.TimestampFormat;
import dev.zanokuro.skychat.model.VanillaChatMode;
import dev.zanokuro.skychat.model.WindowBounds;
import dev.zanokuro.skychat.parser.TimeDividerPlanner;

import java.time.Clock;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Manages all independent {@link ChatWindow} instances, default corner layouts,
 * visibility controls, overlay settings, message routing, and vanilla chat suppression behavior.
 */
public final class ChatWindowManager {

	public static final String GUILD_WINDOW_ID = "guild_window";
	public static final String PARTY_COOP_WINDOW_ID = "party_coop_window";
	public static final String DM_WINDOW_ID = "dm_window";
	public static final String DROPS_WINDOW_ID = "drops_window";
	public static final int CUSTOM_WINDOW_ACCENT_COLOR = 0xFFF59E0B;

	private final List<ChatWindow> windows;
	private final Clock clock;

	private boolean hudEnabled = true;
	private TimestampDisplayMode timestampMode = TimestampDisplayMode.GROUPED_DIVIDER;
	private TimestampFormat timestampFormat = TimestampFormat.SHORT;
	private int timeDividerGapMinutes = TimeDividerPlanner.DEFAULT_GAP_MINUTES;
	private boolean persistChatHistory = true;
	private int maxSavedMessagesPerWindow = ChatHistoryStorage.DEFAULT_MAX_SAVED_MESSAGES;
	private int historyRetentionDays = ChatHistoryStorage.DEFAULT_RETENTION_DAYS;
	private VanillaChatMode vanillaChatMode;
	private OverlayDisplayMode overlayDisplayMode = OverlayDisplayMode.AUTO_FADE;
	private float overlayOpacity = ChatWindow.DEFAULT_OPACITY;
	private float fontScale = 1.00f;
	private int lineSpacing = SkyChatConfig.DEFAULT_LINE_SPACING;
	private boolean compactOverlayMode = false;
	private boolean hideInDebugScreen = true;
	private boolean showInContainerScreens = false;
	private boolean hideChannelPrefix = false;
	private boolean hidePlayerRanks = false;
	private boolean hideGuildRanks = false;
	private long layoutConfigVersion = 0L;
	private Consumer<ChatWindow> onWindowChanged;

	public ChatWindowManager() {
		this(Clock.systemDefaultZone(), true);
	}

	public ChatWindowManager(Clock clock, boolean hideRoutedFromVanilla) {
		this.clock = Objects.requireNonNull(clock, "clock must not be null");
		this.vanillaChatMode = hideRoutedFromVanilla
				? VanillaChatMode.HIDE_ROUTED_ONLY
				: VanillaChatMode.KEEP_ALL;
		this.windows = new ArrayList<>();
		loadDefaultWindows();
	}

	/**
	 * Resets windows to the 3 default corner windows:
	 * <ul>
	 *   <li>{@code Guild} (top-right): Guild &amp; Officer channels</li>
	 *   <li>{@code Party & Co-op} (top-left): Party &amp; Co-op channels</li>
	 *   <li>{@code DM} (bottom-right): Direct messages</li>
	 * </ul>
	 */
	public void loadDefaultWindows() {
		windows.clear();
		windows.add(new ChatWindow(
				GUILD_WINDOW_ID,
				"Guild",
				ChatChannel.GUILD.accentColor(),
				Set.of(ChatChannel.GUILD, ChatChannel.OFFICER),
				new WindowBounds(0.68f, 0.02f, 0.30f, 0.28f)
		));
		windows.add(new ChatWindow(
				PARTY_COOP_WINDOW_ID,
				"Party & Co-op",
				ChatChannel.PARTY.accentColor(),
				Set.of(ChatChannel.PARTY, ChatChannel.COOP),
				new WindowBounds(0.02f, 0.02f, 0.30f, 0.28f)
		));
		windows.add(new ChatWindow(
				DM_WINDOW_ID,
				"DM",
				ChatChannel.DM.accentColor(),
				Set.of(ChatChannel.DM),
				new WindowBounds(0.68f, 0.68f, 0.30f, 0.28f)
		));
		layoutConfigVersion++;
	}

	public List<ChatWindow> getWindows() {
		return Collections.unmodifiableList(windows);
	}

	public Optional<ChatWindow> getWindow(String id) {
		if (id == null || id.isBlank()) {
			return Optional.empty();
		}
		for (ChatWindow window : windows) {
			if (window.getId().equals(id)) {
				return Optional.of(window);
			}
		}
		return Optional.empty();
	}

	/**
	 * Finds the topmost visible window containing the given screen-space mouse coordinates.
	 */
	public Optional<ChatWindow> getWindowAt(double mouseX, double mouseY, int screenWidth, int screenHeight) {
		if (!hudEnabled) {
			return Optional.empty();
		}
		for (int i = windows.size() - 1; i >= 0; i--) {
			ChatWindow window = windows.get(i);
			if (window.isVisible() && window.getBounds().contains(mouseX, mouseY, screenWidth, screenHeight)) {
				return Optional.of(window);
			}
		}
		return Optional.empty();
	}

	public void addWindow(ChatWindow window) {
		Objects.requireNonNull(window, "window must not be null");
		removeWindow(window.getId());
		windows.add(window);
		layoutConfigVersion++;
	}

	public boolean removeWindow(String id) {
		if (id == null) {
			return false;
		}
		boolean removed = windows.removeIf(w -> w.getId().equals(id));
		if (removed) {
			layoutConfigVersion++;
		}
		return removed;
	}

	/**
	 * Routes a parsed {@link ChatMessage} to every window subscribed to its {@link ChatChannel}.
	 *
	 * @return {@code true} if at least one visible window accepted the message
	 */
	public boolean routeMessage(ChatMessage message) {
		if (message == null) {
			return false;
		}
		long nowMillis = clock.millis();
		boolean routed = false;
		for (ChatWindow window : windows) {
			if (window.subscribesTo(message.channel())) {
				window.addMessage(message, nowMillis);
				notifyWindowChanged(window);
				if (window.isVisible()) {
					routed = true;
				}
			}
		}
		return routed;
	}

	/**
	 * Routes a parsed {@link ChatMessage} directly into a specific window by ID
	 * (used by custom filter rules targeting dedicated windows). If no window matches
	 * the given ID (or display title), automatically creates a dedicated gold-accented
	 * custom window so routed/copied messages are immediately visible.
	 *
	 * @return {@code true} if the target window received the message and is visible
	 */
	public boolean routeToWindow(String windowId, ChatMessage message) {
		if (message == null || windowId == null || windowId.isBlank()) {
			return false;
		}
		ChatWindow target = getOrCreateTargetWindow(windowId);
		target.addMessage(message, clock.millis());
		notifyWindowChanged(target);
		return target.isVisible();
	}

	/**
	 * Finds an existing window by ID (or case-insensitive title), or creates a custom
	 * gold-accented window on demand for filter routing targets such as {@code drops_window} ("Drops").
	 */
	public ChatWindow getOrCreateTargetWindow(String windowIdOrTitle) {
		Optional<ChatWindow> byId = getWindow(windowIdOrTitle);
		if (byId.isPresent()) {
			return byId.get();
		}
		for (ChatWindow existing : windows) {
			if (existing.getTitle().equalsIgnoreCase(windowIdOrTitle)) {
				return existing;
			}
		}

		String normalizedId = windowIdOrTitle.trim();
		String title = DROPS_WINDOW_ID.equalsIgnoreCase(normalizedId) || "Drops".equalsIgnoreCase(normalizedId)
				? "Drops"
				: normalizedId;
		String id = "Drops".equalsIgnoreCase(normalizedId) ? DROPS_WINDOW_ID : normalizedId;

		ChatWindow custom = new ChatWindow(
				id,
				title,
				CUSTOM_WINDOW_ACCENT_COLOR,
				Set.of(),
				new WindowBounds(0.02f, 0.34f, 0.30f, 0.24f)
		);
		windows.add(custom);
		layoutConfigVersion++;
		return custom;
	}

	// --- Global Visibility & Overlay Settings ---

	public boolean isHudEnabled() {
		return hudEnabled;
	}

	public void setHudEnabled(boolean hudEnabled) {
		this.hudEnabled = hudEnabled;
	}

	public boolean toggleHudEnabled() {
		this.hudEnabled = !this.hudEnabled;
		return this.hudEnabled;
	}

	public VanillaChatMode getVanillaChatMode() {
		return vanillaChatMode;
	}

	public void setVanillaChatMode(VanillaChatMode vanillaChatMode) {
		this.vanillaChatMode = vanillaChatMode == null ? VanillaChatMode.HIDE_ROUTED_ONLY : vanillaChatMode;
	}

	public boolean isHideRoutedFromVanilla() {
		return vanillaChatMode != VanillaChatMode.KEEP_ALL;
	}

	public void setHideRoutedFromVanilla(boolean hideRoutedFromVanilla) {
		this.vanillaChatMode = hideRoutedFromVanilla
				? VanillaChatMode.HIDE_ROUTED_ONLY
				: VanillaChatMode.KEEP_ALL;
	}

	/**
	 * Determines whether vanilla {@code ChatComponent} should accept an incoming message,
	 * respecting both the global SkyChat toggle and {@link VanillaChatMode}.
	 */
	public boolean shouldAllowVanilla(boolean wasRouted) {
		if (!hudEnabled) {
			return true;
		}
		return switch (vanillaChatMode) {
			case KEEP_ALL -> true;
			case HIDE_ROUTED_ONLY -> !wasRouted;
			case HIDE_ALL -> false;
		};
	}

	/**
	 * Returns {@code true} when the vanilla chat HUD element itself should be hidden completely.
	 */
	public boolean shouldHideVanillaChatBox() {
		return hudEnabled && vanillaChatMode == VanillaChatMode.HIDE_ALL;
	}

	public OverlayDisplayMode getOverlayDisplayMode() {
		return overlayDisplayMode;
	}

	public void setOverlayDisplayMode(OverlayDisplayMode overlayDisplayMode) {
		this.overlayDisplayMode = overlayDisplayMode == null ? OverlayDisplayMode.AUTO_FADE : overlayDisplayMode;
	}

	public float getOverlayOpacity() {
		return overlayOpacity;
	}

	public void setOverlayOpacity(float overlayOpacity) {
		if (!Float.isNaN(overlayOpacity) && !Float.isInfinite(overlayOpacity)) {
			this.overlayOpacity = Math.max(0.0f, Math.min(1.0f, overlayOpacity));
		}
	}

	public float getFontScale() {
		return fontScale;
	}

	public void setFontScale(float fontScale) {
		if (Float.isNaN(fontScale) || Float.isInfinite(fontScale)) {
			return;
		}
		float clamped = SkyChatConfig.clampFontScale(fontScale);
		if (Float.compare(this.fontScale, clamped) != 0) {
			this.fontScale = clamped;
			this.layoutConfigVersion++;
		}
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
		int clamped = SkyChatConfig.clampLineSpacing(lineSpacing);
		if (this.lineSpacing != clamped) {
			this.lineSpacing = clamped;
			this.layoutConfigVersion++;
		}
	}

	public boolean isCompactOverlayMode() {
		return compactOverlayMode;
	}

	public void setCompactOverlayMode(boolean compactOverlayMode) {
		if (this.compactOverlayMode != compactOverlayMode) {
			this.compactOverlayMode = compactOverlayMode;
			this.layoutConfigVersion++;
		}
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
		if (this.hideChannelPrefix != hideChannelPrefix) {
			this.hideChannelPrefix = hideChannelPrefix;
			this.layoutConfigVersion++;
		}
	}

	public boolean isHidePlayerRanks() {
		return hidePlayerRanks;
	}

	public void setHidePlayerRanks(boolean hidePlayerRanks) {
		if (this.hidePlayerRanks != hidePlayerRanks) {
			this.hidePlayerRanks = hidePlayerRanks;
			this.layoutConfigVersion++;
		}
	}

	public boolean isHideGuildRanks() {
		return hideGuildRanks;
	}

	public void setHideGuildRanks(boolean hideGuildRanks) {
		if (this.hideGuildRanks != hideGuildRanks) {
			this.hideGuildRanks = hideGuildRanks;
			this.layoutConfigVersion++;
		}
	}

	public CompactFormatOptions getCompactFormatOptions() {
		return new CompactFormatOptions(hideChannelPrefix, hidePlayerRanks, hideGuildRanks);
	}

	public TimestampDisplayMode getTimestampMode() {
		return timestampMode;
	}

	public void setTimestampMode(TimestampDisplayMode timestampMode) {
		TimestampDisplayMode safe = timestampMode == null ? TimestampDisplayMode.GROUPED_DIVIDER : timestampMode;
		if (this.timestampMode != safe) {
			this.timestampMode = safe;
			this.layoutConfigVersion++;
		}
	}

	public TimestampFormat getTimestampFormat() {
		return timestampFormat;
	}

	public void setTimestampFormat(TimestampFormat timestampFormat) {
		TimestampFormat safe = timestampFormat == null ? TimestampFormat.SHORT : timestampFormat;
		if (this.timestampFormat != safe) {
			this.timestampFormat = safe;
			this.layoutConfigVersion++;
		}
	}

	public int getTimeDividerGapMinutes() {
		return timeDividerGapMinutes;
	}

	public void setTimeDividerGapMinutes(int timeDividerGapMinutes) {
		int clamped = TimeDividerPlanner.clampGapMinutes(timeDividerGapMinutes);
		if (this.timeDividerGapMinutes != clamped) {
			this.timeDividerGapMinutes = clamped;
			this.layoutConfigVersion++;
		}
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

	public void setOnWindowChanged(Consumer<ChatWindow> onWindowChanged) {
		this.onWindowChanged = onWindowChanged;
	}

	public ZoneId getZoneId() {
		return clock.getZone();
	}

	private void notifyWindowChanged(ChatWindow window) {
		if (onWindowChanged != null && window != null) {
			onWindowChanged.accept(window);
		}
	}

	/**
	 * Incremented whenever layout-affecting overlay settings ({@code textScale}, {@code compactOverlayMode})
	 * change so the HUD renderer invalidates and re-wraps cached lines cleanly without per-frame allocation.
	 */
	public long getLayoutConfigVersion() {
		return layoutConfigVersion;
	}

	public void clearAllMessages() {
		for (ChatWindow window : windows) {
			window.clearMessages();
		}
	}

	/**
	 * Propagates updated local reactions for {@code messageId} to every window containing that message.
	 */
	public boolean updateMessageReactions(UUID messageId, Map<String, Integer> updatedReactions) {
		if (messageId == null) {
			return false;
		}
		boolean updatedAny = false;
		for (ChatWindow window : windows) {
			if (window.updateMessageReactions(messageId, updatedReactions)) {
				notifyWindowChanged(window);
				updatedAny = true;
			}
		}
		return updatedAny;
	}

	public long nowMillis() {
		return clock.millis();
	}
}
