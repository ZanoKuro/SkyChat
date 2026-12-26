package dev.zanokuro.skychat.emoji;

import java.util.Map;
import java.util.UUID;

/**
 * Extensible provider interface for message reactions.
 * The default {@link LocalReactionProvider} stores reactions purely client-side
 * with zero Hypixel chat packets.
 */
public interface ReactionSyncProvider {

	/**
	 * Toggles the local user's reaction with {@code emoji} on the given message
	 * and returns the updated immutable emoji-to-count map.
	 */
	Map<String, Integer> toggleReaction(UUID messageId, String emoji);

	/**
	 * Returns the current immutable emoji-to-count map for the given message.
	 */
	Map<String, Integer> getReactions(UUID messageId);

	/**
	 * Returns {@code true} if the local player currently has {@code emoji} toggled on {@code messageId}.
	 */
	boolean hasReacted(UUID messageId, String emoji);

	/**
	 * Restores previously saved local reactions for a message loaded from persistent history.
	 */
	default void seedReactions(UUID messageId, Map<String, Integer> reactions) {
	}

	/**
	 * Clears all stored reactions.
	 */
	void clear();
}
