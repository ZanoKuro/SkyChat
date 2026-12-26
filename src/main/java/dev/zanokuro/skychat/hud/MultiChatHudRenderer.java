package dev.zanokuro.skychat.hud;

import dev.zanokuro.skychat.emoji.EmojiRegistry;
import dev.zanokuro.skychat.emoji.LocalReactionProvider;
import dev.zanokuro.skychat.emoji.ReactionSyncProvider;
import dev.zanokuro.skychat.model.ChatMessage;
import dev.zanokuro.skychat.model.CompactFormatOptions;
import dev.zanokuro.skychat.model.OverlayDisplayMode;
import dev.zanokuro.skychat.model.TimestampDisplayMode;
import dev.zanokuro.skychat.model.TimestampFormat;
import dev.zanokuro.skychat.model.WindowBounds;
import dev.zanokuro.skychat.parser.CompactTextFormatter;
import dev.zanokuro.skychat.parser.TimeDividerPlanner;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Renders all visible {@link ChatWindow} instances in a messenger-style HUD with
 * channel accent bars, strict scissor clipping, smooth fade-out, configurable overlay modes,
 * compact mode, font scaling, cached wrapped lines (zero per-frame calls to {@link Font#split}),
 * reaction pills, and a floating quick-react bar.
 */
public final class MultiChatHudRenderer implements HudElement {

	public static final int PANEL_BG_RGB = 0x121418;
	public static final int PANEL_BG_BASE_ALPHA = 0xAA;
	public static final int HEADER_BG_RGB = 0x0D0F13;
	public static final int HEADER_BG_BASE_ALPHA = 0xCC;
	public static final int BORDER_RGB = 0xFFFFFF;
	public static final int BORDER_BASE_ALPHA = 0x33;
	public static final int DIVIDER_BASE_ALPHA = 0x24;

	public static final int ACCENT_BAR_WIDTH = 3;
	public static final int HEADER_HEIGHT = 14;
	public static final int PADDING_X = 6;
	public static final int PADDING_Y = 4;
	public static final int LINE_SPACING = 2;
	public static final int MIN_RENDERABLE_ALPHA = 8;

	private static final int QUICK_REACT_BTN_W = 18;
	private static final int QUICK_REACT_BAR_H = 16;
	private static final int QUICK_REACT_PAD = 3;
	private static final float TIME_DIVIDER_RELATIVE_SCALE = 0.85f;

	private static final Component EMPTY_PLACEHOLDER = Component.literal("No messages yet");

	private final ChatWindowManager windowManager;
	private final ReactionSyncProvider reactionProvider;
	private final Map<String, WindowLineCache> lineCaches = new HashMap<>();
	private long lastObservedLayoutConfigVersion = -1L;

	// Active floating quick-react bar state while ChatScreen is open
	private QuickReactBarState activeQuickReactBar;

	// Cached hover tooltip wrap result to avoid calling Font#split per frame while hovering
	private Component cachedHoverText;
	private int cachedHoverMaxWidth;
	private List<FormattedCharSequence> cachedHoverLines = List.of();

	public MultiChatHudRenderer(ChatWindowManager windowManager) {
		this(windowManager, new LocalReactionProvider());
	}

	public MultiChatHudRenderer(ChatWindowManager windowManager, ReactionSyncProvider reactionProvider) {
		this.windowManager = Objects.requireNonNull(windowManager, "windowManager must not be null");
		this.reactionProvider = Objects.requireNonNull(reactionProvider, "reactionProvider must not be null");
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft client = Minecraft.getInstance();
		if (!canRenderLiveHud(client)) {
			return;
		}
		Screen currentScreen = client.gui != null ? client.gui.screen() : null;
		// Avoid drawing live HUD behind HudEditScreen (renders preview windows)
		if (currentScreen instanceof HudEditScreen) {
			return;
		}
		// When showInContainerScreens is enabled, container overlays render on top via ScreenEvents.afterExtract
		if (currentScreen instanceof AbstractContainerScreen<?> && windowManager.isShowInContainerScreens()) {
			return;
		}

		renderAllWindows(graphics, client.font, currentScreen instanceof ChatScreen);
	}

	/**
	 * Renders SkyChat HUD windows on top of inventory/chest/AH/Bazaar container screens
	 * when {@code showInContainerScreens} is enabled.
	 */
	public void renderForContainerScreen(GuiGraphicsExtractor graphics, Screen screen) {
		if (!windowManager.isShowInContainerScreens() || !(screen instanceof AbstractContainerScreen<?>)) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		if (!canRenderLiveHud(client)) {
			return;
		}
		renderAllWindows(graphics, client.font, false);
	}

	private boolean canRenderLiveHud(Minecraft client) {
		if (!windowManager.isHudEnabled()) {
			activeQuickReactBar = null;
			return false;
		}
		if (client == null || client.font == null || client.level == null) {
			return false;
		}
		if (windowManager.isHideInDebugScreen()
				&& client.getDebugOverlay() != null
				&& client.getDebugOverlay().showDebugScreen()) {
			return false;
		}
		return true;
	}

	private void renderAllWindows(GuiGraphicsExtractor graphics, Font font, boolean chatOpen) {
		int screenWidth = graphics.guiWidth();
		int screenHeight = graphics.guiHeight();
		if (screenWidth <= 0 || screenHeight <= 0) {
			return;
		}

		syncLayoutConfigVersion();

		if (!chatOpen) {
			activeQuickReactBar = null;
			cachedHoverText = null;
			cachedHoverLines = List.of();
		}

		List<ChatWindow> windows = windowManager.getWindows();
		if (lineCaches.size() > windows.size() + 8) {
			lineCaches.clear();
		}
		long nowMillis = windowManager.nowMillis();

		for (ChatWindow window : windows) {
			renderWindow(graphics, font, window, screenWidth, screenHeight, nowMillis, chatOpen, false);
		}
	}

	/**
	 * Renders a single {@link ChatWindow}. Reused by both live HUD rendering and interactive editors.
	 */
	public void renderWindow(
			GuiGraphicsExtractor graphics,
			Font font,
			ChatWindow window,
			int screenWidth,
			int screenHeight,
			long nowMillis,
			boolean chatOpen,
			boolean forceVisible
	) {
		if (window == null || (!forceVisible && !window.isVisible())) {
			return;
		}

		syncLayoutConfigVersion();

		OverlayDisplayMode globalMode = windowManager.getOverlayDisplayMode();
		float fadeAlpha = forceVisible ? 1.0f : window.computeFadeAlpha(nowMillis, chatOpen, globalMode);
		if (fadeAlpha <= 0.01f) {
			return;
		}

		WindowBounds bounds = window.getBounds();
		int x = bounds.pixelX(screenWidth);
		int y = bounds.pixelY(screenHeight);
		int width = bounds.pixelWidth(screenWidth);
		int height = bounds.pixelHeight(screenHeight);

		boolean compact = windowManager.isCompactOverlayMode() && !chatOpen && !forceVisible;
		int effectiveHeaderHeight = compact ? 0 : HEADER_HEIGHT;

		if (width < 40 || height < effectiveHeaderHeight + 12) {
			return;
		}

		float effectiveBgScale = fadeAlpha * window.getOpacity() * windowManager.getOverlayOpacity();
		int panelBgAlpha = Math.round(PANEL_BG_BASE_ALPHA * effectiveBgScale);
		int panelBgColor = withAlpha(PANEL_BG_RGB, panelBgAlpha);
		int accentColor = withAlpha(window.getAccentColor() & 0x00FFFFFF, Math.round(255 * fadeAlpha));

		// Translucent dark panel background (skipped when overlayOpacity is 0)
		if (panelBgAlpha > 0) {
			graphics.fill(x, y, x + width, y + height, panelBgColor);
		}

		int headerBottom = y + effectiveHeaderHeight;
		int textAlpha = Math.round(255 * fadeAlpha);

		if (!compact) {
			int headerBgAlpha = Math.round(HEADER_BG_BASE_ALPHA * effectiveBgScale);
			int borderColor = withAlpha(BORDER_RGB, Math.round(BORDER_BASE_ALPHA * fadeAlpha));
			int dividerColor = withAlpha(BORDER_RGB, Math.round(DIVIDER_BASE_ALPHA * fadeAlpha));

			if (headerBgAlpha > 0) {
				graphics.fill(x + ACCENT_BAR_WIDTH, y, x + width, headerBottom, withAlpha(HEADER_BG_RGB, headerBgAlpha));
			}

			// Subtle 1px outer border
			graphics.fill(x, y, x + width, y + 1, borderColor);
			graphics.fill(x, y + height - 1, x + width, y + height, borderColor);
			graphics.fill(x, y, x + 1, y + height, borderColor);
			graphics.fill(x + width - 1, y, x + width, y + height, borderColor);

			// Header divider
			graphics.fill(x + ACCENT_BAR_WIDTH, headerBottom - 1, x + width - 1, headerBottom, dividerColor);

			// Header title text (guarded against MC's low-alpha opaque font quirk)
			if (textAlpha >= MIN_RENDERABLE_ALPHA) {
				int titleColor = withAlpha(window.getAccentColor() & 0x00FFFFFF, textAlpha);
				int titleX = x + ACCENT_BAR_WIDTH + PADDING_X;
				int titleY = y + Math.max(1, (HEADER_HEIGHT - font.lineHeight) / 2);
				graphics.enableScissor(x + ACCENT_BAR_WIDTH, y, x + width - 2, headerBottom);
				try {
					graphics.text(font, window.getTitle(), titleX, titleY, titleColor, true);
					if (window.getScrollLineOffset() > 0) {
						String scrollHint = "↑" + window.getScrollLineOffset();
						int hintWidth = font.width(scrollHint);
						int hintColor = withAlpha(0x94A3B8, textAlpha);
						graphics.text(font, scrollHint, x + width - PADDING_X - hintWidth, titleY, hintColor, false);
					}
				} finally {
					graphics.disableScissor();
				}
			}
		}

		// Left-side vertical channel accent bar (subtle in compact mode, full in normal mode)
		int accentWidth = compact ? 2 : ACCENT_BAR_WIDTH;
		graphics.fill(x, y, x + accentWidth, y + height, accentColor);

		// Content viewport
		int contentLeft = x + ACCENT_BAR_WIDTH + PADDING_X;
		int contentTop = headerBottom + PADDING_Y;
		int contentRight = x + width - PADDING_X;
		int contentBottom = y + height - PADDING_Y;
		int pixelContentWidth = contentRight - contentLeft;
		int pixelContentHeight = contentBottom - contentTop;

		float effectiveScale = window.resolveFontScale(windowManager.getFontScale());
		int lineSpacing = windowManager.getLineSpacing();
		int scaledWrapWidth = computeScaledWrapWidth(pixelContentWidth, effectiveScale);

		if (pixelContentWidth <= 8 || pixelContentHeight <= 4 || scaledWrapWidth <= 8) {
			return;
		}

		// Scissor-clipped message area (unscaled screen coordinates)
		graphics.enableScissor(x + accentWidth + 1, headerBottom, x + width - 1, y + height - 1);
		try {
			if (textAlpha < MIN_RENDERABLE_ALPHA) {
				return;
			}

			WindowLineCache cache = getOrRebuildCache(window, font, scaledWrapWidth, effectiveScale, lineSpacing);
			List<WrappedLine> wrappedLines = cache.lines;

			if (wrappedLines.isEmpty()) {
				if (chatOpen || forceVisible || window.resolveDisplayMode(globalMode) == OverlayDisplayMode.ALWAYS_VISIBLE) {
					int placeholderColor = withAlpha(0x64748B, textAlpha);
					graphics.pose().pushMatrix();
					graphics.pose().translate(contentLeft, contentTop);
					graphics.pose().scale(effectiveScale, effectiveScale);
					graphics.text(font, EMPTY_PLACEHOLDER, 0, 0, placeholderColor, false);
					graphics.pose().popMatrix();
				}
				return;
			}

			int lineStep = font.lineHeight + lineSpacing;
			int visibleLineCapacity = computeVisibleLineCapacity(pixelContentHeight, lineStep, effectiveScale);
			int maxScroll = Math.max(0, wrappedLines.size() - visibleLineCapacity);
			window.clampScrollOffset(maxScroll);

			int endIndex = wrappedLines.size() - window.getScrollLineOffset();
			int whiteWithAlpha = withAlpha(0xFFFFFF, textAlpha);
			float minLocalY = -(pixelContentHeight / effectiveScale);
			int localDrawY = -font.lineHeight;

			graphics.pose().pushMatrix();
			graphics.pose().translate(contentLeft, contentBottom);
			graphics.pose().scale(effectiveScale, effectiveScale);
			try {
				for (int i = endIndex - 1; i >= 0 && localDrawY + font.lineHeight >= minLocalY; i--) {
					WrappedLine line = wrappedLines.get(i);
					if (line.isDividerRow()) {
						int dividerColor = withAlpha(0x94A3B8, Math.round(textAlpha * 0.85f));
						graphics.pose().pushMatrix();
						graphics.pose().translate(scaledWrapWidth / 2.0f, localDrawY + 1.0f);
						graphics.pose().scale(TIME_DIVIDER_RELATIVE_SCALE, TIME_DIVIDER_RELATIVE_SCALE);
						graphics.centeredText(font, line.dividerText, 0, 0, dividerColor);
						graphics.pose().popMatrix();
					} else if (line.isReactionRow()) {
						renderReactionPills(graphics, font, line.reactionPills, 0, localDrawY, fadeAlpha, textAlpha);
					} else {
						// Subtle highlight background band when matched by a HIGHLIGHT filter rule
						if (line.highlightColor != null) {
							int baseAlpha = (line.highlightColor >>> 24) & 0xFF;
							int scaledAlpha = Math.round((baseAlpha == 0 ? 0x55 : baseAlpha) * fadeAlpha);
							int hlColor = withAlpha(line.highlightColor & 0x00FFFFFF, scaledAlpha);
							graphics.fill(-2, localDrawY - 1, scaledWrapWidth + 2, localDrawY + font.lineHeight + 1, hlColor);
						}
						// Subtle channel pip when a window groups multiple channels (always shown when channel prefix is hidden)
						boolean multiChannelWindow = window.getSubscribedChannels().size() > 1;
						boolean showPip = line.firstLineOfMessage
								&& (line.channelAccentColor != window.getAccentColor()
								|| (multiChannelWindow && windowManager.isHideChannelPrefix()));
						if (showPip) {
							int pipColor = withAlpha(line.channelAccentColor & 0x00FFFFFF, textAlpha);
							graphics.fill(-4, localDrawY + 1, -2, localDrawY + font.lineHeight - 1, pipColor);
						}
						graphics.text(font, line.sequence, 0, localDrawY, whiteWithAlpha, true);
					}
					localDrawY -= lineStep;
				}
			} finally {
				graphics.pose().popMatrix();
			}

			// Unscaled scrollbar aligned strictly to screen coordinates when content overflows
			if (maxScroll > 0 && (chatOpen || window.getScrollLineOffset() > 0)) {
				int trackTop = contentTop;
				int trackHeight = Math.max(8, pixelContentHeight);
				int thumbHeight = Math.max(10, Math.round(trackHeight * ((float) visibleLineCapacity / wrappedLines.size())));
				float scrollFraction = (float) window.getScrollLineOffset() / (float) maxScroll;
				int thumbTop = trackTop + Math.round((trackHeight - thumbHeight) * (1.0f - scrollFraction));
				int barX = x + width - 4;
				graphics.fill(barX, trackTop, barX + 2, trackTop + trackHeight, withAlpha(0xFFFFFF, Math.round(0x1E * fadeAlpha)));
				graphics.fill(barX, thumbTop, barX + 2, thumbTop + thumbHeight, withAlpha(0x94A3B8, Math.round(0xBB * fadeAlpha)));
			}
		} finally {
			graphics.disableScissor();
		}
	}

	private void renderReactionPills(
			GuiGraphicsExtractor graphics,
			Font font,
			List<ReactionPill> pills,
			int contentLeft,
			int drawY,
			float fadeAlpha,
			int textAlpha
	) {
		int pillBg = withAlpha(0x1E293B, Math.round(0xCC * fadeAlpha));
		int pillBorder = withAlpha(0x60A5FA, Math.round(0xAA * fadeAlpha));
		int pillText = withAlpha(0xF8FAFC, textAlpha);
		int pillH = font.lineHeight + 2;
		int pillTop = drawY - 1;

		for (ReactionPill pill : pills) {
			int px = contentLeft + pill.offsetX;
			int pw = pill.width;
			graphics.fill(px, pillTop, px + pw, pillTop + pillH, pillBg);
			graphics.fill(px, pillTop, px + pw, pillTop + 1, pillBorder);
			graphics.fill(px, pillTop + pillH - 1, px + pw, pillTop + pillH, pillBorder);
			graphics.fill(px, pillTop, px + 1, pillTop + pillH, pillBorder);
			graphics.fill(px + pw - 1, pillTop, px + pw, pillTop + pillH, pillBorder);
			graphics.text(font, pill.label, px + 3, drawY, pillText, false);
		}
	}

	/**
	 * Renders interactive overlays while {@link ChatScreen} is open:
	 * the floating quick-react bar ({@code 👍 ❤️ 😂 🔥 💀}) on the hovered message and any {@link HoverEvent} tooltip.
	 */
	public void renderChatScreenOverlay(
			GuiGraphicsExtractor graphics,
			Font font,
			int mouseX,
			int mouseY,
			int screenWidth,
			int screenHeight
	) {
		if (!windowManager.isHudEnabled() || font == null) {
			activeQuickReactBar = null;
			return;
		}

		// Keep floating quick-react bar active while pointer moves onto the bar itself
		boolean overExistingBar = activeQuickReactBar != null && activeQuickReactBar.contains(mouseX, mouseY);
		if (!overExistingBar) {
			HoveredLineHit hit = findLineAt(mouseX, mouseY, font, screenWidth, screenHeight);
			if (hit != null) {
				activeQuickReactBar = computeQuickReactBarState(hit, screenWidth, screenHeight);
			} else {
				activeQuickReactBar = null;
			}
		}

		if (activeQuickReactBar != null) {
			renderQuickReactBar(graphics, font, activeQuickReactBar, mouseX, mouseY);
		}

		if (!overExistingBar) {
			renderHoverTooltip(graphics, font, mouseX, mouseY, screenWidth, screenHeight);
		}
	}

	private QuickReactBarState computeQuickReactBarState(HoveredLineHit hit, int screenWidth, int screenHeight) {
		int count = EmojiRegistry.QUICK_REACT_EMOJIS.size();
		int barWidth = QUICK_REACT_PAD * 2 + count * QUICK_REACT_BTN_W;
		WindowBounds bounds = hit.window.getBounds();
		int winRight = bounds.pixelX(screenWidth) + bounds.pixelWidth(screenWidth);

		int barX = Math.max(4, Math.min(screenWidth - barWidth - 4, winRight - barWidth - 4));
		int barY = Math.max(4, Math.min(screenHeight - QUICK_REACT_BAR_H - 28, hit.screenLineY - QUICK_REACT_BAR_H - 2));

		return new QuickReactBarState(hit.line.message.messageId(), barX, barY, barWidth, QUICK_REACT_BAR_H);
	}

	private void renderQuickReactBar(
			GuiGraphicsExtractor graphics,
			Font font,
			QuickReactBarState bar,
			int mouseX,
			int mouseY
	) {
		int x = bar.x;
		int y = bar.y;
		int w = bar.width;
		int h = bar.height;

		graphics.fill(x, y, x + w, y + h, 0xEE181B22);
		graphics.fill(x, y, x + w, y + 1, 0x66FFFFFF);
		graphics.fill(x, y + h - 1, x + w, y + h, 0x66FFFFFF);
		graphics.fill(x, y, x + 1, y + h, 0x66FFFFFF);
		graphics.fill(x + w - 1, y, x + w, y + h, 0x66FFFFFF);

		List<String> quickEmojis = EmojiRegistry.QUICK_REACT_EMOJIS;
		for (int i = 0; i < quickEmojis.size(); i++) {
			String emoji = quickEmojis.get(i);
			int bx = x + QUICK_REACT_PAD + i * QUICK_REACT_BTN_W;
			int by = y + 1;
			boolean hovered = mouseX >= bx && mouseX < bx + QUICK_REACT_BTN_W && mouseY >= by && mouseY < y + h - 1;
			boolean active = reactionProvider.hasReacted(bar.messageId, emoji);

			if (hovered) {
				graphics.fill(bx, by, bx + QUICK_REACT_BTN_W, y + h - 1, 0x5538BDF8);
			} else if (active) {
				graphics.fill(bx, by, bx + QUICK_REACT_BTN_W, y + h - 1, 0x44F59E0B);
			}
			graphics.centeredText(font, emoji, bx + QUICK_REACT_BTN_W / 2, y + 4, 0xFFFFFFFF);
		}
	}

	/**
	 * Handles left-clicking either the floating quick-react bar or an existing reaction pill below a message.
	 *
	 * @return {@code true} if a reaction was toggled
	 */
	public boolean handleReactionClick(
			double mouseX,
			double mouseY,
			Font font,
			int screenWidth,
			int screenHeight
	) {
		if (!windowManager.isHudEnabled()) {
			return false;
		}
		// 1. Check floating quick-react bar
		if (activeQuickReactBar != null && activeQuickReactBar.contains(mouseX, mouseY)) {
			int idx = (int) Math.floor((mouseX - (activeQuickReactBar.x + QUICK_REACT_PAD)) / QUICK_REACT_BTN_W);
			List<String> quickEmojis = EmojiRegistry.QUICK_REACT_EMOJIS;
			if (idx >= 0 && idx < quickEmojis.size()) {
				toggleReaction(activeQuickReactBar.messageId, quickEmojis.get(idx));
				return true;
			}
		}

		// 2. Check clicking an existing reaction pill under a message (accounting for textScale)
		HoveredLineHit hit = findLineAt(mouseX, mouseY, font, screenWidth, screenHeight);
		if (hit != null && hit.line.isReactionRow()) {
			double relX = (mouseX - hit.contentLeft) / hit.textScale;
			for (ReactionPill pill : hit.line.reactionPills) {
				if (relX >= pill.offsetX && relX <= pill.offsetX + pill.width) {
					toggleReaction(hit.line.message.messageId(), pill.emoji);
					return true;
				}
			}
		}
		return false;
	}

	private void toggleReaction(UUID messageId, String emoji) {
		Map<String, Integer> updated = reactionProvider.toggleReaction(messageId, emoji);
		windowManager.updateMessageReactions(messageId, updated);
	}

	/**
	 * Computes the maximum scrollable line offset for a window using its cached wrapped lines.
	 */
	public int getMaxScrollOffset(ChatWindow window, Font font, int screenWidth, int screenHeight) {
		if (window == null || font == null) {
			return 0;
		}
		syncLayoutConfigVersion();
		WindowBounds bounds = window.getBounds();
		float effectiveScale = window.resolveFontScale(windowManager.getFontScale());
		int lineSpacing = windowManager.getLineSpacing();
		int pixelContentWidth = bounds.pixelWidth(screenWidth) - ACCENT_BAR_WIDTH - (PADDING_X * 2);
		int pixelContentHeight = bounds.pixelHeight(screenHeight) - HEADER_HEIGHT - (PADDING_Y * 2);
		int scaledWrapWidth = computeScaledWrapWidth(pixelContentWidth, effectiveScale);
		if (scaledWrapWidth <= 8 || pixelContentHeight <= 0) {
			return 0;
		}
		WindowLineCache cache = getOrRebuildCache(window, font, scaledWrapWidth, effectiveScale, lineSpacing);
		int lineStep = font.lineHeight + lineSpacing;
		int visibleCapacity = computeVisibleLineCapacity(pixelContentHeight, lineStep, effectiveScale);
		return Math.max(0, cache.lines.size() - visibleCapacity);
	}

	/**
	 * Scrolls whichever visible {@link ChatWindow} is hovered under the mouse cursor.
	 *
	 * @return {@code true} if a SkyChat window consumed the scroll event
	 */
	public boolean handleMouseScroll(
			double mouseX,
			double mouseY,
			double scrollY,
			Font font,
			int screenWidth,
			int screenHeight
	) {
		if (!windowManager.isHudEnabled() || font == null || scrollY == 0.0) {
			return false;
		}
		Optional<ChatWindow> hovered = windowManager.getWindowAt(mouseX, mouseY, screenWidth, screenHeight);
		if (hovered.isEmpty()) {
			return false;
		}
		ChatWindow window = hovered.get();
		int maxScroll = getMaxScrollOffset(window, font, screenWidth, screenHeight);
		int step = (int) Math.signum(scrollY) * 2;
		window.scrollLines(step, maxScroll);
		return true;
	}

	/**
	 * Resolves the {@link Style} under the mouse cursor inside any visible {@link ChatWindow},
	 * enabling {@link net.minecraft.network.chat.ClickEvent} and {@link HoverEvent} interactions
	 * accurately across all {@code textScale} values.
	 */
	public Style getStyleAt(
			double mouseX,
			double mouseY,
			Font font,
			int screenWidth,
			int screenHeight
	) {
		if (!windowManager.isHudEnabled()) {
			return null;
		}
		HoveredLineHit hit = findLineAt(mouseX, mouseY, font, screenWidth, screenHeight);
		if (hit == null || hit.line.isReactionRow() || hit.line.sequence == null) {
			return null;
		}

		double targetOffsetX = (mouseX - hit.contentLeft) / hit.textScale;
		if (targetOffsetX < 0.0) {
			return null;
		}

		AtomicReference<Style> foundStyle = new AtomicReference<>(null);
		final double[] cursorX = {0.0};
		hit.line.sequence.accept((index, style, codePoint) -> {
			float charWidth = font.getSplitter().stringWidth(
					Component.literal(Character.toString(codePoint)).withStyle(style)
			);
			if (targetOffsetX >= cursorX[0] && targetOffsetX < cursorX[0] + charWidth) {
				foundStyle.set(style);
				return false;
			}
			cursorX[0] += charWidth;
			return true;
		});
		return foundStyle.get();
	}

	/**
	 * Resolves the {@link ChatMessage} currently hovered inside any visible {@link ChatWindow}.
	 */
	public ChatMessage getMessageAt(
			double mouseX,
			double mouseY,
			Font font,
			int screenWidth,
			int screenHeight
	) {
		HoveredLineHit hit = findLineAt(mouseX, mouseY, font, screenWidth, screenHeight);
		return hit == null ? null : hit.line.message;
	}

	/**
	 * Renders the {@link HoverEvent} tooltip for whichever styled chat component is hovered
	 * inside a SkyChat window while {@link ChatScreen} is open.
	 */
	public void renderHoverTooltip(
			GuiGraphicsExtractor graphics,
			Font font,
			int mouseX,
			int mouseY,
			int screenWidth,
			int screenHeight
	) {
		Style hoveredStyle = getStyleAt(mouseX, mouseY, font, screenWidth, screenHeight);
		if (hoveredStyle == null || hoveredStyle.getHoverEvent() == null) {
			return;
		}

		HoverEvent hoverEvent = hoveredStyle.getHoverEvent();
		if (hoverEvent instanceof HoverEvent.ShowText showText) {
			int maxTooltipWidth = Math.max(200, screenWidth / 2);
			Component value = showText.value();
			if (cachedHoverText == null || !cachedHoverText.equals(value) || cachedHoverMaxWidth != maxTooltipWidth) {
				cachedHoverText = value;
				cachedHoverMaxWidth = maxTooltipWidth;
				cachedHoverLines = font.split(value, maxTooltipWidth);
			}
			graphics.setTooltipForNextFrame(font, cachedHoverLines, mouseX, mouseY);
		} else if (hoverEvent instanceof HoverEvent.ShowItem showItem) {
			graphics.setTooltipForNextFrame(font, showItem.item().create(), mouseX, mouseY);
		} else if (hoverEvent instanceof HoverEvent.ShowEntity showEntity) {
			graphics.setComponentTooltipForNextFrame(font, showEntity.entity().getTooltipLines(), mouseX, mouseY);
		}
	}

	private HoveredLineHit findLineAt(
			double mouseX,
			double mouseY,
			Font font,
			int screenWidth,
			int screenHeight
	) {
		if (!windowManager.isHudEnabled() || font == null || screenWidth <= 0 || screenHeight <= 0) {
			return null;
		}
		Optional<ChatWindow> hovered = windowManager.getWindowAt(mouseX, mouseY, screenWidth, screenHeight);
		if (hovered.isEmpty()) {
			return null;
		}

		syncLayoutConfigVersion();

		ChatWindow window = hovered.get();
		WindowBounds bounds = window.getBounds();
		int x = bounds.pixelX(screenWidth);
		int y = bounds.pixelY(screenHeight);
		int width = bounds.pixelWidth(screenWidth);
		int height = bounds.pixelHeight(screenHeight);

		// ChatScreen always renders headers (non-compact)
		int contentLeft = x + ACCENT_BAR_WIDTH + PADDING_X;
		int contentTop = y + HEADER_HEIGHT + PADDING_Y;
		int contentRight = x + width - PADDING_X;
		int contentBottom = y + height - PADDING_Y;
		int pixelContentWidth = contentRight - contentLeft;
		int pixelContentHeight = contentBottom - contentTop;

		float effectiveScale = window.resolveFontScale(windowManager.getFontScale());
		int lineSpacing = windowManager.getLineSpacing();
		int scaledWrapWidth = computeScaledWrapWidth(pixelContentWidth, effectiveScale);

		if (scaledWrapWidth <= 8 || pixelContentHeight <= 4) {
			return null;
		}
		if (mouseX < contentLeft || mouseX > contentRight || mouseY < contentTop || mouseY > contentBottom) {
			return null;
		}

		WindowLineCache cache = getOrRebuildCache(window, font, scaledWrapWidth, effectiveScale, lineSpacing);
		List<WrappedLine> wrappedLines = cache.lines;
		if (wrappedLines.isEmpty()) {
			return null;
		}

		int lineStep = font.lineHeight + lineSpacing;
		int visibleCapacity = computeVisibleLineCapacity(pixelContentHeight, lineStep, effectiveScale);
		int maxScroll = Math.max(0, wrappedLines.size() - visibleCapacity);
		window.clampScrollOffset(maxScroll);

		int endIndex = wrappedLines.size() - window.getScrollLineOffset();
		double localMouseY = (mouseY - contentBottom) / effectiveScale;
		float minLocalY = -(pixelContentHeight / effectiveScale);
		int localDrawY = -font.lineHeight;

		for (int i = endIndex - 1; i >= 0 && localDrawY + font.lineHeight >= minLocalY; i--) {
			if (localMouseY >= localDrawY && localMouseY <= localDrawY + font.lineHeight) {
				WrappedLine candidate = wrappedLines.get(i);
				// Time divider rows are non-interactive (excluded from hover, clicks, and quick-react bar)
				if (candidate.isDividerRow()) {
					return null;
				}
				int screenLineY = Math.round(contentBottom + (localDrawY * effectiveScale));
				return new HoveredLineHit(window, candidate, contentLeft, screenLineY, effectiveScale);
			}
			localDrawY -= lineStep;
		}
		return null;
	}

	/**
	 * Clears cached wrapped lines (e.g. on textScale/compact toggle, resource pack reload, or disconnect).
	 */
	public void invalidateAllCaches() {
		lineCaches.clear();
		activeQuickReactBar = null;
		cachedHoverText = null;
		cachedHoverLines = List.of();
	}

	private void syncLayoutConfigVersion() {
		long currentVersion = windowManager.getLayoutConfigVersion();
		if (currentVersion != lastObservedLayoutConfigVersion) {
			lastObservedLayoutConfigVersion = currentVersion;
			lineCaches.clear();
		}
	}

	private WindowLineCache getOrRebuildCache(
			ChatWindow window,
			Font font,
			int scaledWrapWidth,
			float effectiveScale,
			int lineSpacing
	) {
		int quantizedScale = Math.round(effectiveScale * 100.0f);
		ZoneId zone = windowManager.getZoneId();
		LocalDate today = LocalDate.now(zone);
		WindowLineCache cache = lineCaches.get(window.getId());
		long version = window.getContentVersion();
		if (cache != null
				&& cache.contentVersion == version
				&& cache.wrapWidth == scaledWrapWidth
				&& cache.quantizedScale == quantizedScale
				&& cache.lineSpacing == lineSpacing
				&& today.equals(cache.cachedDay)) {
			return cache;
		}

		CompactFormatOptions compactOptions = windowManager.getCompactFormatOptions();
		TimestampDisplayMode timestampMode = windowManager.getTimestampMode();
		TimestampFormat timestampFormat = windowManager.getTimestampFormat();
		int gapMinutes = windowManager.getTimeDividerGapMinutes();

		List<ChatMessage> messages = window.getMessages();
		List<WrappedLine> wrapped = new ArrayList<>(messages.size() * 2);
		ChatMessage previous = null;

		for (ChatMessage message : messages) {
			if (timestampMode.showsDividers()) {
				Optional<String> divider = TimeDividerPlanner.planDivider(
						previous, message, gapMinutes, zone, today, timestampFormat
				);
				if (divider.isPresent()) {
					wrapped.add(WrappedLine.divider(divider.get()));
				}
			}

			Component baseText = timestampMode.showsInline()
					? buildInlineTimestamped(message, timestampFormat)
					: message.originalText();

			boolean stripChannel = window.subscribesTo(message.channel());
			Component displayText = CompactTextFormatter.format(
					baseText,
					message.channel(),
					compactOptions,
					stripChannel
			);
			List<FormattedCharSequence> split = font.split(displayText, scaledWrapWidth);
			int channelColor = message.channel().accentColor();
			Integer highlightColor = message.highlightColor();
			for (int i = 0; i < split.size(); i++) {
				wrapped.add(new WrappedLine(split.get(i), message, channelColor, highlightColor, i == 0, List.of(), null));
			}
			if (!message.reactions().isEmpty()) {
				List<ReactionPill> pills = buildReactionPills(message.reactions(), font, scaledWrapWidth);
				if (!pills.isEmpty()) {
					wrapped.add(new WrappedLine(null, message, channelColor, null, false, pills, null));
				}
			}
			previous = message;
		}

		WindowLineCache updated = new WindowLineCache(version, scaledWrapWidth, quantizedScale, lineSpacing, today, wrapped);
		lineCaches.put(window.getId(), updated);
		return updated;
	}

	private static Component buildInlineTimestamped(ChatMessage message, TimestampFormat format) {
		MutableComponent prefix = Component.literal(format.formatPrefix(message.timestamp()))
				.withStyle(ChatFormatting.DARK_GRAY);
		return Component.empty()
				.append(prefix)
				.append(message.originalText().copy());
	}

	/**
	 * Computes the effective font-local wrap width for a given pixel content width and font scale.
	 */
	public static int computeScaledWrapWidth(int pixelWidth, float effectiveScale) {
		if (pixelWidth <= 0 || effectiveScale <= 0.0f) {
			return 0;
		}
		return Math.max(8, (int) Math.floor((pixelWidth / (double) effectiveScale) + 1.0e-4));
	}

	public static int computeVisibleLineCapacity(int pixelHeight, int lineStep, float effectiveScale) {
		if (pixelHeight <= 0 || lineStep <= 0 || effectiveScale <= 0.0f) {
			return 1;
		}
		return Math.max(1, (int) Math.floor((pixelHeight / ((double) lineStep * effectiveScale)) + 1.0e-4));
	}

	private static List<ReactionPill> buildReactionPills(Map<String, Integer> reactions, Font font, int maxWidth) {
		List<ReactionPill> pills = new ArrayList<>(reactions.size());
		int offsetX = 0;
		for (Map.Entry<String, Integer> entry : reactions.entrySet()) {
			if (entry.getValue() == null || entry.getValue() <= 0) {
				continue;
			}
			String label = entry.getKey() + " " + entry.getValue();
			int pillWidth = font.width(label) + 6;
			if (offsetX > 0 && offsetX + pillWidth > maxWidth) {
				break;
			}
			pills.add(new ReactionPill(entry.getKey(), label, offsetX, pillWidth));
			offsetX += pillWidth + 4;
		}
		return pills;
	}

	private static int withAlpha(int rgb, int alpha) {
		int clamped = Math.max(0, Math.min(255, alpha));
		return (clamped << 24) | (rgb & 0x00FFFFFF);
	}

	private record ReactionPill(String emoji, String label, int offsetX, int width) {
	}

	private record WrappedLine(
			FormattedCharSequence sequence,
			ChatMessage message,
			int channelAccentColor,
			Integer highlightColor,
			boolean firstLineOfMessage,
			List<ReactionPill> reactionPills,
			String dividerText
	) {
		static WrappedLine divider(String label) {
			return new WrappedLine(null, null, 0, null, false, List.of(), label);
		}

		boolean isReactionRow() {
			return reactionPills != null && !reactionPills.isEmpty();
		}

		boolean isDividerRow() {
			return dividerText != null;
		}
	}

	private record WindowLineCache(
			long contentVersion,
			int wrapWidth,
			int quantizedScale,
			int lineSpacing,
			LocalDate cachedDay,
			List<WrappedLine> lines
	) {
	}

	private record HoveredLineHit(
			ChatWindow window,
			WrappedLine line,
			int contentLeft,
			int screenLineY,
			float textScale
	) {
	}

	private record QuickReactBarState(
			UUID messageId,
			int x,
			int y,
			int width,
			int height
	) {
		boolean contains(double mx, double my) {
			return mx >= x && mx <= x + width && my >= y && my <= y + height;
		}
	}
}
