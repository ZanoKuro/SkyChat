package dev.zanokuro.skychat.filter;

import dev.zanokuro.skychat.config.FilterConfigStorage;
import dev.zanokuro.skychat.hud.ChatWindow;
import dev.zanokuro.skychat.hud.ChatWindowManager;
import dev.zanokuro.skychat.model.ChatChannel;
import dev.zanokuro.skychat.model.FilterRule;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Interactive filter management screen ({@code /skychat filters}) supporting creating, editing,
 * deleting, toggling, and priority-reordering {@link FilterRule}s with a Live Filter Tester.
 */
public final class FilterManagerScreen extends Screen {

	private static final int[] HIGHLIGHT_PRESETS = {
			0x55F59E0B, // Gold
			0x55EF4444, // Red
			0x5522C55E, // Green
			0x5506B6D4, // Aqua
			0x55EC4899  // Pink
	};
	private static final String[] HIGHLIGHT_LABELS = {
			"Gold", "Red", "Green", "Aqua", "Pink"
	};

	private static final int ROWS_PER_PAGE = 7;

	private final Screen parent;
	private final CustomFilterEngine filterEngine;
	private final ChatWindowManager windowManager;
	private final Path configPath;

	private final List<FilterRule> rules;
	private int selectedIndex;
	private int listScrollOffset;

	// Editor draft state (only compiled when edited — never inside extractRenderState)
	private String draftId = "";
	private String draftName = "";
	private String draftPattern = "";
	private boolean draftEnabled = true;
	private int draftPriority = 10;
	private ChatChannel draftSourceChannel; // null = All Channels
	private MatchType draftMatchType = MatchType.CONTAINS;
	private boolean draftCaseSensitive = false;
	private FilterAction draftAction = FilterAction.HIDE;
	private String draftTargetWindowId = ChatWindowManager.DROPS_WINDOW_ID;
	private int draftHighlightColor = FilterRule.DEFAULT_HIGHLIGHT_COLOR;
	private boolean draftPlaySound = false;
	private String testerSampleText = "CRAZY RARE DROP! (Necron's Handle) (+245% Magic Find!)";

	private EditBox nameBox;
	private EditBox patternBox;
	private EditBox testerBox;

	private CustomFilterEngine.TestResult cachedTestResult = new CustomFilterEngine.TestResult(false, null);
	private String cachedValidationError;
	private String statusMessage = "";

	public FilterManagerScreen(
			Screen parent,
			CustomFilterEngine filterEngine,
			ChatWindowManager windowManager,
			Path configPath
	) {
		super(Component.literal("SkyChat — Custom Chat Filters"));
		this.parent = parent;
		this.filterEngine = Objects.requireNonNull(filterEngine, "filterEngine must not be null");
		this.windowManager = Objects.requireNonNull(windowManager, "windowManager must not be null");
		this.configPath = configPath;
		this.rules = new ArrayList<>(filterEngine.getRules());
		this.selectedIndex = rules.isEmpty() ? -1 : 0;
		loadDraftFromSelected();
	}

	@Override
	protected void init() {
		int margin = 14;
		int topY = 30;
		int bottomBarHeight = 32;
		int usableHeight = Math.max(180, this.height - topY - bottomBarHeight);

		int leftWidth = Math.max(180, Math.min(240, (this.width - margin * 3) * 42 / 100));
		int rightX = margin + leftWidth + margin;
		int rightWidth = Math.max(200, this.width - rightX - margin);

		buildRuleListWidgets(margin, topY, leftWidth, usableHeight);
		buildEditorWidgets(rightX, topY, rightWidth);

		// Footer Done button
		int doneWidth = 100;
		addRenderableWidget(Button.builder(Component.literal("Done"), btn -> onClose())
				.bounds((this.width - doneWidth) / 2, this.height - 26, doneWidth, 20)
				.build());

		updateLivePreview();
	}

