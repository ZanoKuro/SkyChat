package dev.zanokuro.skychat;

import com.google.gson.JsonElement;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import dev.zanokuro.skychat.config.ChatHistoryStorage;
import dev.zanokuro.skychat.config.FilterConfigStorage;
import dev.zanokuro.skychat.config.SkyChatConfig;
import dev.zanokuro.skychat.config.SkyChatConfigScreen;
import dev.zanokuro.skychat.emoji.LocalReactionProvider;
import dev.zanokuro.skychat.emoji.ReactionSyncProvider;
import dev.zanokuro.skychat.filter.CustomFilterEngine;
import dev.zanokuro.skychat.filter.FilterManagerScreen;
import dev.zanokuro.skychat.filter.MessageFilterPipeline;
import dev.zanokuro.skychat.hud.ChatWindow;
import dev.zanokuro.skychat.hud.ChatWindowManager;
import dev.zanokuro.skychat.hud.HudEditScreen;
import dev.zanokuro.skychat.hud.MultiChatHudRenderer;
import dev.zanokuro.skychat.model.ChatMessage;
import dev.zanokuro.skychat.parser.HypixelChatParser;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Main client entrypoint for SkyChat, a client-side Hypixel SkyBlock messenger mod.
 */
public final class SkyChatClient implements ClientModInitializer {
	public static final String MOD_ID = "skychat";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private static final Identifier HUD_ELEMENT_ID = Identifier.fromNamespaceAndPath(MOD_ID, "multi_chat_hud");
	private static final KeyMapping.Category SKYCHAT_KEY_CATEGORY = KeyMapping.Category.register(
			Identifier.fromNamespaceAndPath(MOD_ID, "skychat")
	);

	private static HypixelChatParser chatParser;
	private static CustomFilterEngine filterEngine;
	private static ChatWindowManager windowManager;
	private static ReactionSyncProvider reactionProvider;
	private static MessageFilterPipeline messagePipeline;
	private static MultiChatHudRenderer hudRenderer;
	private static SkyChatConfig config;
	private static ChatHistoryStorage historyStorage;
	private static Path configPath;
	private static Path filterConfigPath;
	private static KeyMapping hudEditorKey;
	private static KeyMapping toggleHudKey;
	private static Screen pendingScreen;

