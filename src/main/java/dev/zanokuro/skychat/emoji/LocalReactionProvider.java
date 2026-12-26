package dev.zanokuro.skychat.emoji;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Default 100% client-side {@link ReactionSyncProvider} implementation.
 * Stores local message reactions in bounded memory and never sends chat packets.
 */
public final class LocalReactionProvider implements ReactionSyncProvider {

	public static final int DEFAULT_MAX_TRACKED_MESSAGES = 500;

	private final int maxTrackedMessages;
	private final Map<UUID, LinkedHashMap<String, Integer>> reactionCounts;
	private final Map<UUID, Set<String>> localUserReactions;

	public LocalReactionProvider() {
		this(DEFAULT_MAX_TRACKED_MESSAGES);
	}

	public LocalReactionProvider(int maxTrackedMessages) {
		this.maxTrackedMessages = Math.max(16, maxTrackedMessages);
		this.reactionCounts = new LinkedHashMap<>(64, 0.75f, false) {
			@Override
			protected boolean removeEldestEntry(Map.Entry<UUID, LinkedHashMap<String, Integer>> eldest) {
				if (size() > LocalReactionProvider.this.maxTrackedMessages) {
					localUserReactions.remove(eldest.getKey());
					return true;
				}
				return false;
			}
		};
		this.localUserReactions = new LinkedHashMap<>();
	}

	@Override
	public Map<String, Integer> toggleReaction(UUID messageId, String emoji) {
		if (messageId == null || emoji == null || emoji.isBlank()) {
			return Map.of();
		}

		Set<String> userSet = localUserReactions.computeIfAbsent(messageId, id -> new LinkedHashSet<>());
		LinkedHashMap<String, Integer> counts = reactionCounts.computeIfAbsent(messageId, id -> new LinkedHashMap<>());

		if (userSet.remove(emoji)) {
			int next = counts.getOrDefault(emoji, 1) - 1;
			if (next <= 0) {
				counts.remove(emoji);
			} else {
				counts.put(emoji, next);
			}
		} else {
			userSet.add(emoji);
			counts.put(emoji, counts.getOrDefault(emoji, 0) + 1);
		}

		if (counts.isEmpty()) {
			reactionCounts.remove(messageId);
			localUserReactions.remove(messageId);
			return Map.of();
		}
		return Collections.unmodifiableMap(new LinkedHashMap<>(counts));
	}

	@Override
	public Map<String, Integer> getReactions(UUID messageId) {
		if (messageId == null) {
			return Map.of();
		}
		LinkedHashMap<String, Integer> counts = reactionCounts.get(messageId);
		if (counts == null || counts.isEmpty()) {
			return Map.of();
		}
		return Collections.unmodifiableMap(new LinkedHashMap<>(counts));
	}

	@Override
	public boolean hasReacted(UUID messageId, String emoji) {
		if (messageId == null || emoji == null) {
			return false;
		}
		Set<String> userSet = localUserReactions.get(messageId);
		return userSet != null && userSet.contains(emoji);
	}

	@Override
	public void seedReactions(UUID messageId, Map<String, Integer> reactions) {
		if (messageId == null || reactions == null || reactions.isEmpty()) {
			return;
		}
		LinkedHashMap<String, Integer> counts = new LinkedHashMap<>();
		Set<String> userSet = new LinkedHashSet<>();
		for (Map.Entry<String, Integer> entry : reactions.entrySet()) {
			if (entry.getKey() != null && !entry.getKey().isBlank()
					&& entry.getValue() != null && entry.getValue() > 0) {
				counts.put(entry.getKey(), entry.getValue());
				userSet.add(entry.getKey());
			}
		}
		if (!counts.isEmpty()) {
			reactionCounts.put(messageId, counts);
			localUserReactions.put(messageId, userSet);
		}
	}

	@Override
	public void clear() {
		reactionCounts.clear();
		localUserReactions.clear();
	}
}