	private void buildRuleListWidgets(int leftX, int topY, int leftWidth, int usableHeight) {
		int maxScroll = Math.max(0, rules.size() - ROWS_PER_PAGE);
		listScrollOffset = Math.max(0, Math.min(maxScroll, listScrollOffset));

		int rowHeight = 22;
		int listTop = topY + 18;
		int end = Math.min(rules.size(), listScrollOffset + ROWS_PER_PAGE);

		for (int i = listScrollOffset; i < end; i++) {
			final int idx = i;
			FilterRule rule = rules.get(idx);
			int rowY = listTop + (i - listScrollOffset) * rowHeight;

			boolean hasError = filterEngine.getRuleError(rule.id()) != null;
			Component toggleLabel = Component.literal(rule.enabled() ? "ON" : "OFF")
					.withStyle(rule.enabled() ? ChatFormatting.GREEN : ChatFormatting.GRAY);

			addRenderableWidget(Button.builder(toggleLabel, btn -> toggleRuleEnabled(idx))
					.bounds(leftX + 4, rowY, 28, 18)
					.build());

			int moveBtnWidth = 16;
			int nameBtnX = leftX + 34;
			int nameBtnWidth = Math.max(60, leftWidth - 34 - (moveBtnWidth * 2) - 8);

			String prefix = (idx == selectedIndex ? "> " : "") + (hasError ? "[ERR] " : "");
			String labelText = truncate(prefix + rule.name(), Math.max(8, nameBtnWidth / 6));
			Component nameLabel = Component.literal(labelText)
					.withStyle(hasError
							? ChatFormatting.RED
							: (idx == selectedIndex ? ChatFormatting.GOLD : ChatFormatting.WHITE));

			addRenderableWidget(Button.builder(nameLabel, btn -> selectRule(idx))
					.bounds(nameBtnX, rowY, nameBtnWidth, 18)
					.build());

			Button upBtn = Button.builder(Component.literal("▲"), btn -> moveRule(idx, -1))
					.bounds(nameBtnX + nameBtnWidth + 2, rowY, moveBtnWidth, 18)
					.build();
			upBtn.active = idx > 0;
			addRenderableWidget(upBtn);

			Button downBtn = Button.builder(Component.literal("▼"), btn -> moveRule(idx, 1))
					.bounds(nameBtnX + nameBtnWidth + moveBtnWidth + 3, rowY, moveBtnWidth, 18)
					.build();
			downBtn.active = idx < rules.size() - 1;
			addRenderableWidget(downBtn);
		}

		// List scroll buttons when needed
		if (rules.size() > ROWS_PER_PAGE) {
			int scrollY = listTop + ROWS_PER_PAGE * rowHeight + 2;
			Button prevPage = Button.builder(Component.literal("↑ Up"), btn -> {
				listScrollOffset = Math.max(0, listScrollOffset - 1);
				rebuildWidgets();
			}).bounds(leftX + 4, scrollY, (leftWidth - 12) / 2, 16).build();
			prevPage.active = listScrollOffset > 0;
			addRenderableWidget(prevPage);

			Button nextPage = Button.builder(Component.literal("↓ Down"), btn -> {
				listScrollOffset = Math.min(maxScroll, listScrollOffset + 1);
				rebuildWidgets();
			}).bounds(leftX + 8 + (leftWidth - 12) / 2, scrollY, (leftWidth - 12) / 2, 16).build();
			nextPage.active = listScrollOffset < maxScroll;
			addRenderableWidget(nextPage);
		}

		// Bottom action buttons for the rule list
		int actionY = topY + usableHeight - 24;
		int btnGap = 4;
		int thirdWidth = (leftWidth - 8 - btnGap * 2) / 3;

		addRenderableWidget(Button.builder(Component.literal("+ New"), btn -> createNewRule())
				.bounds(leftX + 4, actionY, thirdWidth, 20)
				.build());

		Button deleteBtn = Button.builder(Component.literal("Delete"), btn -> deleteSelectedRule())
				.bounds(leftX + 4 + thirdWidth + btnGap, actionY, thirdWidth, 20)
				.build();
		deleteBtn.active = selectedIndex >= 0 && selectedIndex < rules.size();
		addRenderableWidget(deleteBtn);

		addRenderableWidget(Button.builder(Component.literal("Presets"), btn -> resetPresets())
				.bounds(leftX + 4 + (thirdWidth + btnGap) * 2, actionY, thirdWidth, 20)
				.build());
	}

