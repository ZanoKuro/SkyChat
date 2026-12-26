package dev.zanokuro.skychat.parser;

import dev.zanokuro.skychat.model.ChatChannel;
import dev.zanokuro.skychat.model.CompactFormatOptions;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java, {@link Component}-aware formatter that strips redundant Hypixel channel prefixes,
 * player rank tags, and guild rank tags from the sender header (strictly before the first sender {@code :})
 * while preserving all {@link Style} trees, colors, {@link net.minecraft.network.chat.ClickEvent}s,
 * and {@link net.minecraft.network.chat.HoverEvent}s on the username and message body.
 */
public final class CompactTextFormatter {

	private static final Pattern LEADING_TIMESTAMP_PATTERN = Pattern.compile("^\\[\\d{2}:\\d{2}(?::\\d{2})?] ");

	private static final Pattern CHANNEL_PREFIX_PATTERN = Pattern.compile(
			"^(?:Guild > |Officer > |Party > |Co-op > )"
	);

	private static final Pattern DM_PREFIX_PATTERN = Pattern.compile(
			"^(From |To )(?:\\[[^\\]]+] )?[A-Za-z0-9_]{1,16}:"
	);

	// Matches known Hypixel player rank tags (and optional trailing space) before the username
	private static final Pattern PLAYER_RANK_PATTERN = Pattern.compile(
			"\\[(?:VIP\\+?|MVP\\+{0,2}|YOUTUBE|YT|ADMIN|MOD|GM|HELPER|OWNER|BUILD TEAM|MOJANG|EVENTS|PIG\\+{1,3})] ?"
	);

	// Matches the sender header structure: optional prefixes + username + optional trailing guild rank tag(s)
	private static final Pattern SENDER_HEADER_PATTERN = Pattern.compile(
			"^(?<before>.*?)(?<username>[A-Za-z0-9_]{1,16})(?<guildRanks>(?: \\[[^\\]]+])+)\\s*$"
	);

	private static final Pattern SENDER_WITHOUT_GUILD_RANK_PATTERN = Pattern.compile(
			"^(?<before>.*?)(?<username>[A-Za-z0-9_]{1,16})\\s*$"
	);

	private CompactTextFormatter() {
	}

