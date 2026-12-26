package dev.zanokuro.skychat.parser;

import dev.zanokuro.skychat.model.ChatChannel;
import dev.zanokuro.skychat.model.ChatMessage;
import dev.zanokuro.skychat.model.TimestampFormat;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class HypixelChatParserTest {

	private static final Clock FIXED_CLOCK = Clock.fixed(
			Instant.parse("2026-12-26T15:42:09Z"),
			ZoneOffset.UTC
	);

	private HypixelChatParser parser;

	@BeforeEach
	void setUp() {
		parser = new HypixelChatParser(FIXED_CLOCK, TimestampFormat.SHORT);
	}

	// --- Guild Channel ---

	@Test
	@DisplayName("1. Classifies unranked Guild message")
	void classifiesUnrankedGuildMessage() {
		ChatMessage result = parser.parse(Component.literal("Guild > Steve: anyone doing f7?"));
		assertEquals(ChatChannel.GUILD, result.channel());
	}

	@Test
	@DisplayName("2. Classifies VIP Guild message with [GM] guild rank")
	void classifiesVipGuildMessageWithGmRank() {
		ChatMessage result = parser.parse(Component.literal("Guild > [VIP] Alex [GM]: welcome everyone!"));
		assertEquals(ChatChannel.GUILD, result.channel());
	}

	@Test
	@DisplayName("3. Classifies MVP++ Guild message with [Officer] rank and Unicode")
	void classifiesMvpPlusPlusGuildWithOfficerAndUnicode() {
		ChatMessage result = parser.parse(
				Component.literal("Guild > [MVP++] ZanoKuro [★Officer]: gg 🔥 ⚔ Hyperion dropped!")
		);
		assertEquals(ChatChannel.GUILD, result.channel());
	}

	@Test
	@DisplayName("4. Classifies Guild join notification")
	void classifiesGuildJoinNotification() {
		ChatMessage result = parser.parse(Component.literal("Guild > Notch joined."));
		assertEquals(ChatChannel.GUILD, result.channel());
	}

	@Test
	@DisplayName("5. Classifies Guild message with legacy § formatting codes")
	void classifiesLegacyFormattedGuildMessage() {
		ChatMessage result = parser.parse(
				Component.literal("§2Guild > §6[MVP++] §bPlayerOne §2[GM]§f: §aReady for Kuudra!")
		);
		assertEquals(ChatChannel.GUILD, result.channel());
		assertEquals("Guild > [MVP++] PlayerOne [GM]: Ready for Kuudra!", result.plainText());
	}

	// --- Officer Channel ---

	@Test
	@DisplayName("6. Classifies Officer chat with [MVP+] and [Officer] rank")
	void classifiesOfficerMessageWithMvpPlus() {
		ChatMessage result = parser.parse(Component.literal("Officer > [MVP+] LeadMod [Officer]: review apps"));
		assertEquals(ChatChannel.OFFICER, result.channel());
	}

	@Test
	@DisplayName("7. Classifies Officer chat with [ADMIN] prefix")
	void classifiesOfficerMessageWithAdminPrefix() {
		ChatMessage result = parser.parse(Component.literal("Officer > [ADMIN] Minikloon [GM]: patch live"));
		assertEquals(ChatChannel.OFFICER, result.channel());
	}

	// --- Party Channel ---

	@Test
	@DisplayName("8. Classifies Party chat with [VIP+] prefix")
	void classifiesPartyMessageWithVipPlus() {
		ChatMessage result = parser.parse(Component.literal("Party > [VIP+] DungeonMage: warp us in"));
		assertEquals(ChatChannel.PARTY, result.channel());
	}

	@Test
	@DisplayName("9. Classifies Party chat with [YOUTUBE] prefix")
	void classifiesPartyMessageWithYoutubePrefix() {
		ChatMessage result = parser.parse(Component.literal("Party > [YOUTUBE] Refraction: recording intro!"));
		assertEquals(ChatChannel.PARTY, result.channel());
	}

	@Test
	@DisplayName("10. Classifies unranked Party chat with Unicode symbols")
	void classifiesUnrankedPartyWithUnicode() {
		ChatMessage result = parser.parse(Component.literal("Party > Archer_99: S+ run ✅ ★ 305 score"));
		assertEquals(ChatChannel.PARTY, result.channel());
	}

	// --- Co-op Channel ---

	@Test
	@DisplayName("11. Classifies Co-op chat with [MVP] prefix")
	void classifiesCoopMessageWithMvpPrefix() {
		ChatMessage result = parser.parse(Component.literal("Co-op > [MVP] FarmerJoe: collected slime minions"));
		assertEquals(ChatChannel.COOP, result.channel());
	}

	@Test
	@DisplayName("12. Classifies unranked Co-op chat")
	void classifiesUnrankedCoopMessage() {
		ChatMessage result = parser.parse(Component.literal("Co-op > CoopBuddy: put 10m in the bank"));
		assertEquals(ChatChannel.COOP, result.channel());
	}

	// --- DM Channel ---

	@Test
	@DisplayName("13. Classifies incoming DM from unranked player")
	void classifiesIncomingUnrankedDm() {
		ChatMessage result = parser.parse(Component.literal("From Steve: buying giant sword?"));
		assertEquals(ChatChannel.DM, result.channel());
	}

	@Test
	@DisplayName("14. Classifies outgoing DM to [MVP++] player")
	void classifiesOutgoingMvpPlusPlusDm() {
		ChatMessage result = parser.parse(Component.literal("To [MVP++] ZanoKuro: party me in hub 1"));
		assertEquals(ChatChannel.DM, result.channel());
	}

	@Test
	@DisplayName("15. Classifies incoming DM from [YOUTUBE] player")
	void classifiesIncomingYoutubeDm() {
		ChatMessage result = parser.parse(Component.literal("From [YOUTUBE] TimeDeo: nice island!"));
		assertEquals(ChatChannel.DM, result.channel());
	}

	@Test
	@DisplayName("16. Classifies outgoing DM to [ADMIN] player")
	void classifiesOutgoingAdminDm() {
		ChatMessage result = parser.parse(Component.literal("To [ADMIN] Jayavarmen: thanks for the fix!"));
		assertEquals(ChatChannel.DM, result.channel());
	}

	// --- SkyBlock System Channel ---

	@Test
	@DisplayName("17. Classifies [Bazaar] system announcement")
	void classifiesBazaarSystemMessage() {
		ChatMessage result = parser.parse(
				Component.literal("[Bazaar] Bought 64x Enchanted Diamond for 82,400 coins!")
		);
		assertEquals(ChatChannel.SKYBLOCK_SYSTEM, result.channel());
	}

	@Test
	@DisplayName("18. Classifies [Auction] system announcement")
	void classifiesAuctionSystemMessage() {
		ChatMessage result = parser.parse(
				Component.literal("[Auction] Buyer123 bought Hyperion for 1,850,000,000 coins CLICK")
		);
		assertEquals(ChatChannel.SKYBLOCK_SYSTEM, result.channel());
	}

	@Test
	@DisplayName("19. Classifies Bank deposit and withdrawal announcements")
	void classifiesBankSystemMessages() {
		assertEquals(
				ChatChannel.SKYBLOCK_SYSTEM,
				parser.classify("You deposited 5,000,000 coins! There's now 25,000,000 coins in the account!")
		);
		assertEquals(
				ChatChannel.SKYBLOCK_SYSTEM,
				parser.classify("You withdrew 1,000,000 coins! There's now 24,000,000 coins in the account!")
		);
	}

	@Test
	@DisplayName("20. Classifies Dungeon boss and death system announcements")
	void classifiesDungeonSystemMessages() {
		assertEquals(
				ChatChannel.SKYBLOCK_SYSTEM,
				parser.classify("[BOSS] Necron: Finally, I heard so much about you.")
		);
		assertEquals(
				ChatChannel.SKYBLOCK_SYSTEM,
				parser.classify("☠ HealerOne died and became a ghost.")
		);
		assertEquals(
				ChatChannel.SKYBLOCK_SYSTEM,
				parser.classify("A Wither Key was picked up!")
		);
	}

	@Test
	@DisplayName("21. Classifies Slayer and Rare Drop system announcements")
	void classifiesSlayerAndRareDropMessages() {
		assertEquals(ChatChannel.SKYBLOCK_SYSTEM, parser.classify("SLAYER QUEST COMPLETE!"));
		assertEquals(ChatChannel.SKYBLOCK_SYSTEM, parser.classify("NICE! SLAYER BOSS SLAIN!"));
		assertEquals(
				ChatChannel.SKYBLOCK_SYSTEM,
				parser.classify("CRAZY RARE DROP! (Warden Heart) (+245% ✯ Magic Find!)")
		);
		assertEquals(
				ChatChannel.SKYBLOCK_SYSTEM,
				parser.classify("PRAY RNGESUS DROP! (Overflux Capacitor)")
		);
	}

	// --- Public Channel & Spoofing Resistance ---

	@Test
	@DisplayName("22. Classifies standard public chat across all ranks")
	void classifiesStandardPublicChatRanks() {
		assertEquals(ChatChannel.PUBLIC, parser.classify("UnrankedPlayer: hello hub"));
		assertEquals(ChatChannel.PUBLIC, parser.classify("[VIP] VipPlayer: selling recombs"));
		assertEquals(ChatChannel.PUBLIC, parser.classify("[VIP+] VipPlusPlayer: hi"));
		assertEquals(ChatChannel.PUBLIC, parser.classify("[MVP] MvpPlayer: anyone got splashes?"));
		assertEquals(ChatChannel.PUBLIC, parser.classify("[MVP+] MvpPlusPlayer: gg"));
		assertEquals(ChatChannel.PUBLIC, parser.classify("[MVP++] MvpPlusPlusPlayer: visit my island"));
		assertEquals(ChatChannel.PUBLIC, parser.classify("[YOUTUBE] Creator: stream live"));
		assertEquals(ChatChannel.PUBLIC, parser.classify("[ADMIN] StaffMember: hello everyone"));
		assertEquals(ChatChannel.PUBLIC, parser.classify("[285] [MVP++] SkyBlockVet: lf m7 party"));
	}

	@Test
	@DisplayName("23. Spoofed Guild prefix inside public chat classifies as PUBLIC")
	void spoofedGuildPrefixInPublicChatIsPublic() {
		ChatMessage result = parser.parse(Component.literal("[MVP+] Player: Guild > fake"));
		assertEquals(ChatChannel.PUBLIC, result.channel());
	}

	@Test
	@DisplayName("24. Spoofed Officer, Party, Co-op, DM, and System prefixes in public chat classify as PUBLIC")
	void spoofedOtherPrefixesInPublicChatArePublic() {
		assertEquals(ChatChannel.PUBLIC, parser.classify("[MVP++] Player: Officer > fake officer msg"));
		assertEquals(ChatChannel.PUBLIC, parser.classify("[VIP+] Player: Party > fake party msg"));
		assertEquals(ChatChannel.PUBLIC, parser.classify("Player: Co-op > fake coop msg"));
		assertEquals(ChatChannel.PUBLIC, parser.classify("[YOUTUBE] Player: From [ADMIN] Simuk: fake dm"));
		assertEquals(ChatChannel.PUBLIC, parser.classify("[210] [MVP+] Player: [Bazaar] Bought 1x Fake"));
		assertEquals(ChatChannel.PUBLIC, parser.classify("[VIP] Player: SLAYER QUEST COMPLETE!"));
	}

	@Test
	@DisplayName("25. Non-DM sentences starting with 'From ' or 'To ' classify as PUBLIC")
	void nonDmSentencesStartingWithFromOrToArePublic() {
		assertEquals(ChatChannel.PUBLIC, parser.classify("From the ashes of the Dragon, a new threat rises."));
		assertEquals(ChatChannel.PUBLIC, parser.classify("To enter the Catacombs, speak to Mort."));
	}

	// --- Timestamps & Style / ClickEvent / HoverEvent Preservation ---

	@Test
	@DisplayName("26. Prepends [HH:mm] DARK_GRAY timestamp using parser clock")
	void prependsShortDarkGrayTimestamp() {
		ChatMessage result = parser.parse(Component.literal("Party > [MVP+] Alex: ready"));

		assertEquals(LocalTime.of(15, 42, 9), result.timestamp());
		assertEquals("[15:42] Party > [MVP+] Alex: ready", result.formattedText().getString());

		List<Component> siblings = result.formattedText().getSiblings();
		assertEquals(2, siblings.size());
		Component timestampComponent = siblings.get(0);
		assertEquals("[15:42] ", timestampComponent.getString());
		assertEquals(TextColor.fromLegacyFormat(ChatFormatting.DARK_GRAY), timestampComponent.getStyle().getColor());
	}

	@Test
	@DisplayName("27. Supports configurable HH:mm:ss timestamp format")
	void supportsLongTimestampFormat() {
		ChatMessage result = parser.parse(
				Component.literal("Guild > Steve: hi"),
				LocalTime.of(9, 5, 37),
				TimestampFormat.LONG
		);

		assertEquals(LocalTime.of(9, 5, 37), result.timestamp());
		assertEquals("[09:05:37] Guild > Steve: hi", result.formattedText().getString());
	}

	@Test
	@DisplayName("28. Preserves ClickEvent, HoverEvent, and nested Styles without color bleed")
	void preservesClickAndHoverEventsWithoutColorBleed() {
		ClickEvent clickEvent = new ClickEvent.RunCommand("/pv ZanoKuro");
		HoverEvent hoverEvent = new HoverEvent.ShowText(Component.literal("Click to view SkyBlock profile"));
		ClickEvent suggestEvent = new ClickEvent.SuggestCommand("/msg ZanoKuro ");

		MutableComponent interactiveName = Component.literal("[MVP++] ZanoKuro")
				.withStyle(Style.EMPTY
						.withColor(ChatFormatting.GOLD)
						.withBold(true)
						.withClickEvent(clickEvent)
						.withHoverEvent(hoverEvent));

		MutableComponent messageBody = Component.literal(": check my Hyperion!")
				.withStyle(Style.EMPTY.withClickEvent(suggestEvent));

		MutableComponent original = Component.literal("Guild > ")
				.withStyle(ChatFormatting.DARK_GREEN)
				.append(interactiveName)
				.append(messageBody);

		ChatMessage result = parser.parse(original);

		assertEquals(ChatChannel.GUILD, result.channel());
		assertEquals("[15:42] Guild > [MVP++] ZanoKuro: check my Hyperion!", result.formattedText().getString());

		// Root container must remain unstyled so DARK_GRAY does not bleed into original content
		assertNull(result.formattedText().getStyle().getColor());

		Component copiedOriginal = result.formattedText().getSiblings().get(1);
		assertEquals(TextColor.fromLegacyFormat(ChatFormatting.DARK_GREEN), copiedOriginal.getStyle().getColor());

		Component copiedName = copiedOriginal.getSiblings().get(0);
		assertEquals(clickEvent, copiedName.getStyle().getClickEvent());
		assertEquals(hoverEvent, copiedName.getStyle().getHoverEvent());
		assertEquals(TextColor.fromLegacyFormat(ChatFormatting.GOLD), copiedName.getStyle().getColor());

		Component copiedBody = copiedOriginal.getSiblings().get(1);
		assertEquals(suggestEvent, copiedBody.getStyle().getClickEvent());
		assertNull(copiedBody.getStyle().getColor());
	}

	// --- Null Safety, Edge Cases & Metadata ---

	@Test
	@DisplayName("29. Handles null and empty messages safely without throwing")
	void handlesNullAndEmptyMessagesSafely() {
		ChatMessage nullResult = parser.parse(null);
		assertNotNull(nullResult.messageId());
		assertEquals(ChatChannel.PUBLIC, nullResult.channel());
		assertEquals("", nullResult.plainText());
		assertEquals("[15:42] ", nullResult.formattedText().getString());

		ChatMessage emptyResult = parser.parse(Component.empty());
		assertEquals(ChatChannel.PUBLIC, emptyResult.channel());
		assertEquals("", emptyResult.plainText());

		assertEquals(ChatChannel.PUBLIC, parser.classify(null));
		assertEquals(ChatChannel.PUBLIC, parser.classify(""));
		assertEquals(ChatChannel.PUBLIC, parser.classify("   "));
		assertEquals(ChatChannel.PUBLIC, parser.classify("Guild > "));
		assertEquals(ChatChannel.PUBLIC, parser.classify("Party > "));
	}

	@Test
	@DisplayName("30. Assigns distinct UUIDs and empty reaction maps to each parsed message")
	void assignsUniqueUuidsAndEmptyReactions() {
		ChatMessage first = parser.parse(Component.literal("Guild > Steve: first"));
		ChatMessage second = parser.parse(Component.literal("Guild > Steve: first"));

		assertNotNull(first.messageId());
		assertNotNull(second.messageId());
		assertNotEquals(first.messageId(), second.messageId());
		assertEquals(0, first.reactions().size());
	}
}
