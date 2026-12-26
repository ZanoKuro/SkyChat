package dev.zanokuro.skychat.parser;

import dev.zanokuro.skychat.model.ChatChannel;
import dev.zanokuro.skychat.model.ChatMessage;
import dev.zanokuro.skychat.model.TimestampFormat;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Pure-Java parser that classifies Hypixel SkyBlock chat messages into {@link ChatChannel}s
 * and prepends local client-side timestamps without stripping {@link net.minecraft.network.chat.Style},
 * {@link net.minecraft.network.chat.ClickEvent}, or {@link net.minecraft.network.chat.HoverEvent} metadata.
 */
public final class HypixelChatParser {

	private static final Pattern GUILD_PATTERN = Pattern.compile("^Guild > (?=\\S).+", Pattern.DOTALL);
	private static final Pattern OFFICER_PATTERN = Pattern.compile("^Officer > (?=\\S).+", Pattern.DOTALL);
	private static final Pattern PARTY_PATTERN = Pattern.compile("^Party > (?=\\S).+", Pattern.DOTALL);
	private static final Pattern COOP_PATTERN = Pattern.compile("^Co-op > (?=\\S).+", Pattern.DOTALL);

	// Direct messages: "From [RANK] Username: ..." or "To Username: ..."
	private static final Pattern DM_PATTERN = Pattern.compile(
			"^(?:From|To) (?:\\[[^\\]]+\\] )?[A-Za-z0-9_]{1,16}: .*",
			Pattern.DOTALL
	);

	// SkyBlock system announcements: Bazaar, Auction, Bank, Dungeon, and Slayer
	private static final Pattern SKYBLOCK_SYSTEM_PATTERN = Pattern.compile(
			"^(?:"
					+ "\\[Bazaar\\] .+"
					+ "|\\[Auction\\] .+"
					+ "|\\[Bank\\] .+"
					+ "|You (?:deposited|withdrew) [\\d,]+ coins!.*"
					+ "|You have (?:deposited|withdrawn) [\\d,]+ coins.*"
					+ "|You have just received [\\d,]+ coins as bank interest!.*"
					+ "|Bank Interest!.*"
					+ "|\\[BOSS\\] .+"
					+ "|\\[(?:DUNGEON|Catacombs)\\] .+"
					+ "|DUNGEON BUFF! .+"
					+ "|A (?:Blood|Wither) Key was picked up!.*"
					+ "|(?:[A-Za-z0-9_]{1,16} )?has obtained (?:Blood|Wither) Key!.*"
					+ "|The (?:Blood|Wither) Door has been opened!.*"
					+ "|PUZZLE (?:SOLVED|FAIL)! .+"
					+ "|Milestone [IVX]+: .+"
					+ "|☠ .+"
					+ "|\\[Slayer\\] .+"
					+ "|SLAYER QUEST (?:STARTED|COMPLETE|FAILED)!.*"
					+ "|NICE! SLAYER BOSS SLAIN!.*"
					+ "|BOSS SLAIN!.*"
					+ "|(?:VERY RARE|CRAZY RARE|INSANE|RARE|PRAY RNGESUS) DROP! .+"
					+ ")",
			Pattern.DOTALL
	);

	private final Clock clock;
	private volatile TimestampFormat defaultTimestampFormat;

	public HypixelChatParser() {
		this(Clock.systemDefaultZone(), TimestampFormat.SHORT);
	}

	public HypixelChatParser(Clock clock, TimestampFormat defaultTimestampFormat) {
		this.clock = Objects.requireNonNull(clock, "clock must not be null");
		this.defaultTimestampFormat = Objects.requireNonNull(
				defaultTimestampFormat,
				"defaultTimestampFormat must not be null"
		);
	}

	public TimestampFormat getDefaultTimestampFormat() {
		return defaultTimestampFormat;
	}

	public void setDefaultTimestampFormat(TimestampFormat format) {
		this.defaultTimestampFormat = Objects.requireNonNull(format, "format must not be null");
	}

	/**
	 * Parses an incoming Minecraft {@link Component} using the parser's clock and default timestamp format.
	 * Safely handles {@code null} inputs by substituting an empty component.
	 */
	public ChatMessage parse(Component message) {
		Instant now = clock.instant();
		LocalTime localTime = now.atZone(clock.getZone()).toLocalTime();
		return parse(message, now, localTime, defaultTimestampFormat);
	}

