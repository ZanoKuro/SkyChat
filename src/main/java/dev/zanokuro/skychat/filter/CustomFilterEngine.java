package dev.zanokuro.skychat.filter;

import dev.zanokuro.skychat.model.ChatChannel;
import dev.zanokuro.skychat.model.ChatMessage;
import dev.zanokuro.skychat.model.FilterRule;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Pure-Java custom chat filter engine that pre-compiles Regex patterns on rule load/save,
 * guards against excessive pattern lengths (ReDoS protection), safely tracks malformed Regex rules
 * without crashing, and evaluates rules in ascending priority order.
 */
public final class CustomFilterEngine {

	private final Supplier<String> playerNameSupplier;
	private List<FilterRule> rules = List.of();
	private List<CompiledRule> compiledRules = List.of();
	private Map<String, String> ruleErrors = Map.of();
	private String lastResolvedPlayerName = "";

	public CustomFilterEngine() {
		this(() -> "");
	}

	public CustomFilterEngine(Supplier<String> playerNameSupplier) {
		this.playerNameSupplier = Objects.requireNonNull(playerNameSupplier, "playerNameSupplier must not be null");
	}

	/**
	 * Replaces the engine's rule list and pre-compiles all patterns immediately.
	 * Invalid or overly long Regex patterns are recorded in {@link #getRuleError(String)}
	 * and skipped at runtime instead of throwing.
	 */
	public void setRules(List<FilterRule> newRules) {
		List<FilterRule> sorted = new ArrayList<>(newRules == null ? List.of() : newRules);
		sorted.sort(Comparator.comparingInt(FilterRule::priority));
		this.rules = Collections.unmodifiableList(sorted);
		recompileAll();
	}

	/**
	 * Re-compiles all rules (for example when the active player's IGN becomes available).
	 */
	public void recompileAll() {
		String playerName = safePlayerName();
		this.lastResolvedPlayerName = playerName;

		List<CompiledRule> compiled = new ArrayList<>(rules.size());
		Map<String, String> errors = new LinkedHashMap<>();

		for (FilterRule rule : rules) {
			CompiledRule compiledRule = compileRule(rule, playerName);
			compiled.add(compiledRule);
			if (compiledRule.errorMessage() != null) {
				errors.put(rule.id(), compiledRule.errorMessage());
			}
		}

		this.compiledRules = Collections.unmodifiableList(compiled);
		this.ruleErrors = Collections.unmodifiableMap(errors);
	}

	public List<FilterRule> getRules() {
		return rules;
	}

	/**
	 * Returns the compile/validation error message for the given rule ID, or {@code null} if valid.
	 */
	public String getRuleError(String ruleId) {
		return ruleId == null ? null : ruleErrors.get(ruleId);
	}

	public Map<String, String> getRuleErrors() {
		return ruleErrors;
	}

	/**
	 * Evaluates all enabled, valid rules against the given {@link ChatMessage} in priority order
	 * (lower priority executes first).
	 */
	public FilterResult evaluate(ChatMessage message) {
		if (message == null || compiledRules.isEmpty()) {
			return FilterResult.PASS_THROUGH;
		}

		// Re-resolve {player} patterns only if the player's IGN changed (e.g. account/session init)
		String currentPlayerName = safePlayerName();
		if (!currentPlayerName.equals(lastResolvedPlayerName)) {
			recompileAll();
		}

		String plainText = message.plainText();
		ChatChannel channel = message.channel();

		boolean suppressDefaultRouting = false;
		Set<String> targetWindows = new LinkedHashSet<>();
		Integer highlightColor = null;
		boolean playSound = false;
		List<FilterRule> matchedRules = new ArrayList<>();

		for (CompiledRule compiled : compiledRules) {
			FilterRule rule = compiled.rule();
			if (!rule.enabled() || !compiled.isValid()) {
				continue;
			}
			if (!rule.sourceChannels().isEmpty() && !rule.sourceChannels().contains(channel)) {
				continue;
			}
			if (!compiled.matches(plainText)) {
				continue;
			}

			matchedRules.add(rule);

			switch (rule.action()) {
				case HIDE -> {
					// High-priority HIDE immediately suppresses the message and overrides lower-priority rules.
					// If an even higher-priority ROUTE_TO_WINDOW already claimed the message, preserve that route.
					if (targetWindows.isEmpty()) {
						return FilterResult.hiddenBy(matchedRules);
					}
					suppressDefaultRouting = true;
				}
				case ROUTE_TO_WINDOW -> {
					suppressDefaultRouting = true;
					if (!rule.targetWindowId().isBlank()) {
						targetWindows.add(rule.targetWindowId());
					}
					if (rule.playSound()) {
						playSound = true;
					}
				}
				case COPY_TO_WINDOW -> {
					if (!rule.targetWindowId().isBlank()) {
						targetWindows.add(rule.targetWindowId());
					}
					if (rule.playSound()) {
						playSound = true;
					}
				}
				case HIGHLIGHT -> {
					if (highlightColor == null) {
						highlightColor = rule.highlightColor() != 0
								? rule.highlightColor()
								: FilterRule.DEFAULT_HIGHLIGHT_COLOR;
					}
					if (rule.playSound()) {
						playSound = true;
					}
				}
			}
		}

		if (matchedRules.isEmpty()) {
			return FilterResult.PASS_THROUGH;
		}
		return new FilterResult(
				false,
				suppressDefaultRouting,
				targetWindows,
				highlightColor,
				playSound,
				matchedRules
		);
	}

