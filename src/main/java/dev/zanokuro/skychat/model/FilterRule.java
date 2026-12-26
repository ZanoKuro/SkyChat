package dev.zanokuro.skychat.model;

import dev.zanokuro.skychat.filter.FilterAction;
import dev.zanokuro.skychat.filter.MatchType;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Immutable user-configurable chat filter rule.
 *
 * @param id             unique rule identifier (UUID string)
 * @param name           display name shown in {@code FilterManagerScreen}
 * @param enabled        whether this rule is active at runtime
 * @param priority       execution order (lower value executes first)
 * @param sourceChannels channels this rule applies to (empty set = all channels)
 * @param matchType      keyword or Regex match strategy
 * @param pattern        keyword or Regex pattern (maximum {@value #MAX_PATTERN_LENGTH} chars)
 * @param caseSensitive  whether matching respects letter casing
 * @param action         effect applied when the rule matches
 * @param targetWindowId destination HUD window ID for {@code ROUTE_TO_WINDOW} / {@code COPY_TO_WINDOW}
 * @param highlightColor ARGB highlight tint used by {@code HIGHLIGHT}
 * @param playSound      whether to play a subtle client-side ping sound on match
 */
public record FilterRule(
		String id,
		String name,
		boolean enabled,
		int priority,
		Set<ChatChannel> sourceChannels,
		MatchType matchType,
		String pattern,
		boolean caseSensitive,
		FilterAction action,
		String targetWindowId,
		int highlightColor,
		boolean playSound
) {
	public static final int MAX_PATTERN_LENGTH = 256;
	public static final int DEFAULT_HIGHLIGHT_COLOR = 0x55F59E0B;
	public static final String PLAYER_NAME_PLACEHOLDER = "{player}";

	public FilterRule {
		id = (id == null || id.isBlank()) ? UUID.randomUUID().toString() : id;
		name = (name == null || name.isBlank()) ? "Untitled Rule" : name;
		sourceChannels = sourceChannels == null ? Set.of() : Set.copyOf(sourceChannels);
		matchType = Objects.requireNonNullElse(matchType, MatchType.CONTAINS);
		pattern = pattern == null ? "" : pattern;
		action = Objects.requireNonNullElse(action, FilterAction.HIDE);
		targetWindowId = targetWindowId == null ? "" : targetWindowId;
	}

	public FilterRule withEnabled(boolean newEnabled) {
		return new FilterRule(
				id, name, newEnabled, priority, sourceChannels, matchType,
				pattern, caseSensitive, action, targetWindowId, highlightColor, playSound
		);
	}

	public FilterRule withPriority(int newPriority) {
		return new FilterRule(
				id, name, enabled, newPriority, sourceChannels, matchType,
				pattern, caseSensitive, action, targetWindowId, highlightColor, playSound
		);
	}
}
