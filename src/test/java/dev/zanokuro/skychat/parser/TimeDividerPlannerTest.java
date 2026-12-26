package dev.zanokuro.skychat.parser;

import dev.zanokuro.skychat.model.ChatChannel;
import dev.zanokuro.skychat.model.ChatMessage;
import dev.zanokuro.skychat.model.TimestampFormat;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimeDividerPlannerTest {

	private static final ZoneOffset UTC = ZoneOffset.UTC;
	private static final LocalDate TODAY = LocalDate.of(2026, 12, 26);

	private static ChatMessage msgAt(String isoInstant, boolean previousSession) {
		Instant instant = Instant.parse(isoInstant);
		return new ChatMessage(
				UUID.randomUUID(),
				ChatChannel.GUILD,
				instant,
				instant.atZone(UTC).toLocalTime(),
				Component.literal("Guild > ZanoKuro: hi"),
				Component.literal("[15:42] Guild > ZanoKuro: hi"),
				"Guild > ZanoKuro: hi",
				java.util.Map.of(),
				null,
				previousSession
		);
	}

	@Test
	@DisplayName("First message in window always inserts a centered time divider")
	void firstMessageInsertsDivider() {
		ChatMessage first = msgAt("2026-12-26T15:42:00Z", false);
		Optional<String> divider = TimeDividerPlanner.planDivider(
				null, first, 10, UTC, TODAY, TimestampFormat.SHORT
		);

		assertTrue(divider.isPresent());
		assertEquals("── 15:42 ──", divider.get());
	}

	@Test
	@DisplayName("Gap below threshold inserts no divider")
	void gapBelowThresholdInsertsNoDivider() {
		ChatMessage first = msgAt("2026-12-26T15:42:00Z", false);
		ChatMessage second = msgAt("2026-12-26T15:49:30Z", false); // 7.5 min < 10 min

		Optional<String> divider = TimeDividerPlanner.planDivider(
				first, second, 10, UTC, TODAY, TimestampFormat.SHORT
		);

		assertTrue(divider.isEmpty());
	}

	@Test
	@DisplayName("Gap at or above threshold inserts a new divider")
	void gapAboveThresholdInsertsDivider() {
		ChatMessage first = msgAt("2026-12-26T15:42:00Z", false);
		ChatMessage second = msgAt("2026-12-26T15:52:00Z", false); // exactly 10 min
		ChatMessage third = msgAt("2026-12-26T16:15:00Z", false);  // 23 min

		assertEquals(
				Optional.of("── 15:52 ──"),
				TimeDividerPlanner.planDivider(first, second, 10, UTC, TODAY, TimestampFormat.SHORT)
		);
		assertEquals(
				Optional.of("── 16:15 ──"),
				TimeDividerPlanner.planDivider(second, third, 10, UTC, TODAY, TimestampFormat.SHORT)
		);
	}

	@Test
	@DisplayName("Midnight calendar date change inserts a divider even when elapsed gap is small")
	void midnightDateChangeInsertsDivider() {
		ChatMessage beforeMidnight = msgAt("2026-12-25T23:59:00Z", false);
		ChatMessage afterMidnight = msgAt("2026-12-26T00:01:00Z", false); // only 2 min gap, but new day!

		Optional<String> divider = TimeDividerPlanner.planDivider(
				beforeMidnight, afterMidnight, 10, UTC, TODAY, TimestampFormat.SHORT
		);

		assertTrue(divider.isPresent());
		assertEquals("── 00:01 ──", divider.get());
	}

	@Test
	@DisplayName("Formats Yesterday, older dates (MMM d, HH:mm), and Previous Session dividers accurately")
	void formatsRelativeDatesAndPreviousSession() {
		ChatMessage yesterdayMsg = msgAt("2026-12-25T22:15:00Z", true);
		ChatMessage olderMsg = msgAt("2026-12-20T17:00:00Z", false);
		ChatMessage liveAfterHistory = msgAt("2026-12-26T10:00:00Z", false);

		assertEquals(
				Optional.of("── Previous Session · Yesterday, 22:15 ──"),
				TimeDividerPlanner.planDivider(null, yesterdayMsg, 10, UTC, TODAY, TimestampFormat.SHORT)
		);
		assertEquals(
				Optional.of("── Dec 20, 17:00 ──"),
				TimeDividerPlanner.planDivider(null, olderMsg, 10, UTC, TODAY, TimestampFormat.SHORT)
		);
		// Transition from restored previous session into live session always inserts a divider
		assertEquals(
				Optional.of("── 10:00 ──"),
				TimeDividerPlanner.planDivider(yesterdayMsg, liveAfterHistory, 60, UTC, TODAY, TimestampFormat.SHORT)
		);
	}
}
