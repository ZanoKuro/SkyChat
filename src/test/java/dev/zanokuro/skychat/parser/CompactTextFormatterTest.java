package dev.zanokuro.skychat.parser;

import dev.zanokuro.skychat.hud.ChatWindowManager;
import dev.zanokuro.skychat.model.ChatChannel;
import dev.zanokuro.skychat.model.CompactFormatOptions;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompactTextFormatterTest {

	@Test
	@DisplayName("Strips Guild, Officer, Party, Co-op, and From/To prefixes when window subscribes to the channel")
	void stripsChannelPrefixesWhenWindowSubscribes() {
		CompactFormatOptions opts = new CompactFormatOptions(true, false, false);

		assertEquals(
				"[15:42] ZanoKuro: hello",
				CompactTextFormatter.format(
						Component.literal("[15:42] Guild > ZanoKuro: hello"),
						ChatChannel.GUILD, opts, true
				).getString()
		);
		assertEquals(
				"[15:42] LeadMod: check apps",
				CompactTextFormatter.format(
						Component.literal("[15:42] Officer > LeadMod: check apps"),
						ChatChannel.OFFICER, opts, true
				).getString()
		);
		assertEquals(
				"[15:42] [VIP+] Mage: warp",
				CompactTextFormatter.format(
						Component.literal("[15:42] Party > [VIP+] Mage: warp"),
						ChatChannel.PARTY, opts, true
				).getString()
		);
		assertEquals(
				"[15:42] [MVP] Buddy: minions ready",
				CompactTextFormatter.format(
						Component.literal("[15:42] Co-op > [MVP] Buddy: minions ready"),
						ChatChannel.COOP, opts, true
				).getString()
		);
		assertEquals(
				"[15:42] [YOUTUBE] Trader: buying hype?",
				CompactTextFormatter.format(
						Component.literal("[15:42] From [YOUTUBE] Trader: buying hype?"),
						ChatChannel.DM, opts, true
				).getString()
		);
		assertEquals(
				"[15:42] [MVP++] ZanoKuro: deal!",
				CompactTextFormatter.format(
						Component.literal("[15:42] To [MVP++] ZanoKuro: deal!"),
						ChatChannel.DM, opts, true
				).getString()
		);

		// Does NOT strip channel prefix when displayed in an unsubscribed/custom window
		Component unchanged = Component.literal("[15:42] Guild > ZanoKuro: hello");
		assertSame(unchanged, CompactTextFormatter.format(unchanged, ChatChannel.GUILD, opts, false));
	}

	@Test
	@DisplayName("Strips [VIP+], [MVP++], [GM] while preserving username color and message body [brackets]")
	void stripsRanksPreservingUsernameColorAndBodyBrackets() {
		// Realistic multi-sibling Hypixel component where [MVP++] has split color for '++'
		MutableComponent msg = Component.empty()
				.append(Component.literal("[15:42] ").withStyle(ChatFormatting.DARK_GRAY))
				.append(Component.literal("Guild > ").withStyle(ChatFormatting.DARK_GREEN))
				.append(Component.literal("[MVP").withStyle(ChatFormatting.GOLD))
				.append(Component.literal("++").withStyle(ChatFormatting.RED))
				.append(Component.literal("] ").withStyle(ChatFormatting.GOLD))
				.append(Component.literal("ZanoKuro").withStyle(ChatFormatting.GOLD))
				.append(Component.literal(" [GM]").withStyle(ChatFormatting.DARK_GREEN))
				.append(Component.literal(": gg [VIP+] dropped [Hyperion] [GM]!").withStyle(ChatFormatting.WHITE));

		CompactFormatOptions allOn = new CompactFormatOptions(true, true, true);
		Component formatted = CompactTextFormatter.format(msg, ChatChannel.GUILD, allOn, true);

		assertEquals("[15:42] ZanoKuro: gg [VIP+] dropped [Hyperion] [GM]!", formatted.getString());

		// Verify username kept its GOLD color and timestamp kept DARK_GRAY
		List<StyledPart> parts = collectStyledParts(formatted);
		assertTrue(parts.stream().anyMatch(p ->
				p.text().equals("[15:42] ")
						&& TextColor.fromLegacyFormat(ChatFormatting.DARK_GRAY).equals(p.style().getColor())));
		assertTrue(parts.stream().anyMatch(p ->
				p.text().equals("ZanoKuro")
						&& TextColor.fromLegacyFormat(ChatFormatting.GOLD).equals(p.style().getColor())));
		assertTrue(parts.stream().anyMatch(p ->
				p.text().contains("[VIP+] dropped [Hyperion] [GM]!")
						&& TextColor.fromLegacyFormat(ChatFormatting.WHITE).equals(p.style().getColor())));
	}

	@Test
	@DisplayName("Preserves ClickEvent and HoverEvent on both username and message body")
	void preservesClickAndHoverEventsOnUsernameAndBody() {
		ClickEvent profileClick = new ClickEvent.RunCommand("/pv ZanoKuro");
		HoverEvent profileHover = new HoverEvent.ShowText(Component.literal("Inspect profile"));
		ClickEvent itemClick = new ClickEvent.SuggestCommand("/ah ZanoKuro");
		HoverEvent itemHover = new HoverEvent.ShowText(Component.literal("Hyperion ✪✪✪✪✪"));

		MutableComponent msg = Component.empty()
				.append(Component.literal("[15:42] ").withStyle(ChatFormatting.DARK_GRAY))
				.append(Component.literal("Party > ").withStyle(ChatFormatting.BLUE))
				.append(Component.literal("[VIP+] ").withStyle(ChatFormatting.GREEN))
				.append(Component.literal("ZanoKuro").withStyle(Style.EMPTY
						.withColor(ChatFormatting.GREEN)
						.withClickEvent(profileClick)
						.withHoverEvent(profileHover)))
				.append(Component.literal(" [Officer]").withStyle(ChatFormatting.DARK_GREEN))
				.append(Component.literal(": Check out "))
				.append(Component.literal("[Hyperion]").withStyle(Style.EMPTY
						.withColor(ChatFormatting.GOLD)
						.withClickEvent(itemClick)
						.withHoverEvent(itemHover)));

		CompactFormatOptions allOn = new CompactFormatOptions(true, true, true);
		Component formatted = CompactTextFormatter.format(msg, ChatChannel.PARTY, allOn, true);

		assertEquals("[15:42] ZanoKuro: Check out [Hyperion]", formatted.getString());

		List<StyledPart> parts = collectStyledParts(formatted);
		assertTrue(parts.stream().anyMatch(p ->
				p.text().equals("ZanoKuro")
						&& profileClick.equals(p.style().getClickEvent())
						&& profileHover.equals(p.style().getHoverEvent())
						&& TextColor.fromLegacyFormat(ChatFormatting.GREEN).equals(p.style().getColor())));
		assertTrue(parts.stream().anyMatch(p ->
				p.text().equals("[Hyperion]")
						&& itemClick.equals(p.style().getClickEvent())
						&& itemHover.equals(p.style().getHoverEvent())
						&& TextColor.fromLegacyFormat(ChatFormatting.GOLD).equals(p.style().getColor())));
	}

	@Test
	@DisplayName("Supports independent hidePlayerRanks vs hideGuildRanks toggles and protects SkyBlock system tags")
	void independentRankTogglesAndSystemTagProtection() {
		Component guildMsg = Component.literal("[15:42] Guild > [MVP+] Alex [Officer]: hi [ADMIN]");

		assertEquals(
				"[15:42] Guild > Alex [Officer]: hi [ADMIN]",
				CompactTextFormatter.format(
						guildMsg, ChatChannel.GUILD, new CompactFormatOptions(false, true, false), true
				).getString()
		);
		assertEquals(
				"[15:42] Guild > [MVP+] Alex: hi [ADMIN]",
				CompactTextFormatter.format(
						guildMsg, ChatChannel.GUILD, new CompactFormatOptions(false, false, true), true
				).getString()
		);

		// SkyBlock system [BOSS] / [Bazaar] / [Auction] prefixes are never stripped
		Component bossMsg = Component.literal("[15:42] [BOSS] Necron: Finally, I heard so much about you.");
		assertEquals(
				bossMsg.getString(),
				CompactTextFormatter.format(
						bossMsg, ChatChannel.SKYBLOCK_SYSTEM, new CompactFormatOptions(true, true, true), true
				).getString()
		);
	}

	@Test
	@DisplayName("Returns original component immediately when all toggles are off and handles legacy § codes")
	void fastPathAndLegacyColorCodes() {
		Component original = Component.literal("[15:42] Guild > [MVP++] ZanoKuro [GM]: gg");
		assertSame(original, CompactTextFormatter.format(original, ChatChannel.GUILD, CompactFormatOptions.NONE, true));
		assertEquals("", CompactTextFormatter.format(null, ChatChannel.GUILD, new CompactFormatOptions(true, true, true), true).getString());

		Component legacy = Component.literal("§8[15:42] §2Guild > §6[MVP++] §bZanoKuro §2[GM]§f: §agg");
		Component formatted = CompactTextFormatter.format(legacy, ChatChannel.GUILD, new CompactFormatOptions(true, true, true), true);
		assertEquals("[15:42] ZanoKuro: gg", formatted.getString());
		List<StyledPart> parts = collectStyledParts(formatted);
		assertTrue(parts.stream().anyMatch(p ->
				p.text().equals("ZanoKuro")
						&& TextColor.fromLegacyFormat(ChatFormatting.AQUA).equals(p.style().getColor())));
	}

	@Test
	@DisplayName("Toggling compact formatting options bumps ChatWindowManager.layoutConfigVersion once")
	void togglingFormattingOptionsInvalidatesLineCaches() {
		ChatWindowManager manager = new ChatWindowManager();
		long v0 = manager.getLayoutConfigVersion();

		manager.setHideChannelPrefix(true);
		long v1 = manager.getLayoutConfigVersion();
		assertTrue(v1 > v0);
		manager.setHideChannelPrefix(true);
		assertEquals(v1, manager.getLayoutConfigVersion());

		manager.setHidePlayerRanks(true);
		long v2 = manager.getLayoutConfigVersion();
		assertTrue(v2 > v1);

		manager.setHideGuildRanks(true);
		long v3 = manager.getLayoutConfigVersion();
		assertTrue(v3 > v2);
	}

	private static List<StyledPart> collectStyledParts(Component component) {
		List<StyledPart> parts = new ArrayList<>();
		component.visit((style, text) -> {
			parts.add(new StyledPart(text, style));
			return Optional.empty();
		}, Style.EMPTY);
		return parts;
	}

	private record StyledPart(String text, Style style) {
	}
}
