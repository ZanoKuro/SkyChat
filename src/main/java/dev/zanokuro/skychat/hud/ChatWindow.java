package dev.zanokuro.skychat.hud;

import dev.zanokuro.skychat.config.SkyChatConfig;
import dev.zanokuro.skychat.model.ChatChannel;
import dev.zanokuro.skychat.model.ChatMessage;
import dev.zanokuro.skychat.model.OverlayDisplayMode;
import dev.zanokuro.skychat.model.WindowBounds;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Represents a single independent messenger-style chat HUD window with bounded message storage,
 * normalized screen bounds, smooth fade-out state, and independent scroll tracking.
 */
public final class ChatWindow {

	public static final int DEFAULT_MAX_MESSAGES = 100;
	public static final int DEFAULT_FADE_TIMEOUT_SECONDS = 10;
	public static final float DEFAULT_OPACITY = 0.85f;
	public static final long FADE_DURATION_MILLIS = 1_500L;

	private final String id;
	private String title;
	private int accentColor;
	private final EnumSet<ChatChannel> subscribedChannels;
	private WindowBounds bounds;
	private float opacity;
	private int fadeTimeoutSeconds;
	private int maxMessages;
	private boolean visible;
	private OverlayDisplayMode displayModeOverride;
	private Float fontScaleOverride;

	private final Deque<ChatMessage> messages;
	private long lastActivityMillis;
	private int scrollLineOffset;
	private long contentVersion;

	public ChatWindow(
			String id,
			String title,
			int accentColor,
			Set<ChatChannel> subscribedChannels,
			WindowBounds bounds
	) {
		this(
				id,
				title,
				accentColor,
				subscribedChannels,
				bounds,
				DEFAULT_OPACITY,
				DEFAULT_FADE_TIMEOUT_SECONDS,
				DEFAULT_MAX_MESSAGES,
				true
		);
	}

	public ChatWindow(
			String id,
			String title,
			int accentColor,
			Set<ChatChannel> subscribedChannels,
			WindowBounds bounds,
			float opacity,
			int fadeTimeoutSeconds,
			int maxMessages,
			boolean visible
	) {
		this.id = Objects.requireNonNull(id, "id must not be null");
		if (id.isBlank()) {
			throw new IllegalArgumentException("id must not be blank");
		}
		this.title = Objects.requireNonNull(title, "title must not be null");
		this.accentColor = accentColor;
		this.subscribedChannels = subscribedChannels == null || subscribedChannels.isEmpty()
				? EnumSet.noneOf(ChatChannel.class)
				: EnumSet.copyOf(subscribedChannels);
		this.bounds = Objects.requireNonNull(bounds, "bounds must not be null");
		this.opacity = clampOpacity(opacity);
		this.fadeTimeoutSeconds = Math.max(0, fadeTimeoutSeconds);
		this.maxMessages = Math.max(1, maxMessages);
		this.visible = visible;
		this.messages = new ArrayDeque<>(this.maxMessages);
		this.lastActivityMillis = 0L;
		this.scrollLineOffset = 0;
		this.contentVersion = 0L;
	}

	public String getId() {
		return id;
	}

	public String getTitle() {
		return title;
	}

	public void setTitle(String title) {
		this.title = Objects.requireNonNull(title, "title must not be null");
	}

	public int getAccentColor() {
		return accentColor;
	}

	public void setAccentColor(int accentColor) {
		this.accentColor = accentColor;
	}

	public Set<ChatChannel> getSubscribedChannels() {
		return Collections.unmodifiableSet(subscribedChannels);
	}

	public void setSubscribedChannels(Set<ChatChannel> channels) {
		this.subscribedChannels.clear();
		if (channels != null) {
			this.subscribedChannels.addAll(channels);
		}
	}

	public boolean subscribesTo(ChatChannel channel) {
		return channel != null && subscribedChannels.contains(channel);
	}

	public WindowBounds getBounds() {
		return bounds;
	}

	public void setBounds(WindowBounds bounds) {
		this.bounds = Objects.requireNonNull(bounds, "bounds must not be null");
	}

	public float getOpacity() {
		return opacity;
	}

	public void setOpacity(float opacity) {
		this.opacity = clampOpacity(opacity);
	}

