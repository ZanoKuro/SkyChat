package dev.zanokuro.skychat.filter;

import dev.zanokuro.skychat.model.FilterRule;

import java.util.List;
import java.util.Set;

/**
 * Outcome of evaluating all active {@link FilterRule}s against a {@link dev.zanokuro.skychat.model.ChatMessage}.
 *
 * @param hidden                 if {@code true}, drop the message completely from both SkyChat and vanilla chat
 * @param suppressDefaultRouting if {@code true}, skip normal channel-based HUD routing (used by {@code ROUTE_TO_WINDOW})
 * @param targetWindowIds        ordered destination window IDs requested by {@code ROUTE_TO_WINDOW} / {@code COPY_TO_WINDOW}
 * @param highlightColor         optional ARGB tint from the highest-priority matching {@code HIGHLIGHT} rule
 * @param playSound              if {@code true}, play a subtle client-side ping sound
 * @param matchedRules           all rules that matched during evaluation (in execution order)
 */
public record FilterResult(
		boolean hidden,
		boolean suppressDefaultRouting,
		Set<String> targetWindowIds,
		Integer highlightColor,
		boolean playSound,
		List<FilterRule> matchedRules
) {
	public static final FilterResult PASS_THROUGH = new FilterResult(
			false,
			false,
			Set.of(),
			null,
			false,
			List.of()
	);

	public FilterResult {
		targetWindowIds = targetWindowIds == null ? Set.of() : Set.copyOf(targetWindowIds);
		matchedRules = matchedRules == null ? List.of() : List.copyOf(matchedRules);
	}

	public static FilterResult hiddenBy(List<FilterRule> matched) {
		return new FilterResult(true, true, Set.of(), null, false, matched);
	}
}
