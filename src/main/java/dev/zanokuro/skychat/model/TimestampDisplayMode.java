package dev.zanokuro.skychat.model;

/**
 * Controls how timestamps are displayed inside SkyChat HUD windows.
 */
public enum TimestampDisplayMode {
	GROUPED_DIVIDER("Grouped Dividers"),
	INLINE("Inline"),
	BOTH("Both"),
	OFF("Off");

	private final String displayName;

	TimestampDisplayMode(String displayName) {
		this.displayName = displayName;
	}

	public String displayName() {
		return displayName;
	}

	public boolean showsDividers() {
		return this == GROUPED_DIVIDER || this == BOTH;
	}

	public boolean showsInline() {
		return this == INLINE || this == BOTH;
	}

	public TimestampDisplayMode next() {
		TimestampDisplayMode[] values = values();
		return values[(ordinal() + 1) % values.length];
	}
}
