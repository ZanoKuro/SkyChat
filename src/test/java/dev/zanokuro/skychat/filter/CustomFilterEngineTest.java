package dev.zanokuro.skychat.filter;

import dev.zanokuro.skychat.config.FilterConfigStorage;
import dev.zanokuro.skychat.hud.ChatWindow;
import dev.zanokuro.skychat.hud.ChatWindowManager;
import dev.zanokuro.skychat.model.ChatChannel;
import dev.zanokuro.skychat.model.ChatMessage;
import dev.zanokuro.skychat.model.FilterRule;
import dev.zanokuro.skychat.model.TimestampFormat;
import dev.zanokuro.skychat.parser.HypixelChatParser;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CustomFilterEngineTest {

	private static final Clock FIXED_CLOCK = Clock.fixed(
			Instant.parse("2026-12-26T16:00:00Z"),
			ZoneOffset.UTC
	);

	private HypixelChatParser parser;
	private CustomFilterEngine engine;
	private ChatWindowManager windowManager;

	@BeforeEach
	void setUp() {
		parser = new HypixelChatParser(FIXED_CLOCK, TimestampFormat.SHORT);
		engine = new CustomFilterEngine(() -> "ZanoKuro");
		windowManager = new ChatWindowManager(FIXED_CLOCK, true);
	}

	@Test
	@DisplayName("Priority ordering: high-priority HIDE overrides lower-priority ROUTE_TO_WINDOW")
	void highPriorityHideOverridesLowerPriorityRoute() {
		FilterRule lowPriorityRoute = new FilterRule(
				"route-rule",
				"Route Spam",
				true,
				50,
				Set.of(ChatChannel.PUBLIC),
				MatchType.CONTAINS,
				"lowballing",
				false,
				FilterAction.ROUTE_TO_WINDOW,
				"custom_window",
				0,
				true
		);
		FilterRule highPriorityHide = new FilterRule(
				"hide-rule",
				"Hide Spam",
				true,
				10,
				Set.of(ChatChannel.PUBLIC),
				MatchType.CONTAINS,
				"lowballing",
				false,
				FilterAction.HIDE,
				"",
				0,
				false
		);

		// Intentionally pass out-of-order to verify engine sorts by priority ascending
		engine.setRules(List.of(lowPriorityRoute, highPriorityHide));

		ChatMessage msg = parser.parse(Component.literal("[MVP+] Spammer: lowballing 500m visit my island"));
		FilterResult result = engine.evaluate(msg);

		assertTrue(result.hidden());
		assertTrue(result.targetWindowIds().isEmpty());
		assertFalse(result.playSound());
		assertEquals(1, result.matchedRules().size());
		assertEquals("hide-rule", result.matchedRules().get(0).id());
	}

	@Test
	@DisplayName("Valid Regex matches while malformed Regex is flagged and skipped safely without crashing")
	void handlesValidAndMalformedRegexSafely() {
		FilterRule malformed = new FilterRule(
				"bad-regex",
				"Broken Regex",
				true,
				10,
				Set.of(),
				MatchType.REGEX,
				"[unclosed(group*",
				false,
				FilterAction.HIDE,
				"",
				0,
				false
		);
		FilterRule valid = new FilterRule(
				"good-regex",
				"Rare Drop Regex",
				true,
				20,
				Set.of(),
				MatchType.REGEX,
				"RARE DROP!|PRAY RNGESUS",
				false,
				FilterAction.COPY_TO_WINDOW,
				ChatWindowManager.DROPS_WINDOW_ID,
				0,
				true
		);

		engine.setRules(List.of(malformed, valid));

		assertNotNull(engine.getRuleError("bad-regex"));
		assertNull(engine.getRuleError("good-regex"));

		ChatMessage dropMsg = parser.parse(Component.literal("CRAZY RARE DROP! (Warden Heart)"));
		FilterResult result = engine.evaluate(dropMsg);

		assertFalse(result.hidden());
		assertEquals(Set.of(ChatWindowManager.DROPS_WINDOW_ID), result.targetWindowIds());
		assertTrue(result.playSound());
	}

	@Test
	@DisplayName("Enforces 256-character ReDoS pattern length limit safely")
	void enforcesMaxPatternLengthGuard() {
		String overlyLong = "a".repeat(FilterRule.MAX_PATTERN_LENGTH + 1);
		FilterRule longRule = new FilterRule(
				"too-long",
				"Long Rule",
				true,
				10,
				Set.of(),
				MatchType.REGEX,
				overlyLong,
				false,
				FilterAction.HIDE,
				"",
				0,
				false
		);

		engine.setRules(List.of(longRule));
		assertNotNull(engine.getRuleError("too-long"));

		ChatMessage msg = parser.parse(Component.literal("Steve: " + overlyLong));
		FilterResult result = engine.evaluate(msg);
		assertFalse(result.hidden());
	}

	@Test
	@DisplayName("Channel scoping: PUBLIC spam filter does not hide GUILD or PARTY messages")
	void channelScopingProtectsGuildAndParty() {
		FilterRule publicSpamFilter = new FilterRule(
				"pub-spam",
				"Hide Public Spam",
				true,
				10,
				Set.of(ChatChannel.PUBLIC),
				MatchType.REGEX,
				"lowballing|visit my ah|free coins",
				false,
				FilterAction.HIDE,
				"",
				0,
				false
		);
		engine.setRules(List.of(publicSpamFilter));

		ChatMessage publicSpam = parser.parse(Component.literal("[VIP] Spammer: lowballing 2b purse!"));
		ChatMessage guildMsg = parser.parse(Component.literal("Guild > [MVP+] Friend: is lowballing worth it?"));
		ChatMessage partyMsg = parser.parse(Component.literal("Party > [MVP++] Leader: someone is lowballing in hub 1"));

		assertTrue(engine.evaluate(publicSpam).hidden());
		assertFalse(engine.evaluate(guildMsg).hidden());
		assertFalse(engine.evaluate(partyMsg).hidden());
	}

	@Test
	@DisplayName("Supports STARTS_WITH and case-sensitive vs case-insensitive matching")
	void supportsStartsWithAndCaseSensitivity() {
		FilterRule startsWithCaseSensitive = new FilterRule(
				"sw-rule",
				"Exact Prefix",
				true,
				10,
				Set.of(),
				MatchType.STARTS_WITH,
				"[Auction]",
				true,
				FilterAction.HIGHLIGHT,
				"",
				0x5522C55E,
				false
		);
		engine.setRules(List.of(startsWithCaseSensitive));

		ChatMessage matching = parser.parse(Component.literal("[Auction] Player bought Hyperion"));
		ChatMessage wrongCase = parser.parse(Component.literal("[auction] Player bought Hyperion"));
		ChatMessage notAtStart = parser.parse(Component.literal("Steve: check [Auction] now"));

		assertEquals(0x5522C55E, engine.evaluate(matching).highlightColor());
		assertNull(engine.evaluate(wrongCase).highlightColor());
		assertNull(engine.evaluate(notAtStart).highlightColor());
	}

	@Test
	@DisplayName("Built-in SkyBlock presets are disabled by default and function accurately when enabled")
	void defaultPresetsWorkWhenEnabled() {
		List<FilterRule> presets = FilterConfigStorage.createDefaultPresets();
		assertEquals(3, presets.size());
		for (FilterRule preset : presets) {
			assertFalse(preset.enabled(), () -> "Preset should be disabled by default: " + preset.name());
		}

		// Enable all 3 presets
		List<FilterRule> enabledPresets = presets.stream().map(r -> r.withEnabled(true)).toList();
		engine.setRules(enabledPresets);

		// 1. Lowballing spam hidden in PUBLIC only
		assertTrue(engine.evaluate(parser.parse(Component.literal("[VIP] Bot: VISIT MY AH cheap!"))).hidden());
		assertFalse(engine.evaluate(parser.parse(Component.literal("Guild > Alex: visit my ah"))).hidden());

		// 2. RNG Drops copied to drops_window with ping sound
		FilterResult dropRes = engine.evaluate(
				parser.parse(Component.literal("CRAZY RARE DROP! (Necron's Handle)"))
		);
		assertFalse(dropRes.hidden());
		assertFalse(dropRes.suppressDefaultRouting());
		assertEquals(Set.of(ChatWindowManager.DROPS_WINDOW_ID), dropRes.targetWindowIds());
		assertTrue(dropRes.playSound());

		// 3. Mention Alert highlights + pings when message contains player's IGN ("ZanoKuro")
		FilterResult mentionRes = engine.evaluate(
				parser.parse(Component.literal("Guild > [MVP+] Friend: hey zanokuro ready for f7?"))
		);
		assertFalse(mentionRes.hidden());
		assertNotNull(mentionRes.highlightColor());
		assertTrue(mentionRes.playSound());
	}

	@Test
	@DisplayName("MessageFilterPipeline wires HIDE, ROUTE_TO_WINDOW, COPY_TO_WINDOW, HIGHLIGHT, and ping sound")
	void messageFilterPipelineEndToEnd() {
		AtomicInteger pingCount = new AtomicInteger();
		MessageFilterPipeline pipeline = new MessageFilterPipeline(
				parser,
				engine,
				windowManager,
				pingCount::incrementAndGet
		);

		FilterRule routeDungeon = new FilterRule(
				"route-boss",
				"Route Boss",
				true,
				10,
				Set.of(ChatChannel.SKYBLOCK_SYSTEM),
				MatchType.STARTS_WITH,
				"[BOSS]",
				true,
				FilterAction.ROUTE_TO_WINDOW,
				"boss_window",
				0,
				false
		);
		FilterRule copyDrops = new FilterRule(
				"copy-drops",
				"Copy Drops",
				true,
				20,
				Set.of(),
				MatchType.CONTAINS,
				"RARE DROP!",
				false,
				FilterAction.COPY_TO_WINDOW,
				ChatWindowManager.DROPS_WINDOW_ID,
				0,
				true
		);
		FilterRule highlightMention = new FilterRule(
				"hl-mention",
				"Highlight Mention",
				true,
				30,
				Set.of(),
				MatchType.CONTAINS,
				"{player}",
				false,
				FilterAction.HIGHLIGHT,
				"",
				0x55F59E0B,
				true
		);
		engine.setRules(List.of(routeDungeon, copyDrops, highlightMention));

		// ROUTE_TO_WINDOW moves [BOSS] message into dedicated window and suppresses vanilla
		boolean allowBossVanilla = pipeline.processIncoming(Component.literal("[BOSS] Necron: Finally!"));
		assertFalse(allowBossVanilla);
		ChatWindow bossWindow = windowManager.getWindow("boss_window").orElseThrow();
		assertEquals(1, bossWindow.getMessageCount());

		// COPY_TO_WINDOW copies rare drop into Drops window + plays ping sound
		pipeline.processIncoming(Component.literal("CRAZY RARE DROP! (Necron's Handle)"));
		ChatWindow dropsWindow = windowManager.getWindow(ChatWindowManager.DROPS_WINDOW_ID).orElseThrow();
		assertEquals("Drops", dropsWindow.getTitle());
		assertEquals(1, dropsWindow.getMessageCount());
		assertEquals(1, pingCount.get());

		// HIGHLIGHT attaches highlightColor and plays ping sound for Guild mention
		pipeline.processIncoming(Component.literal("Guild > [MVP+] Friend: ZanoKuro warp!"));
		ChatWindow guildWindow = windowManager.getWindow(ChatWindowManager.GUILD_WINDOW_ID).orElseThrow();
		assertEquals(1, guildWindow.getMessageCount());
		assertEquals(0x55F59E0B, guildWindow.getMessages().get(0).highlightColor());
		assertEquals(2, pingCount.get());
	}

	@Test
	@DisplayName("Persists and reloads rules cleanly via config/skychat_filters.json")
	void persistsAndReloadsFilterConfig(@TempDir Path tempDir) throws IOException {
		Path configFile = tempDir.resolve(FilterConfigStorage.FILE_NAME);

		// First load auto-creates default presets
		List<FilterRule> initial = FilterConfigStorage.load(configFile);
		assertTrue(Files.exists(configFile));
		assertEquals(3, initial.size());

		// Modify and save
		FilterRule modified = initial.get(0).withEnabled(true);
		FilterConfigStorage.save(configFile, List.of(modified));

		List<FilterRule> reloaded = FilterConfigStorage.load(configFile);
		assertEquals(1, reloaded.size());
		assertEquals(modified.id(), reloaded.get(0).id());
		assertTrue(reloaded.get(0).enabled());
		assertEquals(Set.of(ChatChannel.PUBLIC), reloaded.get(0).sourceChannels());

		// Corrupt JSON falls back safely to defaults without throwing
		Files.writeString(configFile, "{ not valid json !!!");
		List<FilterRule> fallback = FilterConfigStorage.load(configFile);
		assertEquals(3, fallback.size());
	}

	@Test
	@DisplayName("Live Filter Tester reports MATCH, NO MATCH, and INVALID states accurately")
	void liveFilterTesterEvaluatesDraftRules() {
		FilterRule validDraft = new FilterRule(
				"draft-1",
				"Drops",
				false,
				10,
				Set.of(),
				MatchType.REGEX,
				"RARE DROP!",
				false,
				FilterAction.COPY_TO_WINDOW,
				ChatWindowManager.DROPS_WINDOW_ID,
				0,
				true
		);

		CustomFilterEngine.TestResult match = CustomFilterEngine.testDraftRule(
				validDraft, null, "CRAZY RARE DROP! (Scroll)", "ZanoKuro"
		);
		assertTrue(match.isValid());
		assertTrue(match.matched());

		CustomFilterEngine.TestResult noMatch = CustomFilterEngine.testDraftRule(
				validDraft, null, "Guild > Steve: hello", "ZanoKuro"
		);
		assertTrue(noMatch.isValid());
		assertFalse(noMatch.matched());

		FilterRule invalidDraft = new FilterRule(
				"draft-2",
				"Bad",
				true,
				10,
				Set.of(),
				MatchType.REGEX,
				"(unclosed",
				false,
				FilterAction.HIDE,
				"",
				0,
				false
		);
		CustomFilterEngine.TestResult invalid = CustomFilterEngine.testDraftRule(
				invalidDraft, null, "anything", "ZanoKuro"
		);
		assertFalse(invalid.isValid());
		assertFalse(invalid.matched());
		assertNotNull(invalid.errorMessage());
	}
}