	public int getFadeTimeoutSeconds() {
		return fadeTimeoutSeconds;
	}

	public void setFadeTimeoutSeconds(int fadeTimeoutSeconds) {
		this.fadeTimeoutSeconds = Math.max(0, fadeTimeoutSeconds);
	}

	public int getMaxMessages() {
		return maxMessages;
	}

	public void setMaxMessages(int maxMessages) {
		this.maxMessages = Math.max(1, maxMessages);
		boolean evicted = false;
		while (messages.size() > this.maxMessages) {
			messages.removeFirst();
			evicted = true;
		}
		if (evicted) {
			contentVersion++;
		}
	}

	public boolean isVisible() {
		return visible;
	}

	public void setVisible(boolean visible) {
		this.visible = visible;
	}

	/**
	 * Optional per-window override for {@link OverlayDisplayMode}; {@code null} inherits the global mode.
	 */
	public OverlayDisplayMode getDisplayModeOverride() {
		return displayModeOverride;
	}

	public void setDisplayModeOverride(OverlayDisplayMode displayModeOverride) {
		this.displayModeOverride = displayModeOverride;
	}

	public OverlayDisplayMode resolveDisplayMode(OverlayDisplayMode globalMode) {
		if (displayModeOverride != null) {
			return displayModeOverride;
		}
		return globalMode == null ? OverlayDisplayMode.AUTO_FADE : globalMode;
	}

	/**
	 * Optional per-window font scale override ({@code 0.50f - 2.00f}); {@code null} inherits global {@code fontScale}.
	 */
	public Float getFontScaleOverride() {
		return fontScaleOverride;
	}

	/**
	 * Sets or clears this window's per-window font scale override, bumping {@code contentVersion}
	 * when changed so cached wrapped lines re-wrap cleanly once.
	 */
	public void setFontScaleOverride(Float fontScaleOverride) {
		Float normalized = fontScaleOverride == null ? null : SkyChatConfig.clampFontScale(fontScaleOverride);
		if (!Objects.equals(this.fontScaleOverride, normalized)) {
			this.fontScaleOverride = normalized;
			this.contentVersion++;
		}
	}

	/**
	 * Resolves the effective font scale for this window, falling back to {@code globalFontScale}.
	 */
	public float resolveFontScale(float globalFontScale) {
		return fontScaleOverride != null ? fontScaleOverride : SkyChatConfig.clampFontScale(globalFontScale);
	}

	/**
	 * Appends a live message to this window, enforcing the bounded {@link ArrayDeque} capacity
	 * and waking the window's fade timer.
	 */
	public void addMessage(ChatMessage message, long nowMillis) {
		if (message == null) {
			return;
		}
		while (messages.size() >= maxMessages) {
			messages.removeFirst();
		}
		messages.addLast(message);
		lastActivityMillis = nowMillis;
		contentVersion++;
	}

	/**
	 * Prepends historical messages restored from disk ahead of any messages already received
	 * in the current session, bounded at {@code maxMessages}, without waking the fade timer.
	 */
	public void prependHistoricalMessages(List<ChatMessage> history) {
		if (history == null || history.isEmpty()) {
			return;
		}
		List<ChatMessage> combined = new ArrayList<>(history.size() + messages.size());
		for (ChatMessage msg : history) {
			if (msg != null) {
				combined.add(msg.fromPreviousSession() ? msg : msg.asPreviousSession());
			}
		}
		combined.addAll(messages);

		int start = Math.max(0, combined.size() - maxMessages);
		messages.clear();
		for (int i = start; i < combined.size(); i++) {
			messages.addLast(combined.get(i));
		}
		contentVersion++;
	}

	/**
	 * Returns an unmodifiable snapshot of stored messages ordered oldest to newest.
	 */
	public List<ChatMessage> getMessages() {
		return Collections.unmodifiableList(new ArrayList<>(messages));
	}

	public int getMessageCount() {
		return messages.size();
	}

	public boolean isEmpty() {
		return messages.isEmpty();
	}

	public void clearMessages() {
		if (!messages.isEmpty()) {
			messages.clear();
			scrollLineOffset = 0;
			contentVersion++;
		}
	}