	/**
	 * Applies compact formatting options to {@code component}.
	 *
	 * @param component              input Minecraft {@link Component} (may include a leading {@code [HH:mm] } timestamp)
	 * @param channel                classified {@link ChatChannel} of the message
	 * @param options                user-configured compact formatting flags
	 * @param windowSubscribesToChan {@code true} if the target window is subscribed to {@code channel}
	 *                               (guards {@code hideChannelPrefix})
	 * @return formatted {@link Component} with original styles, click events, and hover events preserved
	 */
	public static Component format(
			Component component,
			ChatChannel channel,
			CompactFormatOptions options,
			boolean windowSubscribesToChan
	) {
		if (component == null) {
			return Component.empty();
		}
		if (options == null || !options.isAnyEnabled()) {
			return component;
		}

		boolean stripChannel = options.hideChannelPrefix() && windowSubscribesToChan;
		boolean stripPlayerRanks = options.hidePlayerRanks();
		boolean stripGuildRanks = options.hideGuildRanks();
		if (!stripChannel && !stripPlayerRanks && !stripGuildRanks) {
			return component;
		}

		List<StyledRun> runs = flattenToRuns(component);
		if (runs.isEmpty()) {
			return component;
		}

		StringBuilder fullBuilder = new StringBuilder();
		for (StyledRun run : runs) {
			fullBuilder.append(run.text());
		}
		String fullPlain = fullBuilder.toString();
		if (fullPlain.isEmpty()) {
			return component;
		}

		// Preserve any leading client timestamp ([HH:mm] or [HH:mm:ss])
		int headerStart = 0;
		Matcher tsMatcher = LEADING_TIMESTAMP_PATTERN.matcher(fullPlain);
		if (tsMatcher.find()) {
			headerStart = tsMatcher.end();
		}
		if (headerStart >= fullPlain.length()) {
			return component;
		}

		List<IntRange> removals = new ArrayList<>(3);
		String afterTimestamp = fullPlain.substring(headerStart);

		// 1. Optional channel prefix stripping (only at start of message content)
		int afterChannelOffset = headerStart;
		Matcher chMatcher = CHANNEL_PREFIX_PATTERN.matcher(afterTimestamp);
		if (chMatcher.find()) {
			int prefixEnd = headerStart + chMatcher.end();
			if (stripChannel) {
				removals.add(new IntRange(headerStart, prefixEnd));
			}
			afterChannelOffset = prefixEnd;
		} else {
			Matcher dmMatcher = DM_PREFIX_PATTERN.matcher(afterTimestamp);
			if (dmMatcher.find() && (channel == null || channel == ChatChannel.DM)) {
				int prefixEnd = headerStart + dmMatcher.end(1);
				if (stripChannel) {
					removals.add(new IntRange(headerStart, prefixEnd));
				}
				afterChannelOffset = prefixEnd;
			}
		}

		// 2. Player ranks & Guild ranks strictly inside the sender header before the first ':'
		// Never strip rank tags from SkyBlock system announcements (e.g. [BOSS], [Bazaar], [Auction])
		if ((stripPlayerRanks || stripGuildRanks) && channel != ChatChannel.SKYBLOCK_SYSTEM) {
			int colonIdx = fullPlain.indexOf(':', afterChannelOffset);
			if (colonIdx > afterChannelOffset) {
				String senderHeader = fullPlain.substring(afterChannelOffset, colonIdx);

				Matcher withGuildMatcher = SENDER_HEADER_PATTERN.matcher(senderHeader);
				if (withGuildMatcher.matches()) {
					int beforeStart = afterChannelOffset + withGuildMatcher.start("before");
					String beforeUsername = withGuildMatcher.group("before");
					if (stripPlayerRanks && !beforeUsername.isEmpty()) {
						collectPlayerRankRemovals(beforeUsername, beforeStart, removals);
					}
					if (stripGuildRanks) {
						int guildStart = afterChannelOffset + withGuildMatcher.start("guildRanks");
						int guildEnd = afterChannelOffset + withGuildMatcher.end("guildRanks");
						removals.add(new IntRange(guildStart, guildEnd));
					}
				} else {
					Matcher noGuildMatcher = SENDER_WITHOUT_GUILD_RANK_PATTERN.matcher(senderHeader);
					if (noGuildMatcher.matches()) {
						int beforeStart = afterChannelOffset + noGuildMatcher.start("before");
						String beforeUsername = noGuildMatcher.group("before");
						if (stripPlayerRanks && !beforeUsername.isEmpty()) {
							collectPlayerRankRemovals(beforeUsername, beforeStart, removals);
						}
					}
				}
			}
		}

		if (removals.isEmpty()) {
			return component;
		}

		List<IntRange> mergedRemovals = mergeRanges(removals);
		return rebuildWithoutRanges(runs, mergedRemovals);
	}

	private static void collectPlayerRankRemovals(String beforeUsername, int baseOffset, List<IntRange> removals) {
		Matcher rankMatcher = PLAYER_RANK_PATTERN.matcher(beforeUsername);
		while (rankMatcher.find()) {
			removals.add(new IntRange(baseOffset + rankMatcher.start(), baseOffset + rankMatcher.end()));
		}
	}

	private static List<StyledRun> flattenToRuns(Component component) {
		List<StyledRun> runs = new ArrayList<>();
		component.visit((style, text) -> {
			if (text != null && !text.isEmpty()) {
				appendWithLegacyCodesExpanded(text, style, runs);
			}
			return Optional.empty();
		}, Style.EMPTY);
		return runs;
	}

