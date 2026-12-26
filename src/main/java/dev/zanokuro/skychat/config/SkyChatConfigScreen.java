package dev.zanokuro.skychat.config;

import dev.zanokuro.skychat.SkyChatClient;
import dev.zanokuro.skychat.hud.ChatWindow;
import dev.zanokuro.skychat.hud.ChatWindowManager;
import dev.zanokuro.skychat.hud.MultiChatHudRenderer;
import dev.zanokuro.skychat.model.ChatChannel;
import dev.zanokuro.skychat.model.CompactFormatOptions;
import dev.zanokuro.skychat.model.OverlayDisplayMode;
import dev.zanokuro.skychat.model.TimestampDisplayMode;
import dev.zanokuro.skychat.model.TimestampFormat;
import dev.zanokuro.skychat.model.VanillaChatMode;
import dev.zanokuro.skychat.parser.CompactTextFormatter;
import dev.zanokuro.skychat.parser.HypixelChatParser;
import dev.zanokuro.skychat.parser.TimeDividerPlanner;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.nio.file.Path;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Native tabbed configuration screen for SkyChat visibility controls, overlay settings,
 * compact message formatting, Messenger/Telegram-style time dividers &amp; chat history persistence,
 * and per-window toggles.
 */
public final class SkyChatConfigScreen extends Screen {

	private static final int[] FADE_TIMEOUT_STEPS = {0, 5, 10, 15, 20, 30, 60};
	private static final LocalTime PREVIEW_TIME = LocalTime.of(15, 42, 9);
	private static final int WINDOWS_PER_PAGE = 6;

	private static final Component PREVIEW_LINE_1 = Component.empty()
			.append(Component.literal("[15:42] ").withStyle(ChatFormatting.DARK_GRAY))
			.append(Component.literal("Guild > ").withStyle(ChatFormatting.DARK_GREEN))
			.append(Component.literal("[MVP++] ZanoKuro").withStyle(ChatFormatting.GOLD))
			.append(Component.literal(" [GM]").withStyle(ChatFormatting.DARK_GREEN))
			.append(Component.literal(": gg").withStyle(ChatFormatting.WHITE));

