package dev.zanokuro.skychat.filter;

import dev.zanokuro.skychat.hud.ChatWindowManager;
import dev.zanokuro.skychat.model.ChatMessage;
import dev.zanokuro.skychat.parser.HypixelChatParser;
import net.minecraft.network.chat.Component;

import java.util.Objects;

/**
 * Pure-Java message processing pipeline connecting {@link HypixelChatParser},
 * {@link CustomFilterEngine}, and {@link ChatWindowManager}.
 */
public final class MessageFilterPipeline {

	private final HypixelChatParser parser;
	private final CustomFilterEngine filterEngine;
	private final ChatWindowManager windowManager;
	private final Runnable pingSoundPlayer;

	public MessageFilterPipeline(
			HypixelChatParser parser,
			CustomFilterEngine filterEngine,
			ChatWindowManager windowManager,
			Runnable pingSoundPlayer
	) {
		this.parser = Objects.requireNonNull(parser, "parser must not be null");
		this.filterEngine = Objects.requireNonNull(filterEngine, "filterEngine must not be null");
		this.windowManager = Objects.requireNonNull(windowManager, "windowManager must not be null");
		this.pingSoundPlayer = pingSoundPlayer == null ? () -> { } : pingSoundPlayer;
	}

	/**
	 * Parses, filters, and routes an incoming game message.
	 *
	 * @return {@code true} if the message should still be displayed in vanilla chat,
	 *         {@code false} if it was hidden or routed/suppressed from vanilla chat
	 */
	public boolean processIncoming(Component message) {
		if (message == null) {
			return true;
		}

		ChatMessage parsed = parser.parse(message);
		FilterResult filterResult = filterEngine.evaluate(parsed);

		if (filterResult.hidden()) {
			return false;
		}

		ChatMessage effectiveMessage = filterResult.highlightColor() != null
				? parsed.withHighlightColor(filterResult.highlightColor())
				: parsed;

		if (filterResult.playSound()) {
			pingSoundPlayer.run();
		}

		boolean routedToAnyWindow = false;

		for (String targetWindowId : filterResult.targetWindowIds()) {
			if (windowManager.routeToWindow(targetWindowId, effectiveMessage)) {
				routedToAnyWindow = true;
			}
		}

		if (!filterResult.suppressDefaultRouting()) {
			if (windowManager.routeMessage(effectiveMessage)) {
				routedToAnyWindow = true;
			}
		}

		if (!windowManager.isHudEnabled()) {
			return true;
		}
		if (filterResult.suppressDefaultRouting()) {
			return false;
		}
		return windowManager.shouldAllowVanilla(routedToAnyWindow);
	}
}
