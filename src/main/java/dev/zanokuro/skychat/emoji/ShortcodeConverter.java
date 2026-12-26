package dev.zanokuro.skychat.emoji;

import dev.zanokuro.skychat.model.EmojiEntry;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java converter that replaces emoji shortcodes (such as {@code :fire:}, {@code :skull:},
 * {@code :heart:}) with their curated Unicode glyphs while preserving unrecognized text,
 * timestamps, and commands.
 */
public final class ShortcodeConverter {

	// Matches :shortcode: when not preceded by an identifier character (avoids breaking timestamps/URLs/IDs)
	private static final Pattern SHORTCODE_PATTERN = Pattern.compile("(?<![A-Za-z0-9_]):([A-Za-z0-9_+-]+):");

	// Matches a completed :shortcode: followed immediately by whitespace (for live chat-input conversion)
	private static final Pattern COMPLETED_ON_SPACE_PATTERN = Pattern.compile("(?<![A-Za-z0-9_]):([A-Za-z0-9_+-]+):(\\s)");

	private ShortcodeConverter() {
	}

	/**
	 * Replaces all recognized {@code :shortcode:} tokens in the input string (used upon sending).
	 */
	public static String convertAll(String input) {
		if (input == null || input.isEmpty() || input.indexOf(':') < 0) {
			return input == null ? "" : input;
		}
		Matcher matcher = SHORTCODE_PATTERN.matcher(input);
		StringBuilder sb = null;
		while (matcher.find()) {
			Optional<EmojiEntry> entry = EmojiRegistry.findByShortcode(matcher.group(1));
			if (entry.isPresent()) {
				if (sb == null) {
					sb = new StringBuilder(input.length());
				}
				matcher.appendReplacement(sb, Matcher.quoteReplacement(entry.get().glyph()));
			}
		}
		if (sb == null) {
			return input;
		}
		matcher.appendTail(sb);
		return sb.toString();
	}

	/**
	 * Replaces recognized {@code :shortcode:} tokens that are followed by whitespace,
	 * updating the cursor position cleanly for live chat input editing.
	 */
	public static ConversionResult convertCompletedOnSpace(String input, int cursorPos) {
		if (input == null || input.isEmpty() || input.indexOf(':') < 0) {
			String safe = input == null ? "" : input;
			return new ConversionResult(safe, Math.max(0, Math.min(cursorPos, safe.length())), false);
		}

		int safeCursor = Math.max(0, Math.min(cursorPos, input.length()));
		Matcher matcher = COMPLETED_ON_SPACE_PATTERN.matcher(input);
		StringBuilder sb = null;
		int cursorDelta = 0;

		while (matcher.find()) {
			Optional<EmojiEntry> entry = EmojiRegistry.findByShortcode(matcher.group(1));
			if (entry.isPresent()) {
				if (sb == null) {
					sb = new StringBuilder(input.length());
				}
				String replacement = entry.get().glyph() + matcher.group(2);
				int originalLen = matcher.end() - matcher.start();
				int delta = replacement.length() - originalLen;
				if (matcher.end() <= safeCursor) {
					cursorDelta += delta;
				} else if (matcher.start() < safeCursor) {
					// Cursor was inside the replaced token; move it to end of replacement
					cursorDelta += (matcher.start() + replacement.length()) - safeCursor;
				}
				matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
			}
		}

		if (sb == null) {
			return new ConversionResult(input, safeCursor, false);
		}
		matcher.appendTail(sb);
		String converted = sb.toString();
		int updatedCursor = Math.max(0, Math.min(safeCursor + cursorDelta, converted.length()));
		return new ConversionResult(converted, updatedCursor, true);
	}

	public record ConversionResult(String text, int cursorPosition, boolean changed) {
	}
}