	private static final Component PREVIEW_LINE_2 = Component.empty()
			.append(Component.literal("[15:42] ").withStyle(ChatFormatting.DARK_GRAY))
			.append(Component.literal("CRAZY RARE DROP! ").withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD))
			.append(Component.literal("(Necron's Handle)").withStyle(ChatFormatting.GOLD));

	private final Screen parent;
	private final SkyChatConfig config;
	private final Path configPath;
	private final ChatWindowManager windowManager;
	private final HypixelChatParser chatParser;

	private Tab activeTab = Tab.OVERLAY;
	private int windowListOffset = 0;
	private String historyStatusMessage = "";

	// Cached wrapped preview lines so previews never call font.split() per frame
	private int cachedPreviewWrapWidth = -1;
	private int cachedPreviewQuantizedScale = -1;
	private CompactFormatOptions cachedPreviewOptions = CompactFormatOptions.NONE;
	private List<FormattedCharSequence> cachedPreviewLines = List.of();
	private Component cachedAfterPreview = PREVIEW_LINE_1;

	public SkyChatConfigScreen(
			Screen parent,
			SkyChatConfig config,
			Path configPath,
			ChatWindowManager windowManager,
			HypixelChatParser chatParser
	) {
		super(Component.literal("SkyChat — Settings"));
		this.parent = parent;
		this.config = Objects.requireNonNull(config, "config must not be null");
		this.configPath = configPath;
		this.windowManager = Objects.requireNonNull(windowManager, "windowManager must not be null");
		this.chatParser = Objects.requireNonNull(chatParser, "chatParser must not be null");
	}

	@Override
	protected void init() {
		int panelWidth = Math.min(410, this.width - 24);
		int leftX = (this.width - panelWidth) / 2;

		// Top 4-Tab Bar: Overlay | Formatting | History | Windows
		int tabGap = 4;
		int tabWidth = (panelWidth - tabGap * 3) / 4;
		int tabY = 24;

		addTabButton(leftX, tabY, tabWidth, "Overlay", Tab.OVERLAY);
		addTabButton(leftX + (tabWidth + tabGap), tabY, tabWidth, "Formatting", Tab.FORMATTING);
		addTabButton(leftX + (tabWidth + tabGap) * 2, tabY, tabWidth, "History", Tab.HISTORY);
		addTabButton(
				leftX + (tabWidth + tabGap) * 3,
				tabY,
				panelWidth - (tabWidth + tabGap) * 3,
				"Windows (" + windowManager.getWindows().size() + ")",
				Tab.WINDOWS
		);

		switch (activeTab) {
			case OVERLAY -> buildOverlayTabWidgets(leftX, panelWidth);
			case FORMATTING -> buildFormattingTabWidgets(leftX, panelWidth);
			case HISTORY -> buildHistoryTabWidgets(leftX, panelWidth);
			case WINDOWS -> buildWindowsTabWidgets(leftX, panelWidth);
		}

		// Footer Navigation Bar
		int btnGap = 6;
		int footerBtnW = Math.min(122, (panelWidth - btnGap * 2) / 3);
		int totalFooterW = footerBtnW * 3 + btnGap * 2;
		int footerX = (this.width - totalFooterW) / 2;
		int footerY = this.height - 25;

		addRenderableWidget(Button.builder(Component.literal("HUD Editor..."), btn -> {
					saveConfig();
					if (this.minecraft != null && this.minecraft.gui != null) {
						this.minecraft.gui.setScreen(SkyChatClient.createHudEditScreen(this));
					}
				})
				.bounds(footerX, footerY, footerBtnW, 20)
				.build());

		addRenderableWidget(Button.builder(Component.literal("Filters..."), btn -> {
					saveConfig();
					if (this.minecraft != null && this.minecraft.gui != null) {
						this.minecraft.gui.setScreen(new dev.zanokuro.skychat.filter.FilterManagerScreen(
								this,
								SkyChatClient.getFilterEngine(),
								windowManager,
								SkyChatClient.getFilterConfigPath()
						));
					}
				})
				.bounds(footerX + footerBtnW + btnGap, footerY, footerBtnW, 20)
				.build());

		addRenderableWidget(Button.builder(
						Component.literal("Save & Close").withStyle(ChatFormatting.GREEN),
						btn -> onClose())
				.bounds(footerX + (footerBtnW + btnGap) * 2, footerY, footerBtnW, 20)
				.build());
	}

	private void addTabButton(int x, int y, int width, String label, Tab tab) {
		addRenderableWidget(Button.builder(
						Component.literal(label)
								.withStyle(activeTab == tab ? ChatFormatting.GOLD : ChatFormatting.GRAY),
						btn -> {
							activeTab = tab;
							historyStatusMessage = "";
							rebuildWidgets();
						})
				.bounds(x, y, width, 18)
				.build());
	}

	private void buildOverlayTabWidgets(int leftX, int panelWidth) {
		int innerX = leftX + 10;
		int innerW = panelWidth - 20;
		int colGap = 8;
		int colW = (innerW - colGap) / 2;
		int rowY = 50;
		int rowStep = 21;

		// Row 1: Global HUD Toggle + Vanilla Chat Mode
		boolean hudOn = windowManager.isHudEnabled();
		addRenderableWidget(Button.builder(
						Component.literal("SkyChat HUD: " + (hudOn ? "ON" : "OFF"))
								.withStyle(hudOn ? ChatFormatting.GREEN : ChatFormatting.RED),
						btn -> {
							windowManager.toggleHudEnabled();
							saveConfig();
							rebuildWidgets();
						})
				.bounds(innerX, rowY, colW, 18)
				.build());

		VanillaChatMode vanillaMode = windowManager.getVanillaChatMode();
		addRenderableWidget(Button.builder(
						Component.literal("Vanilla: " + vanillaMode.displayName()),
						btn -> {
							windowManager.setVanillaChatMode(windowManager.getVanillaChatMode().next());
							saveConfig();
							rebuildWidgets();
						})
				.bounds(innerX + colW + colGap, rowY, colW, 18)
				.build());
		rowY += rowStep;

		// Row 2: Overlay Display Mode + Compact Overlay Mode
		OverlayDisplayMode displayMode = windowManager.getOverlayDisplayMode();
		addRenderableWidget(Button.builder(
						Component.literal("Overlay: " + displayMode.displayName()),
						btn -> {
							windowManager.setOverlayDisplayMode(windowManager.getOverlayDisplayMode().next());
							saveConfig();
							rebuildWidgets();
						})
				.bounds(innerX, rowY, colW, 18)
				.build());

		boolean compact = windowManager.isCompactOverlayMode();
		addRenderableWidget(Button.builder(
						Component.literal("Compact Mode: " + (compact ? "ON" : "OFF"))
								.withStyle(compact ? ChatFormatting.AQUA : ChatFormatting.WHITE),
						btn -> {
							windowManager.setCompactOverlayMode(!windowManager.isCompactOverlayMode());
							saveConfig();
							rebuildWidgets();
						})
				.bounds(innerX + colW + colGap, rowY, colW, 18)
				.build());
		rowY += rowStep;

		// Row 3: Global Font Size Slider (50% - 200%) + Line Spacing Slider (0px - 6px)
		addRenderableWidget(new FontScaleSlider(
				innerX,
				rowY,
				colW,
				18,
				windowManager.getFontScale()
		));

		addRenderableWidget(new LineSpacingSlider(
				innerX + colW + colGap,
				rowY,
				colW,
				18,
				windowManager.getLineSpacing()
		));
		rowY += rowStep;

		// Row 4: Overlay Opacity Slider (0% - 100%) + Fade Timeout
		addRenderableWidget(new OverlayOpacitySlider(
				innerX,
				rowY,
				colW,
				18,
				windowManager.getOverlayOpacity()
		));

		int fadeSec = config.getDefaultFadeTimeoutSeconds();
		String fadeLabel = fadeSec <= 0 ? "Never" : fadeSec + "s";
		int stepW = 20;
		int fadeX = innerX + colW + colGap;
		addRenderableWidget(Button.builder(Component.literal("-"), btn -> stepFadeTimeout(-1))
				.bounds(fadeX, rowY, stepW, 18)
				.build());
		Button fadeReadout = Button.builder(Component.literal("Fade: " + fadeLabel), btn -> { })
				.bounds(fadeX + stepW + 2, rowY, colW - (stepW + 2) * 2, 18)
				.build();
		fadeReadout.active = false;
		addRenderableWidget(fadeReadout);
		addRenderableWidget(Button.builder(Component.literal("+"), btn -> stepFadeTimeout(1))
				.bounds(fadeX + colW - stepW, rowY, stepW, 18)
				.build());
		rowY += rowStep;

		// Row 5: Hide in F3 Debug + Show in Container Screens + Timestamp Format
		int thirdGap = 4;
		int thirdW = (innerW - thirdGap * 2) / 3;
		boolean hideF3 = windowManager.isHideInDebugScreen();
		addRenderableWidget(Button.builder(
						Component.literal("F3 Hide: " + (hideF3 ? "ON" : "OFF")),
						btn -> {
							windowManager.setHideInDebugScreen(!windowManager.isHideInDebugScreen());
							saveConfig();
							rebuildWidgets();
						})
				.bounds(innerX, rowY, thirdW, 18)
				.build());

		boolean showContainers = windowManager.isShowInContainerScreens();
		addRenderableWidget(Button.builder(
						Component.literal("Containers: " + (showContainers ? "ON" : "OFF"))
								.withStyle(showContainers ? ChatFormatting.GREEN : ChatFormatting.WHITE),
						btn -> {
							windowManager.setShowInContainerScreens(!windowManager.isShowInContainerScreens());
							saveConfig();
							rebuildWidgets();
						})
				.bounds(innerX + thirdW + thirdGap, rowY, thirdW, 18)
				.build());

		TimestampFormat currentFormat = windowManager.getTimestampFormat();
		addRenderableWidget(Button.builder(
						Component.literal("Clock: " + currentFormat.format(PREVIEW_TIME)),
						btn -> {
							TimestampFormat next = windowManager.getTimestampFormat() == TimestampFormat.SHORT
									? TimestampFormat.LONG
									: TimestampFormat.SHORT;
							windowManager.setTimestampFormat(next);
							chatParser.setDefaultTimestampFormat(next);
							saveConfig();
							rebuildWidgets();
						})
				.bounds(innerX + (thirdW + thirdGap) * 2, rowY, innerW - (thirdW + thirdGap) * 2, 18)
				.build());
	}

	private void buildFormattingTabWidgets(int leftX, int panelWidth) {
		int innerX = leftX + 10;
		int innerW = panelWidth - 20;
		int rowY = 56;
		int rowStep = 24;

		boolean hideChan = windowManager.isHideChannelPrefix();
		addRenderableWidget(Button.builder(
						Component.literal("Hide Channel Prefix (Guild > / Party > / DM): " + (hideChan ? "ON" : "OFF"))
								.withStyle(hideChan ? ChatFormatting.GREEN : ChatFormatting.WHITE),
						btn -> {
							windowManager.setHideChannelPrefix(!windowManager.isHideChannelPrefix());
							saveConfig();
							rebuildWidgets();
						})
				.bounds(innerX, rowY, innerW, 20)
				.build());
		rowY += rowStep;

		boolean hidePlayerRanks = windowManager.isHidePlayerRanks();
		addRenderableWidget(Button.builder(
						Component.literal("Hide Player Ranks ([VIP+], [MVP++], [YOUTUBE]): " + (hidePlayerRanks ? "ON" : "OFF"))
								.withStyle(hidePlayerRanks ? ChatFormatting.GREEN : ChatFormatting.WHITE),
						btn -> {
							windowManager.setHidePlayerRanks(!windowManager.isHidePlayerRanks());
							saveConfig();
							rebuildWidgets();
						})
				.bounds(innerX, rowY, innerW, 20)
				.build());
		rowY += rowStep;

		boolean hideGuildRanks = windowManager.isHideGuildRanks();
		addRenderableWidget(Button.builder(
						Component.literal("Hide Guild Ranks ([GM], [Officer], [TAG]): " + (hideGuildRanks ? "ON" : "OFF"))
								.withStyle(hideGuildRanks ? ChatFormatting.GREEN : ChatFormatting.WHITE),
						btn -> {
							windowManager.setHideGuildRanks(!windowManager.isHideGuildRanks());
							saveConfig();
							rebuildWidgets();
						})
				.bounds(innerX, rowY, innerW, 20)
				.build());
	}

	private void buildHistoryTabWidgets(int leftX, int panelWidth) {
		int innerX = leftX + 10;
		int innerW = panelWidth - 20;
		int colGap = 8;
		int colW = (innerW - colGap) / 2;
		int rowY = 54;
		int rowStep = 24;

		// Row 1: Timestamp Display Mode + Persist Chat History
		TimestampDisplayMode tsMode = windowManager.getTimestampMode();
		addRenderableWidget(Button.builder(
						Component.literal("Timestamps: " + tsMode.displayName())
								.withStyle(ChatFormatting.AQUA),
						btn -> {
							windowManager.setTimestampMode(windowManager.getTimestampMode().next());
							saveConfig();
							rebuildWidgets();
						})
				.bounds(innerX, rowY, colW, 20)
				.build());

		boolean persist = windowManager.isPersistChatHistory();
		addRenderableWidget(Button.builder(
						Component.literal("Save History: " + (persist ? "ON" : "OFF"))
								.withStyle(persist ? ChatFormatting.GREEN : ChatFormatting.RED),
						btn -> {
							windowManager.setPersistChatHistory(!windowManager.isPersistChatHistory());
							saveConfig();
							rebuildWidgets();
						})
				.bounds(innerX + colW + colGap, rowY, colW, 20)
				.build());
		rowY += rowStep;

		// Row 2: Divider Gap Minutes Slider (1 - 60) + History Retention Days Slider (0=Forever, 1 - 30)
		addRenderableWidget(new DividerGapSlider(
				innerX,
				rowY,
				colW,
				20,
				windowManager.getTimeDividerGapMinutes()
		));

		addRenderableWidget(new HistoryRetentionSlider(
				innerX + colW + colGap,
				rowY,
				colW,
				20,
				windowManager.getHistoryRetentionDays()
		));
		rowY += rowStep;

		// Row 3: Max Saved Messages per Window Slider (50 - 1000)
		addRenderableWidget(new MaxSavedMessagesSlider(
				innerX,
				rowY,
				innerW,
				20,
				windowManager.getMaxSavedMessagesPerWindow()
		));
		rowY += rowStep + 6;

		// Row 4: Clear History button
		addRenderableWidget(Button.builder(
						Component.literal("Clear All Saved Chat History").withStyle(ChatFormatting.RED),
						btn -> {
							SkyChatClient.clearChatHistory(null);
							historyStatusMessage = "Cleared saved history for all windows.";
						})
				.bounds(innerX, rowY, innerW, 20)
				.build());
	}

	private void buildWindowsTabWidgets(int leftX, int panelWidth) {
		List<ChatWindow> windows = windowManager.getWindows();
		int maxOffset = Math.max(0, windows.size() - WINDOWS_PER_PAGE);
		windowListOffset = Math.max(0, Math.min(maxOffset, windowListOffset));

		int innerX = leftX + 10;
		int innerW = panelWidth - 20;
		int rowY = 54;
		int rowStep = 22;
		int visBtnW = 74;
		int modeBtnW = 118;

		int end = Math.min(windows.size(), windowListOffset + WINDOWS_PER_PAGE);
		for (int i = windowListOffset; i < end; i++) {
			ChatWindow window = windows.get(i);
			int y = rowY + (i - windowListOffset) * rowStep;

			int visX = innerX + innerW - visBtnW - modeBtnW - 6;
			Component visLabel = Component.literal(window.isVisible() ? "Visible: ON" : "Visible: OFF")
					.withStyle(window.isVisible() ? ChatFormatting.GREEN : ChatFormatting.RED);
			addRenderableWidget(Button.builder(visLabel, btn -> {
						window.setVisible(!window.isVisible());
						saveConfig();
						rebuildWidgets();
					})
					.bounds(visX, y, visBtnW, 18)
					.build());

			String modeText = window.getDisplayModeOverride() == null
					? "Mode: Inherit"
					: "Mode: " + window.getDisplayModeOverride().displayName();
			addRenderableWidget(Button.builder(Component.literal(modeText), btn -> {
						cycleWindowDisplayOverride(window);
						saveConfig();
						rebuildWidgets();
					})
					.bounds(innerX + innerW - modeBtnW, y, modeBtnW, 18)
					.build());
		}

		if (windows.size() > WINDOWS_PER_PAGE) {
			int scrollY = rowY + WINDOWS_PER_PAGE * rowStep + 2;
			int halfW = (innerW - 6) / 2;
			Button up = Button.builder(Component.literal("↑ Previous"), btn -> {
				windowListOffset = Math.max(0, windowListOffset - 1);
				rebuildWidgets();
			}).bounds(innerX, scrollY, halfW, 16).build();
			up.active = windowListOffset > 0;
			addRenderableWidget(up);

			Button down = Button.builder(Component.literal("↓ Next"), btn -> {
				windowListOffset = Math.min(maxOffset, windowListOffset + 1);
				rebuildWidgets();
			}).bounds(innerX + halfW + 6, scrollY, halfW, 16).build();
			down.active = windowListOffset < maxOffset;
			addRenderableWidget(down);
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		graphics.fill(0, 0, this.width, this.height, 0xB8090B0E);

		int panelWidth = Math.min(410, this.width - 24);
		int leftX = (this.width - panelWidth) / 2;
		int panelTop = 45;
		int panelHeight = Math.max(152, this.height - panelTop - 32);

		// Main card
		graphics.fill(leftX, panelTop, leftX + panelWidth, panelTop + panelHeight, 0xCC121418);
		graphics.fill(leftX, panelTop, leftX + 3, panelTop + panelHeight, 0xFF3B82F6);
		graphics.fill(leftX, panelTop, leftX + panelWidth, panelTop + 1, 0x33FFFFFF);
		graphics.fill(leftX, panelTop + panelHeight - 1, leftX + panelWidth, panelTop + panelHeight, 0x33FFFFFF);
		graphics.fill(leftX + panelWidth - 1, panelTop, leftX + panelWidth, panelTop + panelHeight, 0x33FFFFFF);

		graphics.centeredText(this.font, this.title, this.width / 2, 9, 0xFFF8FAFC);

		switch (activeTab) {
			case OVERLAY -> renderLivePreviewBox(
					graphics,
					leftX + 10,
					158,
					panelWidth - 20,
					Math.max(36, panelTop + panelHeight - 166)
			);
			case FORMATTING -> renderFormattingComparisonPreview(
					graphics,
					leftX + 10,
					134,
					panelWidth - 20,
					Math.max(54, panelTop + panelHeight - 142)
			);
			case HISTORY -> {
				int textX = leftX + 12;
				int infoY = 160;
				graphics.text(
						this.font,
						"History path: config/skychat/history/<windowId>.json",
						textX,
						infoY,
						0xFF64748B,
						false
				);
				if (historyStatusMessage != null && !historyStatusMessage.isEmpty()) {
					graphics.text(this.font, historyStatusMessage, textX, infoY + 14, 0xFF4ADE80, true);
				}
			}
			case WINDOWS -> {
				List<ChatWindow> windows = windowManager.getWindows();
				int innerX = leftX + 12;
				int rowY = 54;
				int rowStep = 22;
				int end = Math.min(windows.size(), windowListOffset + WINDOWS_PER_PAGE);
				for (int i = windowListOffset; i < end; i++) {
					ChatWindow window = windows.get(i);
					int y = rowY + (i - windowListOffset) * rowStep;
					graphics.fill(innerX, y + 3, innerX + 3, y + 15, window.getAccentColor());
					int labelColor = window.isVisible() ? 0xFFF8FAFC : 0xFF64748B;
					int scalePct = Math.round(window.resolveFontScale(windowManager.getFontScale()) * 100.0f);
					String suffix = window.getFontScaleOverride() != null ? " (" + scalePct + "%*)" : " (" + scalePct + "%)";
					graphics.text(this.font, window.getTitle() + suffix, innerX + 8, y + 5, labelColor, false);
				}
			}
		}

		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
	}

	private void renderFormattingComparisonPreview(GuiGraphicsExtractor graphics, int x, int y, int width, int height) {
		if (height < 42 || width < 100) {
			return;
		}
		CompactFormatOptions options = windowManager.getCompactFormatOptions();
		if (!options.equals(cachedPreviewOptions)) {
			cachedPreviewOptions = options;
			cachedAfterPreview = CompactTextFormatter.format(PREVIEW_LINE_1, ChatChannel.GUILD, options, true);
			cachedPreviewWrapWidth = -1;
		}

		graphics.text(this.font, "Compact Formatting Live Preview (Before -> After)", x, y, 0xFF94A3B8, false);

		int boxY = y + 12;
		int boxH = Math.max(40, Math.min(62, height - 12));
		graphics.fill(x, boxY, x + width, boxY + boxH, 0xCC0D0F13);
		graphics.fill(x, boxY, x + 3, boxY + boxH, 0xFF22C55E);
		graphics.fill(x, boxY, x + width, boxY + 1, 0x33FFFFFF);
		graphics.fill(x, boxY + boxH - 1, x + width, boxY + boxH, 0x33FFFFFF);
		graphics.fill(x + width - 1, boxY, x + width, boxY + boxH, 0x33FFFFFF);

		graphics.enableScissor(x + 3, boxY + 1, x + width - 1, boxY + boxH - 1);
		try {
			graphics.text(this.font, "Before:", x + 8, boxY + 6, 0xFF64748B, false);
			graphics.text(this.font, PREVIEW_LINE_1, x + 48, boxY + 6, 0xFFFFFFFF, true);

			graphics.text(this.font, "After:", x + 8, boxY + 22, 0xFF4ADE80, false);
			graphics.text(this.font, cachedAfterPreview, x + 48, boxY + 22, 0xFFFFFFFF, true);
		} finally {
			graphics.disableScissor();
		}
	}

	private void renderLivePreviewBox(GuiGraphicsExtractor graphics, int x, int y, int width, int height) {
		if (height < 26 || width < 80) {
			return;
		}
		float scale = windowManager.getFontScale();
		int lineSpacing = windowManager.getLineSpacing();
		CompactFormatOptions options = windowManager.getCompactFormatOptions();
		int bgAlpha = Math.round(MultiChatHudRenderer.PANEL_BG_BASE_ALPHA * windowManager.getOverlayOpacity());

		graphics.text(
				this.font,
				"Live Preview (" + Math.round(scale * 100.0f) + "% | " + lineSpacing + "px spacing)",
				x,
				y,
				0xFF94A3B8,
				false
		);

		int boxY = y + 11;
		int boxH = Math.max(18, height - 11);
		if (bgAlpha > 0) {
			graphics.fill(x, boxY, x + width, boxY + boxH, (bgAlpha << 24) | MultiChatHudRenderer.PANEL_BG_RGB);
		}
		graphics.fill(x, boxY, x + 3, boxY + boxH, 0xFF22C55E);
		graphics.fill(x, boxY, x + width, boxY + 1, 0x33FFFFFF);
		graphics.fill(x, boxY + boxH - 1, x + width, boxY + boxH, 0x33FFFFFF);
		graphics.fill(x + width - 1, boxY, x + width, boxY + boxH, 0x33FFFFFF);

		int contentLeft = x + 7;
		int contentTop = boxY + 4;
		int pixelWrapWidth = Math.max(20, width - 12);
		int scaledWrapWidth = MultiChatHudRenderer.computeScaledWrapWidth(pixelWrapWidth, scale);
		int quantizedScale = Math.round(scale * 100.0f);

		if (cachedPreviewWrapWidth != scaledWrapWidth
				|| cachedPreviewQuantizedScale != quantizedScale
				|| !options.equals(cachedPreviewOptions)) {
			cachedPreviewWrapWidth = scaledWrapWidth;
			cachedPreviewQuantizedScale = quantizedScale;
			cachedPreviewOptions = options;
			cachedAfterPreview = CompactTextFormatter.format(PREVIEW_LINE_1, ChatChannel.GUILD, options, true);
			List<FormattedCharSequence> rebuilt = new ArrayList<>();
			rebuilt.addAll(this.font.split(cachedAfterPreview, scaledWrapWidth));
			rebuilt.addAll(this.font.split(PREVIEW_LINE_2, scaledWrapWidth));
			cachedPreviewLines = rebuilt;
		}

		graphics.enableScissor(x + 3, boxY + 1, x + width - 1, boxY + boxH - 1);
		try {
			graphics.pose().pushMatrix();
			graphics.pose().translate(contentLeft, contentTop);
			graphics.pose().scale(scale, scale);
			try {
				int lineStep = this.font.lineHeight + lineSpacing;
				int drawY = 0;
				for (FormattedCharSequence line : cachedPreviewLines) {
					graphics.text(this.font, line, 0, drawY, 0xFFFFFFFF, true);
					drawY += lineStep;
				}
			} finally {
				graphics.pose().popMatrix();
			}
		} finally {
			graphics.disableScissor();
		}
	}

	private static void cycleWindowDisplayOverride(ChatWindow window) {
		OverlayDisplayMode current = window.getDisplayModeOverride();
		if (current == null) {
			window.setDisplayModeOverride(OverlayDisplayMode.AUTO_FADE);
		} else {
			OverlayDisplayMode[] values = OverlayDisplayMode.values();
			int nextIdx = current.ordinal() + 1;
			window.setDisplayModeOverride(nextIdx < values.length ? values[nextIdx] : null);
		}
	}

	private void stepFadeTimeout(int direction) {
		int current = config.getDefaultFadeTimeoutSeconds();
		int idx = 0;
		for (int i = 0; i < FADE_TIMEOUT_STEPS.length; i++) {
			if (FADE_TIMEOUT_STEPS[i] <= current) {
				idx = i;
			}
		}
		int nextIdx = Math.max(0, Math.min(FADE_TIMEOUT_STEPS.length - 1, idx + direction));
		int nextTimeout = FADE_TIMEOUT_STEPS[nextIdx];
		config.setDefaultFadeTimeoutSeconds(nextTimeout);
		for (ChatWindow window : windowManager.getWindows()) {
			window.setFadeTimeoutSeconds(nextTimeout);
		}
		saveConfig();
		rebuildWidgets();
	}

	private void saveConfig() {
		config.captureFrom(windowManager);
		SkyChatConfig.save(configPath, config);
	}

	@Override
	public void onClose() {
		saveConfig();
		if (this.minecraft != null && this.minecraft.gui != null) {
			this.minecraft.gui.setScreen(this.parent);
		}
	}

	@Override
	public void removed() {
		saveConfig();
		super.removed();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	private enum Tab {
		OVERLAY,
		FORMATTING,
		HISTORY,
		WINDOWS
	}

	private final class OverlayOpacitySlider extends AbstractSliderButton {
		OverlayOpacitySlider(int x, int y, int width, int height, float initialOpacity) {
			super(x, y, width, height, Component.empty(), Math.max(0.0, Math.min(1.0, initialOpacity)));
			updateMessage();
		}

		@Override
		protected void updateMessage() {
			int pct = (int) Math.round(this.value * 100.0);
			setMessage(Component.literal("Opacity: " + pct + "%"));
		}

		@Override
		protected void applyValue() {
			float opacity = (float) (Math.round(this.value * 20.0) / 20.0);
			windowManager.setOverlayOpacity(opacity);
			saveConfig();
		}
	}

	private final class FontScaleSlider extends AbstractSliderButton {
		FontScaleSlider(int x, int y, int width, int height, float initialScale) {
			super(x, y, width, height, Component.empty(), scaleToNormalized(initialScale));
			updateMessage();
		}

		private static double scaleToNormalized(float scale) {
			float range = SkyChatConfig.MAX_FONT_SCALE - SkyChatConfig.MIN_FONT_SCALE;
			return Math.max(0.0, Math.min(1.0, (scale - SkyChatConfig.MIN_FONT_SCALE) / range));
		}

		private float normalizedToScale() {
			float range = SkyChatConfig.MAX_FONT_SCALE - SkyChatConfig.MIN_FONT_SCALE;
			float raw = SkyChatConfig.MIN_FONT_SCALE + (float) (this.value * range);
			return SkyChatConfig.clampFontScale(Math.round(raw / SkyChatConfig.FONT_SCALE_STEP) * SkyChatConfig.FONT_SCALE_STEP);
		}

		@Override
		protected void updateMessage() {
			int pct = Math.round(normalizedToScale() * 100.0f);
			setMessage(Component.literal("Font Size: " + pct + "%"));
		}

		@Override
		protected void applyValue() {
			windowManager.setFontScale(normalizedToScale());
			saveConfig();
		}
	}

	private final class LineSpacingSlider extends AbstractSliderButton {
		LineSpacingSlider(int x, int y, int width, int height, int initialSpacing) {
			super(x, y, width, height, Component.empty(), spacingToNormalized(initialSpacing));
			updateMessage();
		}

		private static double spacingToNormalized(int spacing) {
			int range = SkyChatConfig.MAX_LINE_SPACING - SkyChatConfig.MIN_LINE_SPACING;
			return Math.max(0.0, Math.min(1.0, (double) (spacing - SkyChatConfig.MIN_LINE_SPACING) / range));
		}

		private int normalizedToSpacing() {
			int range = SkyChatConfig.MAX_LINE_SPACING - SkyChatConfig.MIN_LINE_SPACING;
			return SkyChatConfig.clampLineSpacing(
					SkyChatConfig.MIN_LINE_SPACING + (int) Math.round(this.value * range)
			);
		}

		@Override
		protected void updateMessage() {
			setMessage(Component.literal("Line Spacing: " + normalizedToSpacing() + "px"));
		}

		@Override
		protected void applyValue() {
			windowManager.setLineSpacing(normalizedToSpacing());
			saveConfig();
		}
	}

	private final class DividerGapSlider extends AbstractSliderButton {
		DividerGapSlider(int x, int y, int width, int height, int initialMinutes) {
			super(x, y, width, height, Component.empty(), minutesToNormalized(initialMinutes));
			updateMessage();
		}

		private static double minutesToNormalized(int minutes) {
			int range = TimeDividerPlanner.MAX_GAP_MINUTES - TimeDividerPlanner.MIN_GAP_MINUTES;
			return Math.max(0.0, Math.min(1.0, (double) (minutes - TimeDividerPlanner.MIN_GAP_MINUTES) / range));
		}

		private int normalizedToMinutes() {
			int range = TimeDividerPlanner.MAX_GAP_MINUTES - TimeDividerPlanner.MIN_GAP_MINUTES;
			return TimeDividerPlanner.clampGapMinutes(
					TimeDividerPlanner.MIN_GAP_MINUTES + (int) Math.round(this.value * range)
			);
		}

		@Override
		protected void updateMessage() {
			setMessage(Component.literal("Divider Gap: " + normalizedToMinutes() + "m"));
		}

		@Override
		protected void applyValue() {
			windowManager.setTimeDividerGapMinutes(normalizedToMinutes());
			saveConfig();
		}
	}

	private final class HistoryRetentionSlider extends AbstractSliderButton {
		HistoryRetentionSlider(int x, int y, int width, int height, int initialDays) {
			super(x, y, width, height, Component.empty(), daysToNormalized(initialDays));
			updateMessage();
		}

		private static double daysToNormalized(int days) {
			int range = ChatHistoryStorage.MAX_RETENTION_DAYS - ChatHistoryStorage.MIN_RETENTION_DAYS;
			return Math.max(0.0, Math.min(1.0, (double) (days - ChatHistoryStorage.MIN_RETENTION_DAYS) / range));
		}

		private int normalizedToDays() {
			int range = ChatHistoryStorage.MAX_RETENTION_DAYS - ChatHistoryStorage.MIN_RETENTION_DAYS;
			return ChatHistoryStorage.clampRetentionDays(
					ChatHistoryStorage.MIN_RETENTION_DAYS + (int) Math.round(this.value * range)
			);
		}

		@Override
		protected void updateMessage() {
			int days = normalizedToDays();
			setMessage(Component.literal("Retention: " + (days == 0 ? "Forever" : days + "d")));
		}

		@Override
		protected void applyValue() {
			windowManager.setHistoryRetentionDays(normalizedToDays());
			saveConfig();
		}
	}

	private final class MaxSavedMessagesSlider extends AbstractSliderButton {
		MaxSavedMessagesSlider(int x, int y, int width, int height, int initialMax) {
			super(x, y, width, height, Component.empty(), countToNormalized(initialMax));
			updateMessage();
		}

		private static double countToNormalized(int count) {
			int range = ChatHistoryStorage.MAX_SAVED_MESSAGES - ChatHistoryStorage.MIN_SAVED_MESSAGES;
			return Math.max(0.0, Math.min(1.0, (double) (count - ChatHistoryStorage.MIN_SAVED_MESSAGES) / range));
		}

		private int normalizedToCount() {
			int range = ChatHistoryStorage.MAX_SAVED_MESSAGES - ChatHistoryStorage.MIN_SAVED_MESSAGES;
			int raw = ChatHistoryStorage.MIN_SAVED_MESSAGES + (int) Math.round(this.value * range);
			int stepped = Math.round(raw / 50.0f) * 50;
			return ChatHistoryStorage.clampMaxSaved(stepped);
		}

		@Override
		protected void updateMessage() {
			setMessage(Component.literal("Max Saved / Window: " + normalizedToCount()));
		}

		@Override
		protected void applyValue() {
			windowManager.setMaxSavedMessagesPerWindow(normalizedToCount());
			saveConfig();
		}
	}
}
