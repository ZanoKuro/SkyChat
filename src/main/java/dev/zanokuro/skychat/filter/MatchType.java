package dev.zanokuro.skychat.filter;

/**
 * Matching mode used by a {@link dev.zanokuro.skychat.model.FilterRule}.
 */
public enum MatchType {
	CONTAINS("Contains"),
	REGEX("Regex"),
	STARTS_WITH("Starts With");

	private final String displayName;

	MatchType(String displayName) {
		this.displayName = displayName;
	}

	public String displayName() {
		return displayName;
	}
}
