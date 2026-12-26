package dev.zanokuro.skychat.parser;

import dev.zanokuro.skychat.model.ChatMessage;
import dev.zanokuro.skychat.model.TimestampFormat;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;

/**
 * Pure-Java planner for Messenger/Telegram-style grouped time dividers
 * (e.g. {@code ── 15:42 ──}, {@code ── Yesterday, 22:15 ──}, {@code ── Dec 26, 17:00 ──},
 * {@code ── Previous Session ──}).
 */
public final class TimeDividerPlanner {

	public static final int MIN_GAP_MINUTES = 1;
	public static final int MAX_GAP_MINUTES = 60;
	public static final int DEFAULT_GAP_MINUTES = 10;

	private static final DateTimeFormatter MONTH_DAY_FORMATTER =
			DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);

	private TimeDividerPlanner() {
	}

	/**
	 * Determines whether a centered time divider should be inserted above {@code current},
	 * given the preceding message {@code previous} in the same window.
	 *
	 * <p>A divider is inserted when:
	 * <ol>
	 *   <li>{@code previous == null} (first message in the window), OR</li>
	 *   <li>the elapsed time since {@code previous} is {@code >= gapMinutes}, OR</li>
	 *   <li>the calendar date ({@link LocalDate}) changed in {@code zone}, OR</li>
	 *   <li>the session transitions from restored history ({@code fromPreviousSession}) to a live message.</li>
	 * </ol>
	 */
	public static Optional<String> planDivider(
			ChatMessage previous,
			ChatMessage current,
			int gapMinutes,
			ZoneId zone,
			LocalDate today,
			TimestampFormat timeFormat
	) {
		if (current == null) {
			return Optional.empty();
		}
		ZoneId safeZone = zone == null ? ZoneId.systemDefault() : zone;
		LocalDate safeToday = today == null ? LocalDate.now(safeZone) : today;
		TimestampFormat safeFormat = timeFormat == null ? TimestampFormat.SHORT : timeFormat;
		int clampedGap = clampGapMinutes(gapMinutes);

		Instant currentInstant = current.receivedAt();
		ZonedDateTime currentZdt = currentInstant.atZone(safeZone);

		// First message in window
		if (previous == null) {
			if (current.fromPreviousSession()) {
				return Optional.of("── Previous Session · " + formatCoreLabel(currentZdt, safeToday, safeFormat) + " ──");
			}
			return Optional.of("── " + formatCoreLabel(currentZdt, safeToday, safeFormat) + " ──");
		}

		// Transition from restored previous session into live session
		if (previous.fromPreviousSession() && !current.fromPreviousSession()) {
			return Optional.of("── " + formatCoreLabel(currentZdt, safeToday, safeFormat) + " ──");
		}

		Instant prevInstant = previous.receivedAt();
		ZonedDateTime prevZdt = prevInstant.atZone(safeZone);

		// Calendar date boundary crossed (e.g. midnight)
		if (!prevZdt.toLocalDate().equals(currentZdt.toLocalDate())) {
			return Optional.of("── " + formatCoreLabel(currentZdt, safeToday, safeFormat) + " ──");
		}

		// Elapsed time threshold reached or exceeded
		long elapsedMillis = Duration.between(prevInstant, currentInstant).toMillis();
		long thresholdMillis = clampedGap * 60_000L;
		if (elapsedMillis >= thresholdMillis) {
			return Optional.of("── " + formatCoreLabel(currentZdt, safeToday, safeFormat) + " ──");
		}

		return Optional.empty();
	}

	/**
	 * Formats the inner divider label relative to {@code today}:
	 * {@code 15:42} for today, {@code Yesterday, 15:42} for yesterday, or {@code Dec 26, 15:42} for older dates.
	 */
	public static String formatCoreLabel(ZonedDateTime messageDateTime, LocalDate today, TimestampFormat timeFormat) {
		LocalDate msgDate = messageDateTime.toLocalDate();
		String timeStr = timeFormat.format(messageDateTime.toLocalTime());
		if (msgDate.equals(today)) {
			return timeStr;
		}
		if (msgDate.equals(today.minusDays(1))) {
			return "Yesterday, " + timeStr;
		}
		return MONTH_DAY_FORMATTER.format(msgDate) + ", " + timeStr;
	}

	public static int clampGapMinutes(int gapMinutes) {
		return Math.max(MIN_GAP_MINUTES, Math.min(MAX_GAP_MINUTES, gapMinutes));
	}
}
