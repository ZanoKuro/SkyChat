package dev.zanokuro.skychat.hud;

import com.mojang.blaze3d.platform.InputConstants;
import dev.zanokuro.skychat.SkyChatClient;
import dev.zanokuro.skychat.config.SkyChatConfig;
import dev.zanokuro.skychat.model.ChatChannel;
import dev.zanokuro.skychat.model.ChatMessage;
import dev.zanokuro.skychat.model.OverlayDisplayMode;
import dev.zanokuro.skychat.model.WindowBounds;
import dev.zanokuro.skychat.parser.HypixelChatParser;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Interactive drag-and-drop HUD layout editor ({@code Right Shift} or {@code /skychat hud}).
 * Supports dragging windows to move, dragging the bottom-right corner to resize,
 * right-clicking for quick settings (channels, opacity, visibility), rendering mock SkyBlock
 * preview messages, and persisting normalized {@code 0.0f - 1.0f} coordinates to {@code config/skychat.json}.
 */
public final class HudEditScreen extends Screen {

	private static final int RESIZE_HANDLE_SIZE = 12;
	private static final float[] OPACITY_STEPS = {0.40f, 0.60f, 0.85f, 1.00f};

	private static final int POPUP_WIDTH = 192;
	private static final int POPUP_PADDING = 6;
	private static final int POPUP_ROW_H = 16;
	private static final int RESET_BTN_WIDTH = 36;

	private final Screen parent;
	private final ChatWindowManager windowManager;
	private final MultiChatHudRenderer hudRenderer;
	private final HypixelChatParser parser;
	private final SkyChatConfig config;
	private final Path configPath;

	// Lightweight per-window preview cache so editing never pollutes live chat history
	private final Map<String, ChatWindow> previewWindows = new HashMap<>();

	private ChatWindow activeWindow;
	private DragMode dragMode = DragMode.NONE;

	// Right-click quick settings popup state
	private ChatWindow contextWindow;
	private int contextX;
	private int contextY;
	private boolean draggingFontSlider;

	public HudEditScreen(
			Screen parent,
			ChatWindowManager windowManager,
			MultiChatHudRenderer hudRenderer,
			HypixelChatParser parser,
			SkyChatConfig config,
			Path configPath
	) {
		super(Component.literal("SkyChat — HUD Layout Editor"));
		this.parent = parent;
		this.windowManager = Objects.requireNonNull(windowManager, "windowManager must not be null");
		this.hudRenderer = Objects.requireNonNull(hudRenderer, "hudRenderer must not be null");
		this.parser = Objects.requireNonNull(parser, "parser must not be null");
		this.config = Objects.requireNonNull(config, "config must not be null");
		this.configPath = configPath;
		rebuildPreviewWindows();
	}

