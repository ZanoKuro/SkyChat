package dev.zanokuro.skychat.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import dev.zanokuro.skychat.SkyChatClient;
import dev.zanokuro.skychat.emoji.EmojiPickerWidget;
import dev.zanokuro.skychat.emoji.ShortcodeConverter;
import dev.zanokuro.skychat.hud.MultiChatHudRenderer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Minimal {@code @Inject}-only Mixin for {@link ChatScreen} enabling:
 * <ul>
 *   <li>Independent mouse-wheel scrolling, {@link net.minecraft.network.chat.ClickEvent} execution,
 *       {@link net.minecraft.network.chat.HoverEvent} tooltips, and quick-react toggles on SkyChat windows.</li>
 *   <li>Compact Emoji button + categorized {@link EmojiPickerWidget} popup next to the chat input bar.</li>
 *   <li>Live shortcode auto-replacement on Space and upon sending.</li>
 * </ul>
 */
@Mixin(ChatScreen.class)
public abstract class ChatScreenMixin extends Screen {

	@Shadow
	protected EditBox input;

	@Unique
	private EmojiPickerWidget skychat$emojiPicker;

	@Unique
	private boolean skychat$convertingInput;

	@Unique
	private boolean skychat$rewritingSend;

	protected ChatScreenMixin(Component title) {
		super(title);
	}

	@Shadow
	private boolean handleComponentClicked(Style style, boolean shiftDown) {
		throw new AssertionError();
	}

	@Shadow
	public void handleChatInput(String message, boolean addToHistory) {
		throw new AssertionError();
	}

	@Inject(method = "init", at = @At("TAIL"))
	private void skychat$addEmojiPickerButton(CallbackInfo ci) {
		int btnWidth = 18;
		int btnHeight = 14;
		int btnX = this.width - btnWidth - 4;
		int btnY = this.height - btnHeight - 2;

		if (this.input != null) {
			int adjustedWidth = Math.max(80, this.input.getWidth() - btnWidth - 6);
			this.input.setWidth(adjustedWidth);
		}

		int pickerX = Math.max(4, Math.min(this.width - EmojiPickerWidget.WIDTH - 4, btnX + btnWidth - EmojiPickerWidget.WIDTH));
		int pickerY = Math.max(4, btnY - EmojiPickerWidget.HEIGHT - 4);
		this.skychat$emojiPicker = new EmojiPickerWidget(pickerX, pickerY, entry -> {
			if (this.input != null) {
				this.input.insertText(entry.glyph());
				this.setFocused(this.input);
			}
		});

		this.addRenderableWidget(Button.builder(Component.literal("☺"), btn -> {
					if (this.skychat$emojiPicker != null) {
						this.skychat$emojiPicker.toggle();
					}
					if (this.input != null) {
						this.setFocused(this.input);
					}
				})
				.bounds(btnX, btnY, btnWidth, btnHeight)
				.build());
	}

	@Inject(method = "onEdited", at = @At("HEAD"))
	private void skychat$replaceCompletedShortcodes(String value, CallbackInfo ci) {
		if (this.skychat$convertingInput || this.input == null || value == null) {
			return;
		}
		ShortcodeConverter.ConversionResult result = ShortcodeConverter.convertCompletedOnSpace(
				value,
				this.input.getCursorPosition()
		);
		if (result.changed()) {
			this.skychat$convertingInput = true;
			try {
				this.input.setValue(result.text());
				this.input.setCursorPosition(result.cursorPosition());
			} finally {
				this.skychat$convertingInput = false;
			}
		}
	}

	@Inject(method = "handleChatInput", at = @At("HEAD"), cancellable = true)
	private void skychat$convertShortcodesOnSend(String message, boolean addToHistory, CallbackInfo ci) {
		if (this.skychat$rewritingSend || message == null) {
			return;
		}
		String converted = ShortcodeConverter.convertAll(message);
		if (!converted.equals(message)) {
			this.skychat$rewritingSend = true;
			try {
				this.handleChatInput(converted, addToHistory);
			} finally {
				this.skychat$rewritingSend = false;
			}
			ci.cancel();
		}
	}

	@Inject(method = "mouseScrolled", at = @At("HEAD"), cancellable = true)
	private void skychat$scrollHoveredWindow(
			double mouseX,
			double mouseY,
			double scrollX,
			double scrollY,
			CallbackInfoReturnable<Boolean> cir
	) {
		MultiChatHudRenderer renderer = SkyChatClient.getHudRenderer();
		if (renderer != null && renderer.handleMouseScroll(mouseX, mouseY, scrollY, this.font, this.width, this.height)) {
			cir.setReturnValue(true);
		}
	}

	@Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
	private void skychat$handleEmojiPickerAndWindowClicks(
			MouseButtonEvent event,
			boolean doubleClick,
			CallbackInfoReturnable<Boolean> cir
	) {
		if (this.skychat$emojiPicker != null && this.skychat$emojiPicker.isOpen()) {
			if (this.skychat$emojiPicker.mouseClicked(event.x(), event.y(), event.button())) {
				cir.setReturnValue(true);
				return;
			}
		}

		if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
			return;
		}
		MultiChatHudRenderer renderer = SkyChatClient.getHudRenderer();
		if (renderer == null) {
			return;
		}

		// Quick-react bar and reaction pill toggles take precedence over message ClickEvents
		if (renderer.handleReactionClick(event.x(), event.y(), this.font, this.width, this.height)) {
			cir.setReturnValue(true);
			return;
		}

		Style clickedStyle = renderer.getStyleAt(event.x(), event.y(), this.font, this.width, this.height);
		if (clickedStyle != null && (clickedStyle.getClickEvent() != null || clickedStyle.getInsertion() != null)) {
			boolean shiftDown = this.minecraft != null && this.minecraft.hasShiftDown();
			if (this.handleComponentClicked(clickedStyle, shiftDown)) {
				cir.setReturnValue(true);
			}
		}
	}

	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void skychat$renderOverlays(
			GuiGraphicsExtractor graphics,
			int mouseX,
			int mouseY,
			float partialTick,
			CallbackInfo ci
	) {
		MultiChatHudRenderer renderer = SkyChatClient.getHudRenderer();
		if (renderer != null) {
			renderer.renderChatScreenOverlay(graphics, this.font, mouseX, mouseY, this.width, this.height);
		}
		if (this.skychat$emojiPicker != null && this.skychat$emojiPicker.isOpen()) {
			this.skychat$emojiPicker.render(graphics, this.font, mouseX, mouseY);
		}
	}
}
