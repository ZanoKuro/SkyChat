package dev.zanokuro.skychat.hud;

import dev.zanokuro.skychat.model.ChatChannel;
import dev.zanokuro.skychat.model.ChatMessage;
import dev.zanokuro.skychat.model.OverlayDisplayMode;
import dev.zanokuro.skychat.model.TimestampFormat;
import dev.zanokuro.skychat.model.VanillaChatMode;
import dev.zanokuro.skychat.model.WindowBounds;
import dev.zanokuro.skychat.parser.HypixelChatParser;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatWindowManagerTest {

	private static final Instant BASE_INSTANT = Instant.parse("2026-12-26T15:00:00Z");
	private static final Clock FIXED_CLOCK = Clock.fixed(BASE_INSTANT, ZoneOffset.UTC);

	private HypixelChatParser parser;
	private ChatWindowManager manager;

	@BeforeEach
	void setUp() {
		parser = new HypixelChatParser(FIXED_CLOCK, TimestampFormat.SHORT);
		manager = new ChatWindowManager(FIXED_CLOCK, true);
	}

	@Test
	@DisplayName("Creates 3 default corner windows: Guild (top-right), Party & Co-op (top-left), DM (bottom-right)")
	void createsThreeDefaultCornerWindows() {
		assertEquals(3, manager.getWindows().size());

		ChatWindow guild = manager.getWindow(ChatWindowManager.GUILD_WINDOW_ID).orElseThrow();
		ChatWindow partyCoop = manager.getWindow(ChatWindowManager.PARTY_COOP_WINDOW_ID).orElseThrow();
		ChatWindow dm = manager.getWindow(ChatWindowManager.DM_WINDOW_ID).orElseThrow();

		assertEquals("Guild", guild.getTitle());
		assertTrue(guild.getBounds().xRatio() > 0.5f);
		assertTrue(guild.getBounds().yRatio() < 0.2f);
		assertEquals(Set.of(ChatChannel.GUILD, ChatChannel.OFFICER), guild.getSubscribedChannels());

		assertEquals("Party & Co-op", partyCoop.getTitle());
		assertTrue(partyCoop.getBounds().xRatio() < 0.2f);
		assertTrue(partyCoop.getBounds().yRatio() < 0.2f);
		assertEquals(Set.of(ChatChannel.PARTY, ChatChannel.COOP), partyCoop.getSubscribedChannels());

		assertEquals("DM", dm.getTitle());
		assertTrue(dm.getBounds().xRatio() > 0.5f);
		assertTrue(dm.getBounds().yRatio() > 0.5f);
		assertEquals(Set.of(ChatChannel.DM), dm.getSubscribedChannels());
	}

	@Test
	@DisplayName("Routes Guild, Officer, Party, Co-op, and DM messages to their respective windows")
	void routesChannelMessagesCorrectly() {
		assertTrue(manager.routeMessage(parser.parse(Component.literal("Guild > [MVP++] ZanoKuro: hello"))));
		assertTrue(manager.routeMessage(parser.parse(Component.literal("Officer > [MVP+] Mod: check apps"))));
		assertTrue(manager.routeMessage(parser.parse(Component.literal("Party > [VIP+] Mage: warp"))));
		assertTrue(manager.routeMessage(parser.parse(Component.literal("Co-op > Mate: minions done"))));
		assertTrue(manager.routeMessage(parser.parse(Component.literal("From [YOUTUBE] Trader: hi"))));

		assertEquals(2, manager.getWindow(ChatWindowManager.GUILD_WINDOW_ID).orElseThrow().getMessageCount());
		assertEquals(2, manager.getWindow(ChatWindowManager.PARTY_COOP_WINDOW_ID).orElseThrow().getMessageCount());
		assertEquals(1, manager.getWindow(ChatWindowManager.DM_WINDOW_ID).orElseThrow().getMessageCount());

		// Public and SkyBlock system messages are not captured by default corner windows
		assertFalse(manager.routeMessage(parser.parse(Component.literal("[MVP+] Player: hello hub"))));
		assertFalse(manager.routeMessage(parser.parse(Component.literal("CRAZY RARE DROP! (Necron's Handle)"))));
	}

	@Test
	@DisplayName("Optionally hides routed messages from vanilla ChatHud while keeping unrouted messages")
	void controlsVanillaChatSuppression() {
		manager.setHideRoutedFromVanilla(true);
		assertFalse(manager.shouldAllowVanilla(true));
		assertTrue(manager.shouldAllowVanilla(false));

		manager.setHideRoutedFromVanilla(false);
		assertTrue(manager.shouldAllowVanilla(true));
		assertTrue(manager.shouldAllowVanilla(false));
	}

	@Test
	@DisplayName("Enforces bounded ArrayDeque capacity and bumps contentVersion on updates")
	void enforcesBoundedMessageCapacity() {
		ChatWindow window = new ChatWindow(
				"bounded_test",
				"Test",
				0xFFFFFFFF,
				Set.of(ChatChannel.GUILD),
				new WindowBounds(0.1f, 0.1f, 0.3f, 0.3f),
				0.85f,
				10,
				3,
				true
		);

		long t0 = BASE_INSTANT.toEpochMilli();
		for (int i = 1; i <= 5; i++) {
			ChatMessage msg = parser.parse(Component.literal("Guild > Steve: msg " + i));
			window.addMessage(msg, t0 + i * 100L);
		}

		assertEquals(3, window.getMessageCount());
		assertEquals(5L, window.getContentVersion());
		assertEquals("Guild > Steve: msg 3", window.getMessages().get(0).plainText());
		assertEquals("Guild > Steve: msg 5", window.getMessages().get(2).plainText());
	}

	@Test
	@DisplayName("Computes smooth fade-out after fadeTimeoutSeconds and wakes immediately when chat opens")
	void computesSmoothFadeAndChatOpenWake() {
		ChatWindow window = manager.getWindow(ChatWindowManager.GUILD_WINDOW_ID).orElseThrow();
		long t0 = BASE_INSTANT.toEpochMilli();

		// Empty window is hidden during gameplay, visible when ChatScreen is open
		assertEquals(0.0f, window.computeFadeAlpha(t0, false));
		assertEquals(1.0f, window.computeFadeAlpha(t0, true));

		// Adding a message wakes window for fadeTimeoutSeconds (10s)
		window.addMessage(parser.parse(Component.literal("Guild > Steve: wake up")), t0);
		assertEquals(1.0f, window.computeFadeAlpha(t0 + 5_000L, false));
		assertEquals(1.0f, window.computeFadeAlpha(t0 + 10_000L, false));

		// Halfway through 1500ms fade duration
		float midFade = window.computeFadeAlpha(t0 + 10_750L, false);
		assertEquals(0.5f, midFade, 0.01f);

		// Fully faded out after timeout + fade duration
		assertEquals(0.0f, window.computeFadeAlpha(t0 + 12_000L, false));

		// Wakes immediately when opening ChatScreen
		assertEquals(1.0f, window.computeFadeAlpha(t0 + 60_000L, true));
	}

	@Test
	@DisplayName("Clamps WindowBounds ratios safely and scales cleanly across resolutions")
	void clampsWindowBoundsAndScalesPixels() {
		WindowBounds clamped = new WindowBounds(0.95f, -0.5f, 0.30f, 0.01f);
		assertEquals(0.30f, clamped.widthRatio(), 0.0001f);
		assertEquals(WindowBounds.MIN_HEIGHT_RATIO, clamped.heightRatio(), 0.0001f);
		assertEquals(0.70f, clamped.xRatio(), 0.0001f);
		assertEquals(0.0f, clamped.yRatio(), 0.0001f);

		WindowBounds topLeft = new WindowBounds(0.10f, 0.20f, 0.25f, 0.30f);
		assertEquals(100, topLeft.pixelX(1000));
		assertEquals(200, topLeft.pixelY(1000));
		assertEquals(250, topLeft.pixelWidth(1000));
		assertEquals(300, topLeft.pixelHeight(1000));
		assertTrue(topLeft.contains(150, 250, 1000, 1000));
		assertFalse(topLeft.contains(50, 250, 1000, 1000));
	}

	@Test
	@DisplayName("Supports Global HUD toggle and all 3 VanillaChatMode options (KEEP_ALL, HIDE_ROUTED_ONLY, HIDE_ALL)")
	void supportsGlobalToggleAndVanillaChatModes() {
		manager.setVanillaChatMode(VanillaChatMode.KEEP_ALL);
		assertTrue(manager.shouldAllowVanilla(true));
		assertTrue(manager.shouldAllowVanilla(false));
		assertFalse(manager.shouldHideVanillaChatBox());

		manager.setVanillaChatMode(VanillaChatMode.HIDE_ROUTED_ONLY);
		assertFalse(manager.shouldAllowVanilla(true));
		assertTrue(manager.shouldAllowVanilla(false));
		assertFalse(manager.shouldHideVanillaChatBox());

		manager.setVanillaChatMode(VanillaChatMode.HIDE_ALL);
		assertFalse(manager.shouldAllowVanilla(true));
		assertFalse(manager.shouldAllowVanilla(false));
		assertTrue(manager.shouldHideVanillaChatBox());

		// Global toggle OFF restores vanilla chat so messages are never lost
		assertFalse(manager.toggleHudEnabled());
		assertTrue(manager.shouldAllowVanilla(true));
		assertTrue(manager.shouldAllowVanilla(false));
		assertFalse(manager.shouldHideVanillaChatBox());
		assertTrue(manager.toggleHudEnabled());
	}

	@Test
	@DisplayName("Respects OverlayDisplayMode (AUTO_FADE, ALWAYS_VISIBLE, CHAT_OPEN_ONLY) and per-window overrides")
	void supportsOverlayDisplayModesAndOverrides() {
		ChatWindow window = manager.getWindow(ChatWindowManager.GUILD_WINDOW_ID).orElseThrow();
		long t0 = BASE_INSTANT.toEpochMilli();

		// ALWAYS_VISIBLE pins window even when empty and chat closed
		assertEquals(1.0f, window.computeFadeAlpha(t0, false, OverlayDisplayMode.ALWAYS_VISIBLE));

		// CHAT_OPEN_ONLY hides window during gameplay even right after a message arrives
		window.addMessage(parser.parse(Component.literal("Guild > Steve: ping")), t0);
		assertEquals(0.0f, window.computeFadeAlpha(t0, false, OverlayDisplayMode.CHAT_OPEN_ONLY));
		assertEquals(1.0f, window.computeFadeAlpha(t0, true, OverlayDisplayMode.CHAT_OPEN_ONLY));

		// Per-window override takes precedence over global mode
		window.setDisplayModeOverride(OverlayDisplayMode.ALWAYS_VISIBLE);
		assertEquals(1.0f, window.computeFadeAlpha(t0 + 60_000L, false, OverlayDisplayMode.CHAT_OPEN_ONLY));

		// Per-window visibility toggle OFF always hides the window regardless of mode
		window.setVisible(false);
		assertEquals(0.0f, window.computeFadeAlpha(t0, true, OverlayDisplayMode.ALWAYS_VISIBLE));
	}

	@Test
	@DisplayName("Changing fontScale, fontScaleOverride, lineSpacing, or compactOverlayMode invalidates line caches")
	void changingFontScaleLineSpacingOrCompactModeBumpsVersions() {
		long v0 = manager.getLayoutConfigVersion();

		manager.setFontScale(1.50f);
		long v1 = manager.getLayoutConfigVersion();
		assertTrue(v1 > v0);
		assertEquals(1.50f, manager.getFontScale(), 0.0001f);

		// Setting identical scale does not spuriously invalidate
		manager.setFontScale(1.50f);
		assertEquals(v1, manager.getLayoutConfigVersion());

		// Clamping bounds (0.50f - 2.00f)
		manager.setFontScale(5.0f);
		assertEquals(2.00f, manager.getFontScale(), 0.0001f);
		manager.setFontScale(0.1f);
		assertEquals(0.50f, manager.getFontScale(), 0.0001f);

		// Line spacing clamping (0 - 6) & cache invalidation
		long vBeforeSpacing = manager.getLayoutConfigVersion();
		manager.setLineSpacing(5);
		assertEquals(5, manager.getLineSpacing());
		assertTrue(manager.getLayoutConfigVersion() > vBeforeSpacing);
		manager.setLineSpacing(99);
		assertEquals(6, manager.getLineSpacing());
		manager.setLineSpacing(-3);
		assertEquals(0, manager.getLineSpacing());

		// Per-window fontScaleOverride inherits when null, overrides & bumps contentVersion when set
		ChatWindow party = manager.getWindow(ChatWindowManager.PARTY_COOP_WINDOW_ID).orElseThrow();
		manager.setFontScale(1.00f);
		assertEquals(1.00f, party.resolveFontScale(manager.getFontScale()), 0.0001f);

		long partyV0 = party.getContentVersion();
		party.setFontScaleOverride(0.60f);
		assertTrue(party.getContentVersion() > partyV0);
		assertEquals(0.60f, party.resolveFontScale(manager.getFontScale()), 0.0001f);

		long partyV1 = party.getContentVersion();
		party.setFontScaleOverride(null);
		assertTrue(party.getContentVersion() > partyV1);
		assertEquals(1.00f, party.resolveFontScale(manager.getFontScale()), 0.0001f);

		long vBeforeCompact = manager.getLayoutConfigVersion();
		manager.setCompactOverlayMode(true);
		assertTrue(manager.getLayoutConfigVersion() > vBeforeCompact);
	}

	@Test
	@DisplayName("Computes scaled wrap width and visible line capacity accurately at 0.6x, 1.0x, and 1.5x")
	void computesScaledWrapWidthAcrossScales() {
		assertEquals(500, MultiChatHudRenderer.computeScaledWrapWidth(300, 0.60f));
		assertEquals(300, MultiChatHudRenderer.computeScaledWrapWidth(300, 1.00f));
		assertEquals(200, MultiChatHudRenderer.computeScaledWrapWidth(300, 1.50f));
		assertEquals(150, MultiChatHudRenderer.computeScaledWrapWidth(300, 2.00f));

		// Visible line capacity grows at smaller scales and shrinks at larger scales
		int capSmall = MultiChatHudRenderer.computeVisibleLineCapacity(120, 11, 0.60f);
		int capNormal = MultiChatHudRenderer.computeVisibleLineCapacity(120, 11, 1.00f);
		int capLarge = MultiChatHudRenderer.computeVisibleLineCapacity(120, 11, 1.50f);
		assertTrue(capSmall > capNormal && capNormal > capLarge);
	}
}
