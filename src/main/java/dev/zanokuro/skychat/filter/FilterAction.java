package dev.zanokuro.skychat.filter;

/**
 * Action executed when a {@link dev.zanokuro.skychat.model.FilterRule} matches a chat message.
 */
public enum FilterAction {
	HIDE("Hide"),
	ROUTE_TO_WINDOW("Route to Window"),
	COPY_TO_WINDOW("Copy to Window"),
	HIGHLIGHT("Highlight");

	private final String displayName;

	FilterAction(String displayName) {
		this.displayName = displayName;
	}

	public String displayName() {
		return displayName;
	}

	public boolean usesTargetWindow() {
		return this == ROUTE_TO_WINDOW || this == COPY_TO_WINDOW;
	}
}
