package dev.zanokuro.skychat.model;

import net.minecraft.network.chat.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable representation of a parsed Hypixel chat message.
 *
 * @param messageId           unique client-side identifier for the message (used for reactions and history)
 * @param channel             classified Hypixel channel
 * @param receivedAt          full UTC {@link Instant} when the message was received (for date boundaries &amp; persistence)
 * @param timestamp           local client time when the message was received
 * @param originalText        original Minecraft {@link Component} with formatting, click, and hover events intact
 * @param formattedText       inline-timestamped {@link Component}
 * @param plainText           formatting-stripped plain text used for channel classification, filters, and fallback
 * @param reactions           immutable map of emoji glyph to local reaction count
 * @param highlightColor      optional ARGB background tint applied by a matching {@code HIGHLIGHT} filter rule
 * @param fromPreviousSession {@code true} if restored from persistent chat history on startup
 */
public record ChatMessage(
		UUID messageId,
		ChatChannel channel,
		Instant receivedAt,
		LocalTime timestamp,
		Component originalText,
		Component formattedText,
		String plainText,
		Map<String, Integer> reactions,
		Integer highlightColor,
		boolean fromPreviousSession
) {
	public ChatMessage {
		Objects.requireNonNull(messageId, "messageId must not be null");
		Objects.requireNonNull(channel, "channel must not be null");
		Objects.requireNonNull(originalText, "originalText must not be null");
		Objects.requireNonNull(formattedText, "formattedText must not be null");
		if (receivedAt == null && timestamp == null) {
			receivedAt = Instant.now();
			timestamp = receivedAt.atZone(ZoneId.systemDefault()).toLocalTime();
		} else if (receivedAt == null) {
			receivedAt = LocalDate.now().atTime(timestamp).atZone(ZoneId.systemDefault()).toInstant();
		} else if (timestamp == null) {
			timestamp = receivedAt.atZone(ZoneId.systemDefault()).toLocalTime();
		}
		plainText = plainText == null ? "" : plainText;
		reactions = reactions == null ? Map.of() : Map.copyOf(reactions);
	}

	/**
	 * Convenience constructor creating a live message with full {@link Instant} timestamp.
	 */
	public ChatMessage(
			UUID messageId,
			ChatChannel channel,
			Instant receivedAt,
			LocalTime timestamp,
			Component originalText,
			Component formattedText,
			String plainText
	) {
		this(messageId, channel, receivedAt, timestamp, originalText, formattedText, plainText, Map.of(), null, false);
	}

	/**
	 * Convenience constructor creating a live message from {@link LocalTime} (deriving {@code receivedAt}).
	 */
	public ChatMessage(
			UUID messageId,
			ChatChannel channel,
			LocalTime timestamp,
			Component originalText,
			Component formattedText,
			String plainText
	) {
		this(messageId, channel, null, timestamp, originalText, formattedText, plainText, Map.of(), null, false);
	}

	/**
	 * Returns a copy of this message with updated local reactions.
	 */
	public ChatMessage withReactions(Map<String, Integer> updatedReactions) {
		return new ChatMessage(
				messageId,
				channel,
				receivedAt,
				timestamp,
				originalText,
				formattedText,
				plainText,
				updatedReactions,
				highlightColor,
				fromPreviousSession
		);
	}

	/**
	 * Returns a copy of this message with the specified ARGB highlight color.
	 */
	public ChatMessage withHighlightColor(Integer color) {
		return new ChatMessage(
				messageId,
				channel,
				receivedAt,
				timestamp,
				originalText,
				formattedText,
				plainText,
				reactions,
				color,
				fromPreviousSession
		);
	}

	/**
	 * Returns a copy of this message marked as restored from a previous session.
	 */
	public ChatMessage asPreviousSession() {
		return new ChatMessage(
				messageId,
				channel,
				receivedAt,
				timestamp,
				originalText,
				formattedText,
				plainText,
				reactions,
				highlightColor,
				true
		);
	}
}