	private void buildEditorWidgets(int rightX, int topY, int rightWidth) {
		int innerX = rightX + 8;
		int innerWidth = Math.max(160, rightWidth - 16);
		int halfWidth = (innerWidth - 6) / 2;
		int cursorY = topY + 26;

		// Rule Name
		nameBox = new EditBox(this.font, innerX, cursorY, innerWidth, 18, Component.literal("Rule Name"));
		nameBox.setMaxLength(64);
		nameBox.setValue(draftName);
		nameBox.setHint(Component.literal("Rule name (e.g. Hide Lowballing)"));
		nameBox.setResponder(val -> {
			draftName = val;
			statusMessage = "";
		});
		addRenderableWidget(nameBox);
		cursorY += 32;

		// Pattern (max 256 chars ReDoS guard)
		patternBox = new EditBox(this.font, innerX, cursorY, innerWidth, 18, Component.literal("Pattern"));
		patternBox.setMaxLength(FilterRule.MAX_PATTERN_LENGTH);
		patternBox.setValue(draftPattern);
		patternBox.setHint(Component.literal("Keyword, Regex, or {player}"));
		patternBox.setResponder(val -> {
			draftPattern = val;
			statusMessage = "";
			updateLivePreview();
		});
		addRenderableWidget(patternBox);
		cursorY += 30;

		// Row 1: Match Type + Case Sensitivity
		addRenderableWidget(Button.builder(
						Component.literal("Match: " + draftMatchType.displayName()),
						btn -> {
							MatchType[] values = MatchType.values();
							draftMatchType = values[(draftMatchType.ordinal() + 1) % values.length];
							updateLivePreview();
							rebuildWidgets();
						})
				.bounds(innerX, cursorY, halfWidth, 18)
				.build());

		addRenderableWidget(Button.builder(
						Component.literal("Case: " + (draftCaseSensitive ? "Exact" : "Ignore")),
						btn -> {
							draftCaseSensitive = !draftCaseSensitive;
							updateLivePreview();
							rebuildWidgets();
						})
				.bounds(innerX + halfWidth + 6, cursorY, halfWidth, 18)
				.build());
		cursorY += 22;

		// Row 2: Action + Source Channel
		addRenderableWidget(Button.builder(
						Component.literal("Action: " + draftAction.displayName()),
						btn -> {
							FilterAction[] values = FilterAction.values();
							draftAction = values[(draftAction.ordinal() + 1) % values.length];
							rebuildWidgets();
						})
				.bounds(innerX, cursorY, halfWidth, 18)
				.build());

		String channelLabel = draftSourceChannel == null ? "All" : draftSourceChannel.displayName();
		addRenderableWidget(Button.builder(
						Component.literal("Channel: " + channelLabel),
						btn -> {
							cycleSourceChannel();
							updateLivePreview();
							rebuildWidgets();
						})
				.bounds(innerX + halfWidth + 6, cursorY, halfWidth, 18)
				.build());
		cursorY += 22;

		// Row 3: Target Window / Highlight Color + Play Sound
		if (draftAction.usesTargetWindow()) {
			String targetLabel = resolveWindowDisplayTitle(draftTargetWindowId);
			addRenderableWidget(Button.builder(
							Component.literal("Target: " + targetLabel),
							btn -> {
								cycleTargetWindow();
								rebuildWidgets();
							})
					.bounds(innerX, cursorY, halfWidth, 18)
					.build());
		} else if (draftAction == FilterAction.HIGHLIGHT) {
			addRenderableWidget(Button.builder(
							Component.literal("Color: " + getHighlightPresetLabel(draftHighlightColor)),
							btn -> {
								cycleHighlightColor();
								rebuildWidgets();
							})
					.bounds(innerX, cursorY, halfWidth, 18)
					.build());
		} else {
			Button unusedBtn = Button.builder(Component.literal("Target: N/A"), btn -> { })
					.bounds(innerX, cursorY, halfWidth, 18)
					.build();
			unusedBtn.active = false;
			addRenderableWidget(unusedBtn);
		}

		addRenderableWidget(Button.builder(
						Component.literal("Ping Sound: " + (draftPlaySound ? "ON" : "OFF")),
						btn -> {
							draftPlaySound = !draftPlaySound;
							rebuildWidgets();
						})
				.bounds(innerX + halfWidth + 6, cursorY, halfWidth, 18)
				.build());
		cursorY += 24;

		// Save Rule button
		addRenderableWidget(Button.builder(
						Component.literal("Save Rule").withStyle(ChatFormatting.GREEN),
						btn -> saveCurrentDraft())
				.bounds(innerX, cursorY, innerWidth, 20)
				.build());
		cursorY += 32;

		// Live Filter Tester input box
		testerBox = new EditBox(this.font, innerX, cursorY, innerWidth, 18, Component.literal("Live Filter Tester"));
		testerBox.setMaxLength(256);
		testerBox.setValue(testerSampleText);
		testerBox.setHint(Component.literal("Type sample chat message to test..."));
		testerBox.setResponder(val -> {
			testerSampleText = val;
			updateLivePreview();
		});
		addRenderableWidget(testerBox);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		// Dimmed full-screen backdrop
		graphics.fill(0, 0, this.width, this.height, 0xB8090B0E);

		int margin = 14;
		int topY = 30;
		int bottomBarHeight = 32;
		int usableHeight = Math.max(180, this.height - topY - bottomBarHeight);

		int leftWidth = Math.max(180, Math.min(240, (this.width - margin * 3) * 42 / 100));
		int rightX = margin + leftWidth + margin;
		int rightWidth = Math.max(200, this.width - rightX - margin);

		// Title
		graphics.centeredText(this.font, this.title, this.width / 2, 10, 0xFFF8FAFC);

		// Left panel (Rule List)
		drawPanel(graphics, margin, topY, leftWidth, usableHeight, 0xFF3B82F6);
		graphics.text(this.font, "Filter Rules (" + rules.size() + ")", margin + 8, topY + 5, 0xFFCBD5E1, false);

		// Right panel (Rule Editor + Live Tester)
		drawPanel(graphics, rightX, topY, rightWidth, usableHeight, 0xFFF59E0B);
		graphics.text(this.font, "Rule Editor", rightX + 8, topY + 5, 0xFFCBD5E1, false);

		int innerX = rightX + 8;
		graphics.text(this.font, "Name", innerX, topY + 17, 0xFF94A3B8, false);
		graphics.text(this.font, "Pattern (max 256 chars)", innerX, topY + 49, 0xFF94A3B8, false);

		// Pattern syntax error directly below pattern field
		if (cachedValidationError != null) {
			String errText = truncate(cachedValidationError, Math.max(16, (rightWidth - 16) / 6));
			graphics.text(this.font, errText, innerX, topY + 78, 0xFFEF4444, false);
		}

		// Live Filter Tester header and status badge
		int testerLabelY = topY + 172;
		graphics.text(this.font, "Live Filter Tester", innerX, testerLabelY, 0xFF94A3B8, false);

		int badgeY = testerLabelY + 34;
		if (!cachedTestResult.isValid()) {
			graphics.text(this.font, "INVALID: " + cachedTestResult.errorMessage(), innerX, badgeY, 0xFFEF4444, true);
		} else if (cachedTestResult.matched()) {
			graphics.fill(innerX, badgeY - 2, innerX + 52, badgeY + 11, 0x5522C55E);
			graphics.text(this.font, "MATCH", innerX + 8, badgeY, 0xFF4ADE80, true);
		} else {
			graphics.fill(innerX, badgeY - 2, innerX + 66, badgeY + 11, 0x4464748B);
			graphics.text(this.font, "NO MATCH", innerX + 8, badgeY, 0xFF94A3B8, false);
		}

		if (statusMessage != null && !statusMessage.isEmpty()) {
			graphics.text(this.font, statusMessage, innerX + 76, badgeY, 0xFF38BDF8, false);
		}

		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
	}