	@Override
	public void onInitializeClient() {
		Path configDir = FabricLoader.getInstance().getConfigDir();
		configPath = configDir.resolve(SkyChatConfig.FILE_NAME);
		filterConfigPath = configDir.resolve(FilterConfigStorage.FILE_NAME);
		Path historyDir = configDir.resolve("skychat").resolve("history");

		windowManager = new ChatWindowManager();
		config = SkyChatConfig.load(configPath, windowManager);
		config.applyTo(windowManager);

		chatParser = new HypixelChatParser(Clock.systemDefaultZone(), config.getTimestampFormat());
		filterEngine = new CustomFilterEngine(SkyChatClient::getCurrentPlayerName);
		filterEngine.setRules(FilterConfigStorage.load(filterConfigPath));

		messagePipeline = new MessageFilterPipeline(
				chatParser,
				filterEngine,
				windowManager,
				SkyChatClient::playFilterPingSound
		);
		reactionProvider = new LocalReactionProvider();
		hudRenderer = new MultiChatHudRenderer(windowManager, reactionProvider);

		// Dedicated background I/O history storage (never blocks main/render thread)
		historyStorage = new ChatHistoryStorage(
				historyDir,
				Clock.systemDefaultZone(),
				SkyChatClient::resolveSerializationOps,
				ChatHistoryStorage.DEFAULT_DEBOUNCE_MILLIS
		);

		windowManager.setOnWindowChanged(window -> {
			if (windowManager.isPersistChatHistory() && historyStorage != null) {
				historyStorage.scheduleSave(
						window.getId(),
						window.getMessages(),
						windowManager.getMaxSavedMessagesPerWindow(),
						windowManager.getHistoryRetentionDays()
				);
			}
		});

		// Asynchronously preload saved chat history on startup
		if (windowManager.isPersistChatHistory()) {
			List<String> initialWindowIds = windowManager.getWindows().stream()
					.map(ChatWindow::getId)
					.toList();
			historyStorage.loadAllAsync(
					initialWindowIds,
					windowManager.getMaxSavedMessagesPerWindow(),
					windowManager.getHistoryRetentionDays(),
					windowManager.getTimestampFormat()
			).thenAccept(loaded -> {
				if (loaded.isEmpty()) {
					return;
				}
				Minecraft client = Minecraft.getInstance();
				if (client != null) {
					client.execute(() -> applyLoadedHistory(loaded));
				} else {
					applyLoadedHistory(loaded);
				}
			});
		}

		// Register Right Shift keybind for HUD layout editor
		hudEditorKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.skychat.hud_editor",
				//? if >=26.3 {
				/*InputConstants.Type.KEYBOARD,
				*///?} else {
				InputConstants.Type.KEYSYM,
				//?}
				InputConstants.KEY_RSHIFT,
				SKYCHAT_KEY_CATEGORY
		));

		// Register Right Control keybind to toggle global SkyChat HUD visibility
		toggleHudKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.skychat.toggle_hud",
				//? if >=26.3 {
				/*InputConstants.Type.KEYBOARD,
				*///?} else {
				InputConstants.Type.KEYSYM,
				//?}
				InputConstants.KEY_RCONTROL,
				SKYCHAT_KEY_CATEGORY
		));

		// Respect VanillaChatMode.HIDE_ALL cleanly via Fabric API without Mixin @Overwrite
		HudElementRegistry.replaceElement(VanillaHudElements.CHAT, original -> (graphics, deltaTracker) -> {
			if (windowManager != null && windowManager.shouldHideVanillaChatBox()) {
				return;
			}
			original.extractRenderState(graphics, deltaTracker);
		});

		// Register multi-window chat HUD right after the vanilla chat layer
		HudElementRegistry.attachElementAfter(VanillaHudElements.CHAT, HUD_ELEMENT_ID, hudRenderer);

		// Optionally render SkyChat overlay on top of inventory/chest/AH/Bazaar container screens
		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
			if (screen instanceof AbstractContainerScreen<?>) {
				ScreenEvents.afterExtract(screen).register((s, graphics, mouseX, mouseY, tickDelta) -> {
					if (hudRenderer != null) {
						hudRenderer.renderForContainerScreen(graphics, s);
					}
				});
			}
		});

		// Poll keybinds and drain deferred screen openings cleanly after ChatScreen closes
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (pendingScreen != null && client.gui != null) {
				Screen toOpen = pendingScreen;
				pendingScreen = null;
				client.gui.setScreen(toOpen);
				return;
			}
			while (toggleHudKey.consumeClick()) {
				boolean nowEnabled = toggleGlobalHud();
				if (client.player != null) {
					client.player.sendOverlayMessage(
							Component.literal("SkyChat HUD: ")
									.withStyle(ChatFormatting.AQUA)
									.append(Component.literal(nowEnabled ? "ON" : "OFF")
											.withStyle(nowEnabled ? ChatFormatting.GREEN : ChatFormatting.RED))
					);
				}
			}
			while (hudEditorKey.consumeClick()) {
				if (client.gui != null && client.gui.screen() == null) {
					client.gui.setScreen(createHudEditScreen(null));
				}
			}
		});

		// Intercept incoming game chat messages (ignoring action bar overlays)
		ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) -> {
			if (overlay || message == null) {
				return true;
			}
			return handleIncomingMessage(message);
		});

		// Flush history and clear transient caches on server/world disconnect
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			pendingScreen = null;
			if (historyStorage != null && windowManager != null && windowManager.isPersistChatHistory()) {
				historyStorage.flushNow();
			}
			if (hudRenderer != null) {
				hudRenderer.invalidateAllCaches();
			}
		});

		// Flush and shut down background history I/O executor cleanly on client exit
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
			if (historyStorage != null) {
				historyStorage.shutdown();
			}
		});

		// Register client-only /skychat commands
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
				dispatcher.register(
						ClientCommands.literal("skychat")
								.executes(ctx -> openConfigScreen(null))
								.then(ClientCommands.literal("config")
										.executes(ctx -> openConfigScreen(null)))
								.then(ClientCommands.literal("hud")
										.executes(ctx -> openHudEditor(null)))
								.then(ClientCommands.literal("filters")
										.executes(ctx -> openFilterManager(null)))
								.then(ClientCommands.literal("toggle")
										.executes(ctx -> runToggleCommand(ctx.getSource())))
								.then(ClientCommands.literal("clearhistory")
										.executes(ctx -> runClearHistoryCommand(ctx.getSource(), null))
										.then(ClientCommands.argument("windowId", StringArgumentType.word())
												.suggests((ctx, builder) -> {
													if (windowManager != null) {
														for (ChatWindow w : windowManager.getWindows()) {
															builder.suggest(w.getId());
														}
													}
													return builder.buildFuture();
												})
												.executes(ctx -> runClearHistoryCommand(
														ctx.getSource(),
														StringArgumentType.getString(ctx, "windowId")
												))))
								.then(ClientCommands.literal("test")
										.executes(ctx -> runTestCommand(ctx.getSource())))
				)
		);

		LOGGER.info("Initialized SkyChat client mod ({}) with {} windows and {} filter rules",
				MOD_ID, windowManager.getWindows().size(), filterEngine.getRules().size());
	}

	private static void applyLoadedHistory(Map<String, List<ChatMessage>> loaded) {
		if (windowManager == null || loaded == null) {
			return;
		}
		int totalRestored = 0;
		for (Map.Entry<String, List<ChatMessage>> entry : loaded.entrySet()) {
			Optional<ChatWindow> window = windowManager.getWindow(entry.getKey());
			if (window.isPresent() && !entry.getValue().isEmpty()) {
				window.get().prependHistoricalMessages(entry.getValue());
				for (ChatMessage msg : entry.getValue()) {
					if (!msg.reactions().isEmpty() && reactionProvider != null) {
						reactionProvider.seedReactions(msg.messageId(), msg.reactions());
					}
				}
				totalRestored += entry.getValue().size();
			}
		}
		if (totalRestored > 0) {
			LOGGER.info("Restored {} saved chat messages across {} windows", totalRestored, loaded.size());
		}
	}

	private static DynamicOps<JsonElement> resolveSerializationOps() {
		Minecraft client = Minecraft.getInstance();
		if (client != null && client.level != null && client.level.registryAccess() != null) {
			return client.level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
		}
		return JsonOps.INSTANCE;
	}

	/**
	 * Clears in-memory and on-disk chat history for a single window (or all windows if {@code windowId} is null/blank).
	 *
	 * @return {@code true} if the target existed (or all windows were cleared)
	 */
	public static boolean clearChatHistory(String windowId) {
		if (windowManager == null) {
			return false;
		}
		if (windowId == null || windowId.isBlank()) {
			windowManager.clearAllMessages();
			if (reactionProvider != null) {
				reactionProvider.clear();
			}
			if (historyStorage != null) {
				historyStorage.clearAllAsync();
			}
			if (hudRenderer != null) {
				hudRenderer.invalidateAllCaches();
			}
			return true;
		}

		Optional<ChatWindow> target = windowManager.getWindow(windowId);
		if (target.isEmpty()) {
			return false;
		}
		target.get().clearMessages();
		if (historyStorage != null) {
			historyStorage.clearWindowAsync(target.get().getId());
		}
		if (hudRenderer != null) {
			hudRenderer.invalidateAllCaches();
		}
		return true;
	}

	private static int runClearHistoryCommand(FabricClientCommandSource source, String windowId) {
		if (windowId == null || windowId.isBlank()) {
			clearChatHistory(null);
			source.sendFeedback(
					Component.literal("[SkyChat] ")
							.withStyle(ChatFormatting.AQUA)
							.append(Component.literal("Cleared saved chat history for all windows.")
									.withStyle(ChatFormatting.GREEN))
			);
			return Command.SINGLE_SUCCESS;
		}

		if (clearChatHistory(windowId)) {
			source.sendFeedback(
					Component.literal("[SkyChat] ")
							.withStyle(ChatFormatting.AQUA)
							.append(Component.literal("Cleared saved chat history for window '" + windowId + "'.")
									.withStyle(ChatFormatting.GREEN))
			);
		} else {
			source.sendError(
					Component.literal("[SkyChat] Unknown window ID '" + windowId + "'.")
							.withStyle(ChatFormatting.RED)
			);
		}
		return Command.SINGLE_SUCCESS;
	}

	/**
	 * Parses, filters, and routes an incoming game message through SkyChat's pipeline.
	 *
	 * @return {@code true} if the message should still be displayed in vanilla chat,
	 *         {@code false} if SkyChat hid or routed and suppressed it from vanilla chat
	 */
	public static boolean handleIncomingMessage(Component message) {
		if (message == null || messagePipeline == null) {
			return true;
		}
		return messagePipeline.processIncoming(message);
	}

	/**
	 * Toggles global SkyChat HUD visibility and persists the updated state to {@code config/skychat.json}.
	 */
	public static boolean toggleGlobalHud() {
		boolean nowEnabled = windowManager.toggleHudEnabled();
		config.captureFrom(windowManager);
		SkyChatConfig.save(configPath, config);
		return nowEnabled;
	}

	private static int runToggleCommand(FabricClientCommandSource source) {
		boolean nowEnabled = toggleGlobalHud();
		source.sendFeedback(
				Component.literal("[SkyChat] ")
						.withStyle(ChatFormatting.AQUA)
						.append(Component.literal("HUD overlay is now ")
								.withStyle(ChatFormatting.GRAY))
						.append(Component.literal(nowEnabled ? "ENABLED" : "DISABLED")
								.withStyle(nowEnabled ? ChatFormatting.GREEN : ChatFormatting.RED))
		);
		return Command.SINGLE_SUCCESS;
	}

	/**
	 * Schedules a screen to open on the next client tick (safe when invoked from chat commands).
	 */
	public static void openScreenNextTick(Screen screen) {
		pendingScreen = screen;
	}

	public static int openConfigScreen(Screen parent) {
		openScreenNextTick(createConfigScreen(parent));
		return Command.SINGLE_SUCCESS;
	}

	public static SkyChatConfigScreen createConfigScreen(Screen parent) {
		return new SkyChatConfigScreen(parent, config, configPath, windowManager, chatParser);
	}

	public static int openHudEditor(Screen parent) {
		openScreenNextTick(createHudEditScreen(parent));
		return Command.SINGLE_SUCCESS;
	}

	public static HudEditScreen createHudEditScreen(Screen parent) {
		return new HudEditScreen(parent, windowManager, hudRenderer, chatParser, config, configPath);
	}

	public static int openFilterManager(Screen parent) {
		openScreenNextTick(new FilterManagerScreen(parent, filterEngine, windowManager, filterConfigPath));
		return Command.SINGLE_SUCCESS;
	}

	private static void playFilterPingSound() {
		Minecraft client = Minecraft.getInstance();
		if (client != null && client.getSoundManager() != null) {
			client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1.35f));
		}
	}

	private static String getCurrentPlayerName() {
		Minecraft client = Minecraft.getInstance();
		if (client != null && client.getUser() != null) {
			return client.getUser().getName();
		}
		return "";
	}

	private static int runTestCommand(FabricClientCommandSource source) {
		List<Component> mockMessages = createMockSkyBlockMessages();
		int routedOrHiddenCount = 0;

		for (Component mock : mockMessages) {
			boolean allowVanilla = handleIncomingMessage(mock);
			if (!allowVanilla) {
				routedOrHiddenCount++;
			} else {
				source.sendFeedback(mock);
			}
		}

		String stateSummary = "HUD=" + (windowManager.isHudEnabled() ? "ON" : "OFF")
				+ ", Overlay=" + windowManager.getOverlayDisplayMode().displayName()
				+ ", Vanilla=" + windowManager.getVanillaChatMode().displayName()
				+ ", Font=" + Math.round(windowManager.getFontScale() * 100.0f) + "%"
				+ ", Spacing=" + windowManager.getLineSpacing() + "px"
				+ ", Timestamps=" + windowManager.getTimestampMode().displayName();
		source.sendFeedback(
				Component.literal("[SkyChat] ")
						.withStyle(ChatFormatting.AQUA)
						.append(Component.literal("Injected " + mockMessages.size()
								+ " mock Hypixel messages (" + routedOrHiddenCount + " handled by HUD/filters; "
								+ stateSummary + ").")
								.withStyle(ChatFormatting.GRAY))
		);
		return Command.SINGLE_SUCCESS;
	}

	private static List<Component> createMockSkyBlockMessages() {
		Component guildMsg = Component.literal("Guild > ")
				.withStyle(ChatFormatting.DARK_GREEN)
				.append(Component.literal("[MVP++] ZanoKuro")
						.withStyle(Style.EMPTY
								.withColor(ChatFormatting.GOLD)
								.withClickEvent(new ClickEvent.RunCommand("/pv ZanoKuro"))
								.withHoverEvent(new HoverEvent.ShowText(
										Component.literal("Click to inspect SkyBlock profile")))))
				.append(Component.literal(" [GM]").withStyle(ChatFormatting.DARK_GREEN))
				.append(Component.literal(": Anyone up for Master Mode Floor 7?").withStyle(ChatFormatting.WHITE));

		Component officerMsg = Component.literal("Officer > ")
				.withStyle(ChatFormatting.DARK_AQUA)
				.append(Component.literal("[MVP+] LeadMod [Officer]").withStyle(ChatFormatting.AQUA))
				.append(Component.literal(": Guild event starts in 10 minutes!").withStyle(ChatFormatting.WHITE));

		Component partyMsg = Component.literal("Party > ")
				.withStyle(ChatFormatting.BLUE)
				.append(Component.literal("[VIP+] DungeonMage").withStyle(ChatFormatting.GREEN))
				.append(Component.literal(": Ready! Warping into The Catacombs now.").withStyle(ChatFormatting.WHITE));

		Component coopMsg = Component.literal("Co-op > ")
				.withStyle(ChatFormatting.AQUA)
				.append(Component.literal("[MVP] IslandMate").withStyle(ChatFormatting.AQUA))
				.append(Component.literal(": Collected slime minions and deposited 12m!").withStyle(ChatFormatting.WHITE));

		Component dmIncoming = Component.literal("From ")
				.withStyle(ChatFormatting.LIGHT_PURPLE)
				.append(Component.literal("[YOUTUBE] SkyTrader").withStyle(ChatFormatting.RED))
				.append(Component.literal(": Buying your Hyperion for 1.8b?").withStyle(ChatFormatting.GRAY));

		Component dmOutgoing = Component.literal("To ")
				.withStyle(ChatFormatting.LIGHT_PURPLE)
				.append(Component.literal("[YOUTUBE] SkyTrader").withStyle(ChatFormatting.RED))
				.append(Component.literal(": Deal! Meet me in Hub 1.").withStyle(ChatFormatting.GRAY));

		Component rareDrop = Component.literal("CRAZY RARE DROP! ")
				.withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD)
				.append(Component.literal("(Necron's Handle) ").withStyle(ChatFormatting.GOLD))
				.append(Component.literal("(+245% ✯ Magic Find!)").withStyle(ChatFormatting.AQUA));

		return List.of(guildMsg, officerMsg, partyMsg, coopMsg, dmIncoming, dmOutgoing, rareDrop);
	}

	public static HypixelChatParser getChatParser() {
		return chatParser;
	}

	public static CustomFilterEngine getFilterEngine() {
		return filterEngine;
	}

	public static ChatWindowManager getWindowManager() {
		return windowManager;
	}

	public static MultiChatHudRenderer getHudRenderer() {
		return hudRenderer;
	}

	public static ReactionSyncProvider getReactionProvider() {
		return reactionProvider;
	}

	public static SkyChatConfig getConfig() {
		return config;
	}

	public static ChatHistoryStorage getHistoryStorage() {
		return historyStorage;
	}

	public static Path getConfigPath() {
		return configPath;
	}

	public static Path getFilterConfigPath() {
		return filterConfigPath;
	}
}