	/**
	 * Expands legacy {@code §} formatting codes into style-preserving sub-runs so
	 * style/color transitions inside legacy strings remain intact when prefixes are trimmed.
	 */
	private static void appendWithLegacyCodesExpanded(String text, Style baseStyle, List<StyledRun> out) {
		if (text.indexOf('\u00a7') < 0) {
			out.add(new StyledRun(text, baseStyle));
			return;
		}

		Style currentStyle = baseStyle;
		StringBuilder buffer = new StringBuilder(text.length());
		int len = text.length();
		for (int i = 0; i < len; i++) {
			char c = text.charAt(i);
			if (c == '\u00a7' && i + 1 < len) {
				ChatFormatting formatting = ChatFormatting.getByCode(text.charAt(i + 1));
				if (formatting != null) {
					if (!buffer.isEmpty()) {
						out.add(new StyledRun(buffer.toString(), currentStyle));
						buffer.setLength(0);
					}
					currentStyle = currentStyle.applyLegacyFormat(formatting);
					i++;
					continue;
				}
			}
			buffer.append(c);
		}
		if (!buffer.isEmpty()) {
			out.add(new StyledRun(buffer.toString(), currentStyle));
		}
	}

	private static List<IntRange> mergeRanges(List<IntRange> ranges) {
		List<IntRange> sorted = new ArrayList<>(ranges);
		sorted.sort(Comparator.comparingInt(IntRange::start));
		List<IntRange> merged = new ArrayList<>(sorted.size());
		for (IntRange next : sorted) {
			if (next.start() >= next.end()) {
				continue;
			}
			if (merged.isEmpty()) {
				merged.add(next);
			} else {
				IntRange prev = merged.get(merged.size() - 1);
				if (next.start() <= prev.end()) {
					merged.set(merged.size() - 1, new IntRange(prev.start(), Math.max(prev.end(), next.end())));
				} else {
					merged.add(next);
				}
			}
		}
		return merged;
	}

	private static Component rebuildWithoutRanges(List<StyledRun> runs, List<IntRange> removals) {
		MutableComponent root = Component.empty();
		int removalIdx = 0;
		int globalPos = 0;

		Style pendingStyle = null;
		StringBuilder pendingText = new StringBuilder();

		for (StyledRun run : runs) {
			String text = run.text();
			int runStart = globalPos;
			int runEnd = runStart + text.length();
			int cursor = runStart;

			while (removalIdx < removals.size() && removals.get(removalIdx).end() <= runStart) {
				removalIdx++;
			}

			int localRemIdx = removalIdx;
			while (cursor < runEnd) {
				if (localRemIdx >= removals.size() || removals.get(localRemIdx).start() >= runEnd) {
					String keep = text.substring(cursor - runStart);
					if (!keep.isEmpty()) {
						pendingStyle = appendSlice(root, pendingStyle, pendingText, run.style(), keep);
					}
					break;
				}

				IntRange rem = removals.get(localRemIdx);
				if (rem.start() > cursor) {
					String keep = text.substring(cursor - runStart, rem.start() - runStart);
					if (!keep.isEmpty()) {
						pendingStyle = appendSlice(root, pendingStyle, pendingText, run.style(), keep);
					}
				}
				cursor = Math.min(runEnd, rem.end());
				if (rem.end() <= runEnd) {
					localRemIdx++;
				}
			}

			globalPos = runEnd;
		}

		if (!pendingText.isEmpty() && pendingStyle != null) {
			root.append(Component.literal(pendingText.toString()).setStyle(pendingStyle));
		}
		return root;
	}

	private static Style appendSlice(
			MutableComponent root,
			Style pendingStyle,
			StringBuilder pendingText,
			Style sliceStyle,
			String sliceText
	) {
		if (pendingStyle == null) {
			pendingText.append(sliceText);
			return sliceStyle;
		}
		if (pendingStyle.equals(sliceStyle)) {
			pendingText.append(sliceText);
			return pendingStyle;
		}
		if (!pendingText.isEmpty()) {
			root.append(Component.literal(pendingText.toString()).setStyle(pendingStyle));
			pendingText.setLength(0);
		}
		pendingText.append(sliceText);
		return sliceStyle;
	}

	private record StyledRun(String text, Style style) {
	}

	private record IntRange(int start, int end) {
	}
}