	private void drawPanel(GuiGraphicsExtractor graphics, int x, int y, int w, int h, int accentColor) {
		graphics.fill(x, y, x + w, y + h, 0xCC121418);
		graphics.fill(x, y, x + 2, y + h, accentColor);
		graphics.fill(x, y, x + w, y + 1, 0x33FFFFFF);
		graphics.fill(x, y + h - 1, x + w, y + h, 0x33FFFFFF);
		graphics.fill(x + w - 1, y, x + w, y + h, 0x33FFFFFF);
	}

	private void loadDraftFromSelected() {
		if (selectedIndex < 0 || selectedIndex >= rules.size()) {
			draftId = UUID.randomUUID().toString();
			draftName = "New Rule";
			draftPattern = "";
			draftEnabled = true;
			draftPriority = (rules.size() + 1) * 10;
			draftSourceChannel = null;
			draftMatchType = MatchType.CONTAINS;
			draftCaseSensitive = false;
			draftAction = FilterAction.HIDE;
			draftTargetWindowId = ChatWindowManager.DROPS_WINDOW_ID;
			draftHighlightColor = FilterRule.DEFAULT_HIGHLIGHT_COLOR;
			draftPlaySound = false;
			return;
		}

		FilterRule rule = rules.get(selectedIndex);
		draftId = rule.id();
		draftName = rule.name();
		draftPattern = rule.pattern();
		draftEnabled = rule.enabled();
		draftPriority = rule.priority();
		draftSourceChannel = rule.sourceChannels().isEmpty()
				? null
				: rule.sourceChannels().iterator().next();
		draftMatchType = rule.matchType();
		draftCaseSensitive = rule.caseSensitive();
		draftAction = rule.action();
		draftTargetWindowId = rule.targetWindowId().isBlank()
				? ChatWindowManager.DROPS_WINDOW_ID
				: rule.targetWindowId();
		draftHighlightColor = rule.highlightColor() == 0
				? FilterRule.DEFAULT_HIGHLIGHT_COLOR
				: rule.highlightColor();
		draftPlaySound = rule.playSound();
	}