	@Override
	protected void init() {
		int btnWidth = 80;
		int gap = 6;
		int totalWidth = btnWidth * 4 + gap * 3;
		int startX = (this.width - totalWidth) / 2;
		int barY = this.height - 28;

		addRenderableWidget(Button.builder(Component.literal("Settings..."), btn -> {
					saveLayout();
					if (this.minecraft != null && this.minecraft.gui != null) {
						this.minecraft.gui.setScreen(SkyChatClient.createConfigScreen(this));
					}
				})
				.bounds(startX, barY, btnWidth, 20)
				.build());

		addRenderableWidget(Button.builder(Component.literal("Filters..."), btn -> {
					saveLayout();
					if (this.minecraft != null && this.minecraft.gui != null) {
						this.minecraft.gui.setScreen(new dev.zanokuro.skychat.filter.FilterManagerScreen(
								this,
								SkyChatClient.getFilterEngine(),
								windowManager,
								SkyChatClient.getFilterConfigPath()
						));
					}
				})
				.bounds(startX + btnWidth + gap, barY, btnWidth, 20)
				.build());

		addRenderableWidget(Button.builder(Component.literal("Reset Layout"), btn -> {
					windowManager.loadDefaultWindows();
					contextWindow = null;
					activeWindow = null;
					rebuildPreviewWindows();
					saveLayout();
				})
				.bounds(startX + (btnWidth + gap) * 2, barY, btnWidth, 20)
				.build());

		addRenderableWidget(Button.builder(
						Component.literal("Save & Close").withStyle(ChatFormatting.GREEN),
						btn -> onClose())
				.bounds(startX + (btnWidth + gap) * 3, barY, btnWidth, 20)
				.build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		// Subtle editor overlay
		graphics.fill(0, 0, this.width, this.height, 0x55080A0E);

		// Subtle alignment guide lines while dragging or resizing
		if (dragMode != DragMode.NONE) {
			graphics.fill(this.width / 2, 0, this.width / 2 + 1, this.height, 0x28FFFFFF);
			graphics.fill(0, this.height / 2, this.width, this.height / 2 + 1, 0x28FFFFFF);
		}

		// Top instruction banner
		graphics.fill(0, 0, this.width, 22, 0xB80E1117);
		graphics.centeredText(
				this.font,
				Component.literal("SkyChat HUD Editor — Drag to move | Drag corner to resize | Right-click for settings"),
				this.width / 2,
				7,
				0xFFE2E8F0
		);

		long now = windowManager.nowMillis();

		// Render each window with mock messages if currently empty
		for (ChatWindow realWindow : windowManager.getWindows()) {
			ChatWindow renderTarget = resolveRenderWindow(realWindow);
			hudRenderer.renderWindow(graphics, this.font, renderTarget, this.width, this.height, now, true, true);

			WindowBounds bounds = realWindow.getBounds();
			int x = bounds.pixelX(this.width);
			int y = bounds.pixelY(this.height);
			int w = bounds.pixelWidth(this.width);
			int h = bounds.pixelHeight(this.height);

			boolean isSelected = realWindow == activeWindow || realWindow == contextWindow;
			boolean isHovered = bounds.contains(mouseX, mouseY, this.width, this.height);

			// Highlight border for active/hovered/hidden windows
			int outlineColor = !realWindow.isVisible()
					? 0xCCEF4444
					: (isSelected ? 0xFFF59E0B : (isHovered ? 0xAA38BDF8 : 0x55FFFFFF));
			drawOutline(graphics, x, y, w, h, outlineColor);

			if (!realWindow.isVisible()) {
				graphics.text(this.font, "[HIDDEN]", x + w - 48, y + 3, 0xFFEF4444, true);
			}

			// Bottom-right corner resize handle
			int handleX = x + w - RESIZE_HANDLE_SIZE;
			int handleY = y + h - RESIZE_HANDLE_SIZE;
			boolean handleHovered = isInResizeHandle(realWindow, mouseX, mouseY);
			int handleColor = handleHovered || (realWindow == activeWindow && dragMode == DragMode.RESIZE)
					? 0xFFF59E0B
					: 0xCC94A3B8;
			graphics.fill(handleX + 3, y + h - 3, x + w - 2, y + h - 2, handleColor);
			graphics.fill(x + w - 3, handleY + 3, x + w - 2, y + h - 2, handleColor);
			graphics.fill(handleX + 6, y + h - 6, x + w - 4, y + h - 4, handleColor);
		}

		super.extractRenderState(graphics, mouseX, mouseY, partialTick);

		// Render right-click quick settings popup on top of everything
		if (contextWindow != null) {
			renderContextPopup(graphics, mouseX, mouseY);
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		double mouseX = event.x();
		double mouseY = event.y();
		int button = event.button();

		// Handle clicks inside open quick-settings popup first
		if (contextWindow != null) {
			if (handleContextPopupClick(mouseX, mouseY, button)) {
				return true;
			}
			contextWindow = null;
		}

		// Let footer buttons handle clicks before window hit-testing
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}

		ChatWindow hit = findWindowAt(mouseX, mouseY);
		if (hit == null) {
			activeWindow = null;
			dragMode = DragMode.NONE;
			return false;
		}

		// Right-click opens quick settings popup
		if (button == InputConstants.MOUSE_BUTTON_RIGHT) {
			draggingFontSlider = false;
			dragMode = DragMode.NONE;
			setDragging(false);
			openContextPopup(hit, (int) mouseX, (int) mouseY);
			return true;
		}

		// Left-click starts resize (corner handle) or move drag
		if (button == InputConstants.MOUSE_BUTTON_LEFT) {
			activeWindow = hit;
			dragMode = isInResizeHandle(hit, mouseX, mouseY) ? DragMode.RESIZE : DragMode.MOVE;
			setDragging(true);
			return true;
		}

		return false;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double deltaX, double deltaY) {
		if (draggingFontSlider && contextWindow != null && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			applyPopupFontSliderX(event.x());
			return true;
		}
		if (activeWindow != null && dragMode != DragMode.NONE && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			WindowBounds current = activeWindow.getBounds();
			WindowBounds updated = dragMode == DragMode.MOVE
					? current.translatedByPixels(deltaX, deltaY, this.width, this.height)
					: current.resizedByPixels(deltaX, deltaY, this.width, this.height);
			activeWindow.setBounds(updated);
			syncPreviewWindow(activeWindow);
			return true;
		}
		return super.mouseDragged(event, deltaX, deltaY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			if (draggingFontSlider) {
				draggingFontSlider = false;
				setDragging(false);
				saveLayout();
				return true;
			}
			if (dragMode != DragMode.NONE) {
				dragMode = DragMode.NONE;
				setDragging(false);
				saveLayout();
				return true;
			}
		}
		return super.mouseReleased(event);
	}

	private void openContextPopup(ChatWindow window, int x, int y) {
		this.contextWindow = window;
		int popupHeight = computePopupHeight();
		this.contextX = Math.max(4, Math.min(this.width - POPUP_WIDTH - 4, x));
		this.contextY = Math.max(24, Math.min(this.height - popupHeight - 32, y));
	}

	private int computePopupHeight() {
		// Title + Visible + Opacity + Display Mode + Font Size Slider + Channels header + 7 channels
		return POPUP_PADDING * 2 + POPUP_ROW_H * (6 + ChatChannel.values().length);
	}

	private void renderContextPopup(GuiGraphicsExtractor graphics, int mouseX, int mouseY) {
		int popupH = computePopupHeight();
		int x = contextX;
		int y = contextY;

		graphics.fill(x, y, x + POPUP_WIDTH, y + popupH, 0xF012151C);
		drawOutline(graphics, x, y, POPUP_WIDTH, popupH, 0xFF38BDF8);

		int rowY = y + POPUP_PADDING;
		graphics.text(this.font, contextWindow.getTitle() + " Settings", x + POPUP_PADDING, rowY + 3, 0xFFF8FAFC, true);
		rowY += POPUP_ROW_H;

		// Row 1: Visible toggle
		String visLabel = "Visible: " + (contextWindow.isVisible() ? "ON" : "OFF");
		drawPopupRow(graphics, x, rowY, mouseX, mouseY, visLabel,
				contextWindow.isVisible() ? 0xFF4ADE80 : 0xFFEF4444);
		rowY += POPUP_ROW_H;

		// Row 2: Opacity step
		int opacityPct = Math.round(contextWindow.getOpacity() * 100.0f);
		drawPopupRow(graphics, x, rowY, mouseX, mouseY, "Opacity: " + opacityPct + "% (click)", 0xFFE2E8F0);
		rowY += POPUP_ROW_H;

		// Row 3: Per-window Overlay Display Mode override
		OverlayDisplayMode override = contextWindow.getDisplayModeOverride();
		String modeLabel = "Mode: " + (override == null ? "Inherit Global" : override.displayName());
		drawPopupRow(graphics, x, rowY, mouseX, mouseY, modeLabel, 0xFF38BDF8);
		rowY += POPUP_ROW_H;

		// Row 4: Per-window Font Size Slider (50% - 200%) + Reset to Global button
		renderPopupFontSliderRow(graphics, x, rowY, mouseX, mouseY);
		rowY += POPUP_ROW_H;

		// Row 5: Channels label
		graphics.text(this.font, "Subscribed Channels:", x + POPUP_PADDING, rowY + 4, 0xFF94A3B8, false);
		rowY += POPUP_ROW_H;

		for (ChatChannel channel : ChatChannel.values()) {
			boolean subscribed = contextWindow.subscribesTo(channel);
			String label = (subscribed ? "[x] " : "[ ] ") + channel.displayName();
			int color = subscribed ? channel.accentColor() : 0xFF94A3B8;
			drawPopupRow(graphics, x, rowY, mouseX, mouseY, label, color);
			rowY += POPUP_ROW_H;
		}
	}

	private void renderPopupFontSliderRow(GuiGraphicsExtractor graphics, int popupX, int rowY, int mouseX, int mouseY) {
		int sliderX = popupX + POPUP_PADDING;
		int sliderW = getPopupSliderWidth();
		int sliderTop = rowY + 1;
		int sliderBottom = rowY + POPUP_ROW_H - 1;

		float effectiveScale = contextWindow.resolveFontScale(windowManager.getFontScale());
		float norm = (effectiveScale - SkyChatConfig.MIN_FONT_SCALE)
				/ (SkyChatConfig.MAX_FONT_SCALE - SkyChatConfig.MIN_FONT_SCALE);
		norm = Math.max(0.0f, Math.min(1.0f, norm));

		// Slider track + active fill + knob
		graphics.fill(sliderX, sliderTop, sliderX + sliderW, sliderBottom, 0xCC1E293B);
		int fillW = Math.round(norm * sliderW);
		graphics.fill(sliderX, sliderTop, sliderX + fillW, sliderBottom, 0x663B82F6);
		int knobX = Math.max(sliderX, Math.min(sliderX + sliderW - 3, sliderX + fillW - 1));
		graphics.fill(knobX, sliderTop, knobX + 3, sliderBottom, 0xFFF8FAFC);

		int pct = Math.round(effectiveScale * 100.0f);
		String label = contextWindow.getFontScaleOverride() == null
				? "Font: " + pct + "% (Global)"
				: "Font: " + pct + "%";
		graphics.centeredText(this.font, label, sliderX + sliderW / 2, rowY + 4, 0xFFF8FAFC);

		// Reset to Global button
		int resetX = sliderX + sliderW + 4;
		boolean hasOverride = contextWindow.getFontScaleOverride() != null;
		boolean resetHovered = mouseX >= resetX && mouseX <= resetX + RESET_BTN_WIDTH
				&& mouseY >= sliderTop && mouseY <= sliderBottom;
		int resetBg = hasOverride ? (resetHovered ? 0x88F59E0B : 0x55F59E0B) : 0x33475569;
		graphics.fill(resetX, sliderTop, resetX + RESET_BTN_WIDTH, sliderBottom, resetBg);
		graphics.centeredText(
				this.font,
				"Reset",
				resetX + RESET_BTN_WIDTH / 2,
				rowY + 4,
				hasOverride ? 0xFFF8FAFC : 0xFF64748B
		);
	}

	private int getPopupSliderWidth() {
		return POPUP_WIDTH - (POPUP_PADDING * 2) - RESET_BTN_WIDTH - 4;
	}

	private void applyPopupFontSliderX(double mouseX) {
		int sliderX = contextX + POPUP_PADDING;
		int sliderW = getPopupSliderWidth();
		double norm = Math.max(0.0, Math.min(1.0, (mouseX - sliderX) / (double) sliderW));
		float range = SkyChatConfig.MAX_FONT_SCALE - SkyChatConfig.MIN_FONT_SCALE;
		float raw = SkyChatConfig.MIN_FONT_SCALE + (float) (norm * range);
		float stepped = SkyChatConfig.clampFontScale(
				Math.round(raw / SkyChatConfig.FONT_SCALE_STEP) * SkyChatConfig.FONT_SCALE_STEP
		);
		contextWindow.setFontScaleOverride(stepped);
		syncPreviewWindow(contextWindow);
	}

	private void drawPopupRow(
			GuiGraphicsExtractor graphics,
			int popupX,
			int rowY,
			int mouseX,
			int mouseY,
			String text,
			int textColor
	) {
		boolean hovered = mouseX >= popupX + 2 && mouseX <= popupX + POPUP_WIDTH - 2
				&& mouseY >= rowY && mouseY < rowY + POPUP_ROW_H;
		if (hovered) {
			graphics.fill(popupX + 2, rowY, popupX + POPUP_WIDTH - 2, rowY + POPUP_ROW_H, 0x3338BDF8);
		}
		graphics.text(this.font, text, popupX + POPUP_PADDING, rowY + 4, textColor, false);
	}

	private boolean handleContextPopupClick(double mouseX, double mouseY, int button) {
		int popupH = computePopupHeight();
		if (mouseX < contextX || mouseX > contextX + POPUP_WIDTH
				|| mouseY < contextY || mouseY > contextY + popupH) {
			return false;
		}
		if (button != InputConstants.MOUSE_BUTTON_LEFT) {
			return true;
		}

		int relY = (int) mouseY - (contextY + POPUP_PADDING);
		int rowIndex = relY / POPUP_ROW_H;

		if (rowIndex == 1) {
			// Toggle visibility
			contextWindow.setVisible(!contextWindow.isVisible());
			syncPreviewWindow(contextWindow);
			saveLayout();
			return true;
		}
		if (rowIndex == 2) {
			// Cycle opacity
			float current = contextWindow.getOpacity();
			float next = OPACITY_STEPS[0];
			for (float step : OPACITY_STEPS) {
				if (step > current + 0.02f) {
					next = step;
					break;
				}
			}
			contextWindow.setOpacity(next);
			syncPreviewWindow(contextWindow);
			saveLayout();
			return true;
		}
		if (rowIndex == 3) {
			// Cycle per-window OverlayDisplayMode override (Inherit -> AUTO_FADE -> ALWAYS_VISIBLE -> CHAT_OPEN_ONLY -> Inherit)
			OverlayDisplayMode current = contextWindow.getDisplayModeOverride();
			if (current == null) {
				contextWindow.setDisplayModeOverride(OverlayDisplayMode.AUTO_FADE);
			} else {
				OverlayDisplayMode[] values = OverlayDisplayMode.values();
				int nextIdx = current.ordinal() + 1;
				contextWindow.setDisplayModeOverride(nextIdx < values.length ? values[nextIdx] : null);
			}
			saveLayout();
			return true;
		}

		if (rowIndex == 4) {
			int sliderX = contextX + POPUP_PADDING;
			int sliderW = getPopupSliderWidth();
			int resetX = sliderX + sliderW + 4;
			if (mouseX >= resetX && mouseX <= resetX + RESET_BTN_WIDTH) {
				contextWindow.setFontScaleOverride(null);
				syncPreviewWindow(contextWindow);
				saveLayout();
			} else if (mouseX >= sliderX && mouseX <= sliderX + sliderW) {
				draggingFontSlider = true;
				setDragging(true);
				applyPopupFontSliderX(mouseX);
				saveLayout();
			}
			return true;
		}

		int channelIdx = rowIndex - 6;
		ChatChannel[] allChannels = ChatChannel.values();
		if (channelIdx >= 0 && channelIdx < allChannels.length) {
			ChatChannel target = allChannels[channelIdx];
			Set<ChatChannel> updated = EnumSet.noneOf(ChatChannel.class);
			updated.addAll(contextWindow.getSubscribedChannels());
			if (!updated.remove(target)) {
				updated.add(target);
			}
			contextWindow.setSubscribedChannels(updated);
			rebuildPreviewWindows();
			saveLayout();
			return true;
		}
		return true;
	}

	private ChatWindow findWindowAt(double mouseX, double mouseY) {
		List<ChatWindow> windows = windowManager.getWindows();
		for (int i = windows.size() - 1; i >= 0; i--) {
			ChatWindow window = windows.get(i);
			if (window.getBounds().contains(mouseX, mouseY, this.width, this.height)) {
				return window;
			}
		}
		return null;
	}

	private boolean isInResizeHandle(ChatWindow window, double mouseX, double mouseY) {
		WindowBounds bounds = window.getBounds();
		int right = bounds.pixelX(this.width) + bounds.pixelWidth(this.width);
		int bottom = bounds.pixelY(this.height) + bounds.pixelHeight(this.height);
		return mouseX >= right - RESIZE_HANDLE_SIZE && mouseX <= right
				&& mouseY >= bottom - RESIZE_HANDLE_SIZE && mouseY <= bottom;
	}

	private ChatWindow resolveRenderWindow(ChatWindow realWindow) {
		if (!realWindow.isEmpty()) {
			return realWindow;
		}
		ChatWindow preview = previewWindows.get(realWindow.getId());
		if (preview == null) {
			preview = createPreviewWindow(realWindow);
			previewWindows.put(realWindow.getId(), preview);
		}
		return preview;
	}

	private void rebuildPreviewWindows() {
		previewWindows.clear();
		for (ChatWindow real : windowManager.getWindows()) {
			previewWindows.put(real.getId(), createPreviewWindow(real));
		}
	}

	private void syncPreviewWindow(ChatWindow real) {
		ChatWindow preview = previewWindows.get(real.getId());
		if (preview != null) {
			preview.setBounds(real.getBounds());
			preview.setOpacity(real.getOpacity());
			preview.setVisible(real.isVisible());
			preview.setTitle(real.getTitle());
			preview.setAccentColor(real.getAccentColor());
			preview.setFontScaleOverride(real.getFontScaleOverride());
		}
	}

	private ChatWindow createPreviewWindow(ChatWindow real) {
		ChatWindow preview = new ChatWindow(
				"preview_" + real.getId(),
				real.getTitle(),
				real.getAccentColor(),
				real.getSubscribedChannels(),
				real.getBounds(),
				real.getOpacity(),
				real.getFadeTimeoutSeconds(),
				real.getMaxMessages(),
				true
		);
		preview.setFontScaleOverride(real.getFontScaleOverride());

		long now = windowManager.nowMillis();
		List<Component> samples = buildMockSamplesFor(real);
		for (Component sample : samples) {
			ChatMessage parsed = parser.parse(sample);
			preview.addMessage(parsed, now);
		}
		return preview;
	}

	private List<Component> buildMockSamplesFor(ChatWindow window) {
		List<Component> samples = new ArrayList<>();
		Set<ChatChannel> channels = window.getSubscribedChannels();

		if (channels.contains(ChatChannel.GUILD)) {
			samples.add(Component.literal("Guild > ").withStyle(ChatFormatting.DARK_GREEN)
					.append(Component.literal("[MVP++] ZanoKuro [GM]").withStyle(ChatFormatting.GOLD))
					.append(Component.literal(": Anyone running M7?").withStyle(ChatFormatting.WHITE)));
		}
		if (channels.contains(ChatChannel.OFFICER)) {
			samples.add(Component.literal("Officer > ").withStyle(ChatFormatting.DARK_AQUA)
					.append(Component.literal("[MVP+] LeadMod").withStyle(ChatFormatting.AQUA))
					.append(Component.literal(": Event starts in 5m!").withStyle(ChatFormatting.WHITE)));
		}
		if (channels.contains(ChatChannel.PARTY)) {
			samples.add(Component.literal("Party > ").withStyle(ChatFormatting.BLUE)
					.append(Component.literal("[VIP+] Mage").withStyle(ChatFormatting.GREEN))
					.append(Component.literal(": Ready! Warping in.").withStyle(ChatFormatting.WHITE)));
		}
		if (channels.contains(ChatChannel.COOP)) {
			samples.add(Component.literal("Co-op > ").withStyle(ChatFormatting.AQUA)
					.append(Component.literal("[MVP] Buddy").withStyle(ChatFormatting.AQUA))
					.append(Component.literal(": Collected minions!").withStyle(ChatFormatting.WHITE)));
		}
		if (channels.contains(ChatChannel.DM)) {
			samples.add(Component.literal("From ").withStyle(ChatFormatting.LIGHT_PURPLE)
					.append(Component.literal("[YOUTUBE] Trader").withStyle(ChatFormatting.RED))
					.append(Component.literal(": Meet me in Hub 1!").withStyle(ChatFormatting.GRAY)));
		}
		if (channels.contains(ChatChannel.SKYBLOCK_SYSTEM) || samples.isEmpty()) {
			samples.add(Component.literal("CRAZY RARE DROP! ").withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD)
					.append(Component.literal("(Necron's Handle)").withStyle(ChatFormatting.GOLD)));
		}
		return samples;
	}

	private void saveLayout() {
		config.captureFrom(windowManager);
		SkyChatConfig.save(configPath, config);
	}

	private static void drawOutline(GuiGraphicsExtractor graphics, int x, int y, int w, int h, int color) {
		graphics.fill(x, y, x + w, y + 1, color);
		graphics.fill(x, y + h - 1, x + w, y + h, color);
		graphics.fill(x, y, x + 1, y + h, color);
		graphics.fill(x + w - 1, y, x + w, y + h, color);
	}

	@Override
	public void onClose() {
		resetDragAndSave();
		if (this.minecraft != null && this.minecraft.gui != null) {
			this.minecraft.gui.setScreen(this.parent);
		}
	}

	@Override
	public void removed() {
		resetDragAndSave();
		super.removed();
	}

	private void resetDragAndSave() {
		dragMode = DragMode.NONE;
		draggingFontSlider = false;
		activeWindow = null;
		contextWindow = null;
		setDragging(false);
		saveLayout();
		hudRenderer.invalidateAllCaches();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	private enum DragMode {
		NONE,
		MOVE,
		RESIZE
	}
}
