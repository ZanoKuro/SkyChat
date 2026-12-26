package dev.zanokuro.skychat.model;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

/**
 * Configurable local client timestamp formats prepended to incoming chat messages.
 */
public enum TimestampFormat {
	SHORT("HH:mm"),
	LONG("HH:mm:ss");

	private final String pattern;
	private final DateTimeFormatter formatter;

	TimestampFormat(String pattern) {
		this.pattern = pattern;
		this.formatter = DateTimeFormatter.ofPattern(pattern);
	}

	public String pattern() {
		return pattern;
	}

	/**
	 * Formats the given time without surrounding brackets (e.g. {@code 15:42}).
	 */
	public String format(LocalTime time) {
		Objects.requireNonNull(time, "time must not be null");
		return formatter.format(time);
	}

	/**
	 * Formats the given time as a chat prefix with brackets and a trailing space (e.g. {@code [15:42] }).
	 */
	public String formatPrefix(LocalTime time) {
		return "[" + format(time) + "] ";
	}
}