	/**
	 * Parses an incoming Minecraft {@link Component} with an explicit local timestamp and format.
	 */
	public ChatMessage parse(Component message, LocalTime timestamp, TimestampFormat format) {
		Instant instant = timestamp == null
				? clock.instant()
				: LocalDate.now(clock).atTime(timestamp).atZone(clock.getZone()).toInstant();
		LocalTime safeTime = timestamp == null ? instant.atZone(clock.getZone()).toLocalTime() : timestamp;
		return parse(message, instant, safeTime, format);
	}

	/**
	 * Parses an incoming Minecraft {@link Component} with an explicit {@link Instant}, local time, and format.
	 */
	public ChatMessage parse(Component message, Instant receivedAt, LocalTime timestamp, TimestampFormat format) {
		Component safeOriginal = message == null ? Component.empty() : message;
		Instant safeInstant = receivedAt == null ? clock.instant() : receivedAt;
		LocalTime safeTimestamp = timestamp == null ? safeInstant.atZone(clock.getZone()).toLocalTime() : timestamp;
		TimestampFormat safeFormat = format == null ? defaultTimestampFormat : format;

		String plainText = stripFormatting(safeOriginal.getString());
		ChatChannel channel = classify(plainText);
		Component formattedText = prependTimestamp(safeOriginal, safeTimestamp, safeFormat);

		return new ChatMessage(
				UUID.randomUUID(),
				channel,
				safeInstant,
				safeTimestamp,
				safeOriginal,
				formattedText,
				plainText
		);
	}

	/**
	 * Classifies a raw or plain chat string into its {@link ChatChannel}.
	 * Strips legacy {@code §} formatting codes prior to matching.
	 */
	public ChatChannel classify(String text) {
		if (text == null || text.isEmpty()) {
			return ChatChannel.PUBLIC;
		}
		String plain = stripFormatting(text);
		if (plain.isEmpty()) {
			return ChatChannel.PUBLIC;
		}

		if (GUILD_PATTERN.matcher(plain).matches()) {
			return ChatChannel.GUILD;
		}
		if (OFFICER_PATTERN.matcher(plain).matches()) {
			return ChatChannel.OFFICER;
		}
		if (PARTY_PATTERN.matcher(plain).matches()) {
			return ChatChannel.PARTY;
		}
		if (COOP_PATTERN.matcher(plain).matches()) {
			return ChatChannel.COOP;
		}
		if (DM_PATTERN.matcher(plain).matches()) {
			return ChatChannel.DM;
		}
		if (SKYBLOCK_SYSTEM_PATTERN.matcher(plain).matches()) {
			return ChatChannel.SKYBLOCK_SYSTEM;
		}
		return ChatChannel.PUBLIC;
	}

	/**
	 * Prepends a dark-gray local timestamp prefix to a copy of the original {@link Component}.
	 * Wraps both in an unstyled root container so the timestamp's color does not bleed into
	 * unstyled portions of the original message, and all original {@link net.minecraft.network.chat.Style},
	 * {@link net.minecraft.network.chat.ClickEvent}, and {@link net.minecraft.network.chat.HoverEvent}
	 * components remain completely intact.
	 */
	public Component prependTimestamp(Component original, LocalTime timestamp, TimestampFormat format) {
		Component safeOriginal = original == null ? Component.empty() : original;
		LocalTime safeTimestamp = timestamp == null ? LocalTime.now(clock) : timestamp;
		TimestampFormat safeFormat = format == null ? defaultTimestampFormat : format;

		MutableComponent prefix = Component.literal(safeFormat.formatPrefix(safeTimestamp))
				.withStyle(ChatFormatting.DARK_GRAY);

		return Component.empty()
				.append(prefix)
				.append(safeOriginal.copy());
	}

	/**
	 * Null-safe helper that strips legacy Minecraft {@code §} formatting codes.
	 */
	public static String stripFormatting(String input) {
		if (input == null || input.isEmpty()) {
			return "";
		}
		String stripped = ChatFormatting.stripFormatting(input);
		return stripped == null ? "" : stripped;
	}
}
