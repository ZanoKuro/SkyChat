package dev.zanokuro.skychat.model;

/**
 * Immutable toggle set controlling compact message formatting inside SkyChat HUD windows.
 *
 * @param hideChannelPrefix strips redundant channel prefixes ({@code Guild > }, {@code Party > }, etc.)
 *                          when displayed in a window subscribed to that channel
 * @param hidePlayerRanks   strips Hypixel player rank tags ({@code [VIP+]}, {@code [MVP++]}, etc.)
 *                          from the sender header
 * @param hideGuildRanks    strips guild rank tags ({@code [GM]}, {@code [Officer]}, {@code [TAG]})
 *                          following the sender username
 */
public record CompactFormatOptions(
		boolean hideChannelPrefix,
		boolean hidePlayerRanks,
		boolean hideGuildRanks
) {
	public static final CompactFormatOptions NONE = new CompactFormatOptions(false, false, false);

	public boolean isAnyEnabled() {
		return hideChannelPrefix || hidePlayerRanks || hideGuildRanks;
	}
}