	private FilterRule buildDraftRule() {
		Set<ChatChannel> channels = draftSourceChannel == null ? Set.of() : Set.of(draftSourceChannel);
		String targetId = draftAction.usesTargetWindow() ? draftTargetWindowId : "";
		int hlColor = draftAction == FilterAction.HIGHLIGHT ? draftHighlightColor : 0;

		return new FilterRule(
				draftId,
				draftName.isBlank() ? "Untitled Rule" : draftName.trim(),
				draftEnabled,
				draftPriority,
				channels,
				draftMatchType,
				draftPattern,
				draftCaseSensitive,
				draftAction,
				targetId,
				hlColor,
				draftPlaySound
		);
	}

	private void updateLivePreview() {
		FilterRule draft = buildDraftRule();
		String playerName = resolveCurrentPlayerName();
		cachedValidationError = CustomFilterEngine.validatePattern(draft, playerName);
		// Test against sample text ignoring channel filter so the user immediately sees pattern matching
		cachedTestResult = CustomFilterEngine.testDraftRule(draft, null, testerSampleText, playerName);
	}

	private void selectRule(int index) {
		if (index >= 0 && index < rules.size()) {
			selectedIndex = index;
			statusMessage = "";
			loadDraftFromSelected();
			rebuildWidgets();
		}
	}

	private void toggleRuleEnabled(int index) {
		if (index < 0 || index >= rules.size()) {
			return;
		}
		FilterRule updated = rules.get(index).withEnabled(!rules.get(index).enabled());
		rules.set(index, updated);
		if (index == selectedIndex) {
			draftEnabled = updated.enabled();
		}
		persistAndReload("Toggled " + updated.name());
		rebuildWidgets();
	}

	private void moveRule(int index, int delta) {
		int target = index + delta;
		if (index < 0 || index >= rules.size() || target < 0 || target >= rules.size()) {
			return;
		}
		FilterRule moved = rules.remove(index);
		rules.add(target, moved);
		renumberPriorities();
		if (selectedIndex == index) {
			selectedIndex = target;
			draftPriority = rules.get(selectedIndex).priority();
		} else if (selectedIndex == target) {
			selectedIndex = index;
			draftPriority = rules.get(selectedIndex).priority();
		}
		persistAndReload("Updated rule order");
		rebuildWidgets();
	}

	private void createNewRule() {
		FilterRule created = new FilterRule(
				UUID.randomUUID().toString(),
				"Custom Rule " + (rules.size() + 1),
				true,
				(rules.size() + 1) * 10,
				Set.of(),
				MatchType.CONTAINS,
				"keyword",
				false,
				FilterAction.HIGHLIGHT,
				"",
				FilterRule.DEFAULT_HIGHLIGHT_COLOR,
				false
		);
		rules.add(created);
		selectedIndex = rules.size() - 1;
		listScrollOffset = Math.max(0, rules.size() - ROWS_PER_PAGE);
		loadDraftFromSelected();
		persistAndReload("Created rule");
		rebuildWidgets();
	}