	/**
	 * Tests a single draft {@link FilterRule} against sample text for the Live Filter Tester UI.
	 */
	public static TestResult testDraftRule(FilterRule rule, ChatChannel sampleChannel, String sampleText, String playerName) {
		if (rule == null) {
			return new TestResult(false, "Rule is null");
		}
		CompiledRule compiled = compileRule(rule, playerName == null ? "" : playerName);
		if (!compiled.isValid()) {
			return new TestResult(false, compiled.errorMessage());
		}
		if (sampleChannel != null
				&& !rule.sourceChannels().isEmpty()
				&& !rule.sourceChannels().contains(sampleChannel)) {
			return new TestResult(false, null);
		}
		boolean matched = compiled.matches(sampleText == null ? "" : sampleText);
		return new TestResult(matched, null);
	}

	/**
	 * Validates a rule's pattern syntax and ReDoS length constraint without modifying engine state.
	 *
	 * @return {@code null} if valid, or a human-readable error message if invalid
	 */
	public static String validatePattern(FilterRule rule, String playerName) {
		if (rule == null) {
			return "Rule must not be null";
		}
		return compileRule(rule, playerName == null ? "" : playerName).errorMessage();
	}

	private static CompiledRule compileRule(FilterRule rule, String playerName) {
		String rawPattern = rule.pattern();
		if (rawPattern.length() > FilterRule.MAX_PATTERN_LENGTH) {
			return new CompiledRule(
					rule,
					null,
					null,
					false,
					"Pattern exceeds maximum length of " + FilterRule.MAX_PATTERN_LENGTH + " characters"
			);
		}
		if (rawPattern.isEmpty()) {
			return new CompiledRule(rule, null, null, false, "Pattern must not be empty");
		}

		String resolved = resolvePattern(rawPattern, playerName, rule.matchType() == MatchType.REGEX);
		if (resolved.isEmpty()) {
			// Placeholder like {player} when player name is not yet known: valid rule, inert match
			return new CompiledRule(rule, null, null, true, null);
		}

		if (rule.matchType() == MatchType.REGEX) {
			try {
				int flags = rule.caseSensitive() ? 0 : (Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
				Pattern compiled = Pattern.compile(resolved, flags);
				return new CompiledRule(rule, compiled, null, false, null);
			} catch (PatternSyntaxException ex) {
				String description = ex.getDescription() != null ? ex.getDescription() : ex.getMessage();
				return new CompiledRule(rule, null, null, false, "Invalid Regex: " + description);
			}
		}

		String normalized = rule.caseSensitive() ? resolved : resolved.toLowerCase(Locale.ROOT);
		return new CompiledRule(rule, null, normalized, false, null);
	}

	private static String resolvePattern(String rawPattern, String playerName, boolean escapeForRegex) {
		if (!rawPattern.contains(FilterRule.PLAYER_NAME_PLACEHOLDER)) {
			return rawPattern;
		}
		if (playerName == null || playerName.isBlank()) {
			return "";
		}
		String replacement = escapeForRegex ? Pattern.quote(playerName) : playerName;
		return rawPattern.replace(FilterRule.PLAYER_NAME_PLACEHOLDER, replacement);
	}

	private String safePlayerName() {
		try {
			String name = playerNameSupplier.get();
			return name == null ? "" : name;
		} catch (Exception ignored) {
			return "";
		}
	}

	public record TestResult(boolean matched, String errorMessage) {
		public boolean isValid() {
			return errorMessage == null;
		}
	}

	private record CompiledRule(
			FilterRule rule,
			Pattern regexPattern,
			String normalizedLiteral,
			boolean inertPlaceholder,
			String errorMessage
	) {
		boolean isValid() {
			return errorMessage == null;
		}

		boolean matches(String plainText) {
			if (!isValid() || inertPlaceholder || plainText == null || plainText.isEmpty()) {
				return false;
			}
			return switch (rule.matchType()) {
				case REGEX -> regexPattern != null && regexPattern.matcher(plainText).find();
				case CONTAINS -> {
					if (normalizedLiteral == null || normalizedLiteral.isEmpty()) {
						yield false;
					}
					String haystack = rule.caseSensitive() ? plainText : plainText.toLowerCase(Locale.ROOT);
					yield haystack.contains(normalizedLiteral);
				}
				case STARTS_WITH -> {
					if (normalizedLiteral == null || normalizedLiteral.isEmpty()) {
						yield false;
					}
					String haystack = rule.caseSensitive() ? plainText : plainText.toLowerCase(Locale.ROOT);
					yield haystack.startsWith(normalizedLiteral);
				}
			};
		}
	}
}
