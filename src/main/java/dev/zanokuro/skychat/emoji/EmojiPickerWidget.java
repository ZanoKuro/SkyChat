package dev.zanokuro.skychat.emoji;

import com.mojang.blaze3d.platform.InputConstants;
import dev.zanokuro.skychat.model.EmojiEntry;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Categorized popup emoji picker (Faces, Combat, Symbols) rendered above the chat input bar.
 */
public final class EmojiPickerWidget {

	public static final int WIDTH = 164;
	public static final int HEIGHT = 92;

	private static final int TAB_HEIGHT = 16;
	private static final int FOOTER_HEIGHT = 14;
	private static final int COLUMNS = 4;
	private static final int CELL_WIDTH = 38;
	private static final int CELL_HEIGHT = 24;
	private static final int PADDING = 6;

	private final Consumer<EmojiEntry> onSelect;
	private int x;
	private int y;
	private boolean open;
	private EmojiCategory selectedCategory = EmojiCategory.FACES;

	public EmojiPickerWidget(int x, int y, Consumer<EmojiEntry> onSelect) {
		this.x = x;
		this.y = y;
		this.onSelect = Objects.requireNonNull(onSelect, "onSelect must not be null");
	}

	public void setPosition(int x, int y) {
		this.x = x;
		this.y = y;
	}

	public boolean isOpen() {
		return open;
	}

	public void toggle() {
		this.open = !this.open;
	}

	public void close() {
		this.open = false;
	}

	public boolean contains(double mouseX, double mouseY) {
		return open && mouseX >= x && mouseX <= x + WIDTH && mouseY >= y && mouseY <= y + HEIGHT;
	}

	public void render(GuiGraphicsExtractor graphics, Font font, int mouseX, int mouseY) {
		if (!open || font == null) {
			return;
		}

		// Panel background + subtle border
		graphics.fill(x, y, x + WIDTH, y + HEIGHT, 0xF012151C);
		graphics.fill(x, y, x + WIDTH, y + 1, 0x55FFFFFF);
		graphics.fill(x, y + HEIGHT - 1, x + WIDTH, y + HEIGHT, 0x55FFFFFF);
		graphics.fill(x, y, x + 1, y + HEIGHT, 0x55FFFFFF);
		graphics.fill(x + WIDTH - 1, y, x + WIDTH, y + HEIGHT, 0x55FFFFFF);

		// Category tabs
		EmojiCategory[] categories = EmojiCategory.values();
		int tabWidth = WIDTH / categories.length;
		for (int i = 0; i < categories.length; i++) {
			EmojiCategory cat = categories[i];
			int tabX = x + i * tabWidth;
			int tabRight = (i == categories.length - 1) ? x + WIDTH : tabX + tabWidth;
			boolean active = cat == selectedCategory;
			boolean hovered = mouseX >= tabX && mouseX < tabRight && mouseY >= y && mouseY < y + TAB_HEIGHT;

			int bg = active ? 0x663B82F6 : (hovered ? 0x33FFFFFF : 0xCC0D0F13);
			graphics.fill(tabX + 1, y + 1, tabRight - 1, y + TAB_HEIGHT, bg);
			if (active) {
				graphics.fill(tabX + 1, y + TAB_HEIGHT - 2, tabRight - 1, y + TAB_HEIGHT, 0xFF60A5FA);
			}
			int textColor = active ? 0xFFF8FAFC : 0xFF94A3B8;
			graphics.centeredText(font, cat.displayName(), (tabX + tabRight) / 2, y + 4, textColor);
		}

		// Emoji grid
		List<EmojiEntry> entries = EmojiRegistry.getByCategory(selectedCategory);
		int gridStartX = x + PADDING;
		int gridStartY = y + TAB_HEIGHT + 4;
		EmojiEntry hoveredEntry = null;

		for (int i = 0; i < entries.size(); i++) {
			EmojiEntry entry = entries.get(i);
			int col = i % COLUMNS;
			int row = i / COLUMNS;
			int cellX = gridStartX + col * CELL_WIDTH;
			int cellY = gridStartY + row * CELL_HEIGHT;

			boolean hovered = mouseX >= cellX && mouseX < cellX + CELL_WIDTH
					&& mouseY >= cellY && mouseY < cellY + CELL_HEIGHT;
			if (hovered) {
				hoveredEntry = entry;
				graphics.fill(cellX + 1, cellY + 1, cellX + CELL_WIDTH - 1, cellY + CELL_HEIGHT - 1, 0x4438BDF8);
			}
			graphics.centeredText(font, entry.glyph(), cellX + CELL_WIDTH / 2, cellY + (CELL_HEIGHT - font.lineHeight) / 2, 0xFFFFFFFF);
		}

		// Footer preview bar
		int footerY = y + HEIGHT - FOOTER_HEIGHT;
		graphics.fill(x + 1, footerY, x + WIDTH - 1, y + HEIGHT - 1, 0xCC0B0D12);
		String footerText = hoveredEntry != null
				? hoveredEntry.formattedShortcode() + " — " + hoveredEntry.label()
				: "Click an emoji to insert";
		int footerColor = hoveredEntry != null ? 0xFFE2E8F0 : 0xFF64748B;
		graphics.text(font, footerText, x + PADDING, footerY + 3, footerColor, false);
	}

	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		if (!open) {
			return false;
		}
		if (!contains(mouseX, mouseY)) {
			close();
			return false;
		}
		if (button != InputConstants.MOUSE_BUTTON_LEFT) {
			return true;
		}

		// Category tab click
		if (mouseY < y + TAB_HEIGHT) {
			EmojiCategory[] categories = EmojiCategory.values();
			int tabWidth = WIDTH / categories.length;
			int idx = Math.max(0, Math.min(categories.length - 1, (int) ((mouseX - x) / tabWidth)));
			selectedCategory = categories[idx];
			return true;
		}

		// Emoji grid click
		List<EmojiEntry> entries = EmojiRegistry.getByCategory(selectedCategory);
		int gridStartX = x + PADDING;
		int gridStartY = y + TAB_HEIGHT + 4;
		int col = (int) Math.floor((mouseX - gridStartX) / CELL_WIDTH);
		int row = (int) Math.floor((mouseY - gridStartY) / CELL_HEIGHT);
		if (col >= 0 && col < COLUMNS && row >= 0) {
			int idx = row * COLUMNS + col;
			if (idx >= 0 && idx < entries.size()) {
				onSelect.accept(entries.get(idx));
				return true;
			}
		}
		return true;
	}
}