	private void deleteSelectedRule() {
		if (selectedIndex < 0 || selectedIndex >= rules.size()) {
			return;
		}
		rules.remove(selectedIndex);
		renumberPriorities();
		selectedIndex = rules.isEmpty() ? -1 : Math.min(selectedIndex, rules.size() - 1);
		loadDraftFromSelected();
		persistAndReload("Deleted rule");
		rebuildWidgets();
	}

	private void resetPresets() {
		rules.clear();
		rules.addAll(FilterConfigStorage.createDefaultPresets());
		selectedIndex = rules.isEmpty() ? -1 : 0;
		listScrollOffset = 0;
		loadDraftFromSelected();
		persistAndReload("Restored SkyBlock presets");
		rebuildWidgets();
	}

	private void saveCurrentDraft() {
		FilterRule saved = buildDraftRule();
		if (selectedIndex >= 0 && selectedIndex < rules.size()) {
			rules.set(selectedIndex, saved);
		} else {
			rules.add(saved);
			selectedIndex = rules.size() - 1;
		}
		renumberPriorities();
		persistAndReload("Saved!");
		rebuildWidgets();
	}

	private void renumberPriorities() {
		for (int i = 0; i < rules.size(); i++) {
			rules.set(i, rules.get(i).withPriority((i + 1) * 10));
		}
	}

	private void persistAndReload(String message) {
		filterEngine.setRules(rules);
		FilterConfigStorage.save(configPath, filterEngine.getRules());
		statusMessage = message;
		updateLivePreview();
	}

	private void cycleSourceChannel() {
		ChatChannel[] all = ChatChannel.values();
		if (draftSourceChannel == null) {
			draftSourceChannel = all[0];
		} else {
			int next = draftSourceChannel.ordinal() + 1;
			draftSourceChannel = next < all.length ? all[next] : null;
		}
	}

	private void cycleTargetWindow() {
		Map<String, String> choices = getTargetWindowChoices();
		List<String> ids = new ArrayList<>(choices.keySet());
		if (ids.isEmpty()) {
			draftTargetWindowId = ChatWindowManager.DROPS_WINDOW_ID;
			return;
		}
		int idx = ids.indexOf(draftTargetWindowId);
		draftTargetWindowId = ids.get((idx + 1) % ids.size());
	}

	private Map<String, String> getTargetWindowChoices() {
		Map<String, String> map = new LinkedHashMap<>();
		for (ChatWindow window : windowManager.getWindows()) {
			map.put(window.getId(), window.getTitle());
		}
		map.putIfAbsent(ChatWindowManager.DROPS_WINDOW_ID, "Drops");
		return map;
	}

	private String resolveWindowDisplayTitle(String windowId) {
		return getTargetWindowChoices().getOrDefault(windowId, windowId);
	}

	private void cycleHighlightColor() {
		int idx = 0;
		for (int i = 0; i < HIGHLIGHT_PRESETS.length; i++) {
			if (HIGHLIGHT_PRESETS[i] == draftHighlightColor) {
				idx = i;
				break;
			}
		}
		draftHighlightColor = HIGHLIGHT_PRESETS[(idx + 1) % HIGHLIGHT_PRESETS.length];
	}

	private static String getHighlightPresetLabel(int color) {
		for (int i = 0; i < HIGHLIGHT_PRESETS.length; i++) {
			if (HIGHLIGHT_PRESETS[i] == color) {
				return HIGHLIGHT_LABELS[i];
			}
		}
		return String.format("#%06X", color & 0x00FFFFFF);
	}

	private String resolveCurrentPlayerName() {
		if (this.minecraft != null && this.minecraft.getUser() != null) {
			return this.minecraft.getUser().getName();
		}
		return "";
	}

	private static String truncate(String text, int maxChars) {
		if (text == null || text.length() <= maxChars) {
			return text == null ? "" : text;
		}
		return maxChars <= 3 ? text.substring(0, maxChars) : text.substring(0, maxChars - 3) + "...";
	}

	@Override
	public void onClose() {
		if (this.minecraft != null && this.minecraft.gui != null) {
			this.minecraft.gui.setScreen(this.parent);
		}
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