	/**
	 * Updates local reactions on the stored {@link ChatMessage} matching {@code messageId}
	 * and bumps {@code contentVersion} so reaction pills re-layout cleanly.
	 *
	 * @return {@code true} if the message was present in this window and updated
	 */
	public boolean updateMessageReactions(UUID messageId, Map<String, Integer> updatedReactions) {
		if (messageId == null || messages.isEmpty()) {
			return false;
		}
		boolean found = false;
		List<ChatMessage> rebuilt = new ArrayList<>(messages.size());
		for (ChatMessage msg : messages) {
			if (msg.messageId().equals(messageId)) {
				rebuilt.add(msg.withReactions(updatedReactions));
				found = true;
			} else {
				rebuilt.add(msg);
			}
		}
		if (found) {
			messages.clear();
			messages.addAll(rebuilt);
			contentVersion++;
		}
		return found;
	}

	public long getLastActivityMillis() {
		return lastActivityMillis;
	}

	public void markActive(long nowMillis) {
		this.lastActivityMillis = nowMillis;
	}

	/**
	 * Monotonically increasing version bumped whenever messages are added, evicted, or cleared.
	 * Used by the HUD renderer to avoid re-wrapping unchanged lines on every frame.
	 */
	public long getContentVersion() {
		return contentVersion;
	}

	public int getScrollLineOffset() {
		return scrollLineOffset;
	}

	/**
	 * Adjusts the upward scroll offset (in wrapped lines) clamped to {@code [0, maxOffset]}.
	 */
	public void scrollLines(int deltaLines, int maxOffset) {
		int clampedMax = Math.max(0, maxOffset);
		scrollLineOffset = Math.max(0, Math.min(clampedMax, scrollLineOffset + deltaLines));
	}

	public void clampScrollOffset(int maxOffset) {
		int clampedMax = Math.max(0, maxOffset);
		if (scrollLineOffset > clampedMax) {
			scrollLineOffset = clampedMax;
		} else if (scrollLineOffset < 0) {
			scrollLineOffset = 0;
		}
	}

	public void resetScroll() {
		scrollLineOffset = 0;
	}

	/**
	 * Computes the smooth visibility fade factor in {@code [0.0f, 1.0f]} using default {@link OverlayDisplayMode#AUTO_FADE}.
	 */
	public float computeFadeAlpha(long nowMillis, boolean chatOpen) {
		return computeFadeAlpha(nowMillis, chatOpen, OverlayDisplayMode.AUTO_FADE);
	}

	/**
	 * Computes the visibility alpha in {@code [0.0f, 1.0f]} respecting this window's visibility toggle
	 * and effective {@link OverlayDisplayMode} ({@code AUTO_FADE}, {@code ALWAYS_VISIBLE}, or {@code CHAT_OPEN_ONLY}).
	 */
	public float computeFadeAlpha(long nowMillis, boolean chatOpen, OverlayDisplayMode globalMode) {
		if (!visible) {
			return 0.0f;
		}
		OverlayDisplayMode effectiveMode = resolveDisplayMode(globalMode);
		return switch (effectiveMode) {
			case ALWAYS_VISIBLE -> 1.0f;
			case CHAT_OPEN_ONLY -> chatOpen ? 1.0f : 0.0f;
			case AUTO_FADE -> {
				if (chatOpen) {
					yield 1.0f;
				}
				if (messages.isEmpty()) {
					yield 0.0f;
				}
				if (fadeTimeoutSeconds <= 0) {
					yield 1.0f;
				}
				long elapsedMillis = Math.max(0L, nowMillis - lastActivityMillis);
				long timeoutMillis = fadeTimeoutSeconds * 1_000L;
				if (elapsedMillis <= timeoutMillis) {
					yield 1.0f;
				}
				long fadeElapsed = elapsedMillis - timeoutMillis;
				if (fadeElapsed >= FADE_DURATION_MILLIS) {
					yield 0.0f;
				}
				yield 1.0f - ((float) fadeElapsed / (float) FADE_DURATION_MILLIS);
			}
		};
	}

	private static float clampOpacity(float opacity) {
		if (Float.isNaN(opacity)) {
			return DEFAULT_OPACITY;
		}
		return Math.max(0.0f, Math.min(1.0f, opacity));
	}
}
