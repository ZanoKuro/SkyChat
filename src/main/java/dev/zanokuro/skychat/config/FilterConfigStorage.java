package dev.zanokuro.skychat.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import dev.zanokuro.skychat.SkyChatClient;
import dev.zanokuro.skychat.filter.FilterAction;
import dev.zanokuro.skychat.filter.MatchType;
import dev.zanokuro.skychat.hud.ChatWindowManager;
import dev.zanokuro.skychat.model.ChatChannel;
import dev.zanokuro.skychat.model.FilterRule;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Loads and persists {@link FilterRule} configurations to {@code config/skychat_filters.json}
 * and supplies the 3 built-in Hypixel SkyBlock presets (disabled by default).
 */
public final class FilterConfigStorage {

	public static final String FILE_NAME = "skychat_filters.json";

	public static final String PRESET_LOWBALLING_ID = "preset-hide-lowballing";
	public static final String PRESET_RNG_DROPS_ID = "preset-rng-drops";
	public static final String PRESET_MENTION_ALERT_ID = "preset-mention-alert";

	private static final Gson GSON = new GsonBuilder()
			.setPrettyPrinting()
			.disableHtmlEscaping()
			.create();

	private static final Type DTO_LIST_TYPE = new TypeToken<List<RuleDto>>() { }.getType();

	private FilterConfigStorage() {
	}

	/**
	 * Creates the 3 built-in Hypixel SkyBlock filter presets, all disabled by default:
	 * <ol>
	 *   <li>Hide Hub / Lowballing Spam</li>
	 *   <li>RNG &amp; Rare Drops (copies to {@code Drops} window)</li>
	 *   <li>Mention Alert (highlights + ping sound on player's own IGN)</li>
	 * </ol>
	 */
	public static List<FilterRule> createDefaultPresets() {
		FilterRule hideLowballing = new FilterRule(
				PRESET_LOWBALLING_ID,
				"Hide Hub / Lowballing Spam",
				false,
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

		FilterRule rngDrops = new FilterRule(
				PRESET_RNG_DROPS_ID,
				"RNG & Rare Drops",
				false,
				20,
				Set.of(),
				MatchType.REGEX,
				"RARE DROP!|CRAZY RARE DROP!|INSANE DROP!|PRAY RNGESUS",
				false,
				FilterAction.COPY_TO_WINDOW,
				ChatWindowManager.DROPS_WINDOW_ID,
				0x55F59E0B,
				true
		);

		FilterRule mentionAlert = new FilterRule(
				PRESET_MENTION_ALERT_ID,
				"Mention Alert",
				false,
				30,
				Set.of(),
				MatchType.CONTAINS,
				FilterRule.PLAYER_NAME_PLACEHOLDER,
				false,
				FilterAction.HIGHLIGHT,
				"",
				FilterRule.DEFAULT_HIGHLIGHT_COLOR,
				true
		);

		return List.of(hideLowballing, rngDrops, mentionAlert);
	}

	/**
	 * Loads filter rules from the specified JSON path. If the file does not exist yet,
	 * writes and returns the default SkyBlock presets.
	 */
	public static List<FilterRule> load(Path filePath) {
		if (filePath == null) {
			return createDefaultPresets();
		}
		if (!Files.exists(filePath)) {
			List<FilterRule> defaults = createDefaultPresets();
			save(filePath, defaults);
			return defaults;
		}

		try (Reader reader = Files.newBufferedReader(filePath, StandardCharsets.UTF_8)) {
			List<RuleDto> dtos = GSON.fromJson(reader, DTO_LIST_TYPE);
			if (dtos == null) {
				return createDefaultPresets();
			}
			List<FilterRule> loaded = new ArrayList<>(dtos.size());
			for (RuleDto dto : dtos) {
				if (dto != null) {
					loaded.add(dto.toRule());
				}
			}
			return loaded;
		} catch (IOException | JsonParseException ex) {
			SkyChatClient.LOGGER.warn("Failed to read filter config from {}, falling back to defaults: {}",
					filePath, ex.getMessage());
			return createDefaultPresets();
		}
	}

	/**
	 * Persists filter rules to the specified JSON path.
	 */
	public static void save(Path filePath, List<FilterRule> rules) {
		if (filePath == null) {
			return;
		}
		List<FilterRule> safeRules = rules == null ? List.of() : rules;
		List<RuleDto> dtos = new ArrayList<>(safeRules.size());
		for (FilterRule rule : safeRules) {
			if (rule != null) {
				dtos.add(RuleDto.fromRule(rule));
			}
		}

		try {
			Path parent = filePath.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			try (Writer writer = Files.newBufferedWriter(filePath, StandardCharsets.UTF_8)) {
				GSON.toJson(dtos, DTO_LIST_TYPE, writer);
			}
		} catch (IOException ex) {
			SkyChatClient.LOGGER.warn("Failed to save filter config to {}: {}", filePath, ex.getMessage());
		}
	}

	private static final class RuleDto {
		String id;
		String name;
		boolean enabled;
		int priority;
		List<String> sourceChannels;
		String matchType;
		String pattern;
		boolean caseSensitive;
		String action;
		String targetWindowId;
		int highlightColor;
		boolean playSound;

		static RuleDto fromRule(FilterRule rule) {
			RuleDto dto = new RuleDto();
			dto.id = rule.id();
			dto.name = rule.name();
			dto.enabled = rule.enabled();
			dto.priority = rule.priority();
			dto.sourceChannels = rule.sourceChannels().stream().map(Enum::name).sorted().toList();
			dto.matchType = rule.matchType().name();
			dto.pattern = rule.pattern();
			dto.caseSensitive = rule.caseSensitive();
			dto.action = rule.action().name();
			dto.targetWindowId = rule.targetWindowId();
			dto.highlightColor = rule.highlightColor();
			dto.playSound = rule.playSound();
			return dto;
		}

		FilterRule toRule() {
			EnumSet<ChatChannel> channels = EnumSet.noneOf(ChatChannel.class);
			if (sourceChannels != null) {
				for (String name : sourceChannels) {
					try {
						if (name != null) {
							channels.add(ChatChannel.valueOf(name));
						}
					} catch (IllegalArgumentException ignored) {
						// Ignore unrecognized channels from newer/edited configs
					}
				}
			}

			MatchType parsedMatchType = MatchType.CONTAINS;
			if (matchType != null) {
				try {
					parsedMatchType = MatchType.valueOf(matchType);
				} catch (IllegalArgumentException ignored) {
					// Fallback to CONTAINS
				}
			}

			FilterAction parsedAction = FilterAction.HIDE;
			if (action != null) {
				try {
					parsedAction = FilterAction.valueOf(action);
				} catch (IllegalArgumentException ignored) {
					// Fallback to HIDE
				}
			}

			return new FilterRule(
					id,
					name,
					enabled,
					priority,
					channels,
					parsedMatchType,
					pattern,
					caseSensitive,
					parsedAction,
					targetWindowId,
					highlightColor,
					playSound
			);
		}
	}
}
