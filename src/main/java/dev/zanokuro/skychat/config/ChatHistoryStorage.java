package dev.zanokuro.skychat.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import dev.zanokuro.skychat.SkyChatClient;
import dev.zanokuro.skychat.model.ChatChannel;
import dev.zanokuro.skychat.model.ChatMessage;
import dev.zanokuro.skychat.model.TimestampFormat;
import dev.zanokuro.skychat.parser.HypixelChatParser;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Asynchronous per-window chat history persistence stored under {@code config/skychat/history/<windowId>.json}.
 * Uses a dedicated single-threaded background executor with debounced writes, atomic file replacement,
 * {@link ComponentSerialization#CODEC} JSON encoding (preserving colors, {@code ClickEvent}, and {@code HoverEvent}),
 * plain-text fallback for corrupt entries, and configurable count/retention pruning.
 */
public final class ChatHistoryStorage {

	public static final int MIN_SAVED_MESSAGES = 50;
	public static final int MAX_SAVED_MESSAGES = 1000;
	public static final int DEFAULT_MAX_SAVED_MESSAGES = 200;

	public static final int MIN_RETENTION_DAYS = 0; // 0 = keep forever
	public static final int MAX_RETENTION_DAYS = 30;
	public static final int DEFAULT_RETENTION_DAYS = 7;

	public static final long DEFAULT_DEBOUNCE_MILLIS = 1_500L;

	private static final Gson GSON = new GsonBuilder()
			.setPrettyPrinting()
			.disableHtmlEscaping()
			.create();

	private static final Type ENTRY_LIST_TYPE = new TypeToken<List<HistoryEntryDto>>() { }.getType();

	private final Path historyDir;
	private final Clock clock;
	private final Supplier<DynamicOps<JsonElement>> opsSupplier;
	private final long debounceMillis;

	private final ScheduledExecutorService executor;
	private final ConcurrentHashMap<String, PendingWrite> pendingWrites = new ConcurrentHashMap<>();
	private final ConcurrentHashMap<String, ScheduledFuture<?>> scheduledTasks = new ConcurrentHashMap<>();

	public ChatHistoryStorage(Path historyDir) {
		this(historyDir, Clock.systemDefaultZone(), () -> JsonOps.INSTANCE, DEFAULT_DEBOUNCE_MILLIS);
	}

	public ChatHistoryStorage(
			Path historyDir,
			Clock clock,
			Supplier<DynamicOps<JsonElement>> opsSupplier,
			long debounceMillis
	) {
		this.historyDir = Objects.requireNonNull(historyDir, "historyDir must not be null");
		this.clock = Objects.requireNonNull(clock, "clock must not be null");
		this.opsSupplier = opsSupplier == null ? () -> JsonOps.INSTANCE : opsSupplier;
		this.debounceMillis = Math.max(0L, debounceMillis);
		this.executor = Executors.newSingleThreadScheduledExecutor(r -> {
			Thread t = new Thread(r, "SkyChat-History-IO");
			t.setDaemon(true);
			return t;
		});
	}

	/**
	 * Schedules a debounced background write for the given window's messages.
	 * Never blocks the calling (main/render) thread.
	 */
	public void scheduleSave(
			String windowId,
			List<ChatMessage> messagesSnapshot,
			int maxSavedMessages,
			int retentionDays
	) {
		if (windowId == null || windowId.isBlank() || executor.isShutdown()) {
			return;
		}
		List<ChatMessage> copy = messagesSnapshot == null ? List.of() : List.copyOf(messagesSnapshot);
		pendingWrites.put(windowId, new PendingWrite(copy, clampMaxSaved(maxSavedMessages), clampRetentionDays(retentionDays)));

		ScheduledFuture<?> prev = scheduledTasks.get(windowId);
		if (prev != null && !prev.isDone()) {
			prev.cancel(false);
		}
		ScheduledFuture<?> next = executor.schedule(
				() -> writePendingWindow(windowId),
				debounceMillis,
				TimeUnit.MILLISECONDS
		);
		scheduledTasks.put(windowId, next);
	}

	/**
	 * Flushes all pending debounced writes synchronously on the I/O executor (used on disconnect/shutdown).
	 */
	public void flushNow() {
		if (executor.isShutdown()) {
			return;
		}
		for (ScheduledFuture<?> task : scheduledTasks.values()) {
			if (task != null && !task.isDone()) {
				task.cancel(false);
			}
		}
		scheduledTasks.clear();

		try {
			executor.submit(() -> {
				for (String windowId : List.copyOf(pendingWrites.keySet())) {
					writePendingWindow(windowId);
				}
			}).get(3, TimeUnit.SECONDS);
		} catch (Exception ex) {
			SkyChatClient.LOGGER.warn("Timed out or failed flushing SkyChat history: {}", ex.getMessage());
		}
	}

	/**
	 * Flushes pending writes and terminates the background I/O executor.
	 */
	public void shutdown() {
		flushNow();
		executor.shutdown();
	}

	/**
	 * Asynchronously loads saved chat history for all specified window IDs on the background I/O executor.
	 */
	public CompletableFuture<Map<String, List<ChatMessage>>> loadAllAsync(
			Collection<String> windowIds,
			int maxSavedMessages,
			int retentionDays,
			TimestampFormat timestampFormat
	) {
		List<String> ids = windowIds == null ? List.of() : List.copyOf(windowIds);
		int safeMax = clampMaxSaved(maxSavedMessages);
		int safeDays = clampRetentionDays(retentionDays);
		TimestampFormat safeFormat = timestampFormat == null ? TimestampFormat.SHORT : timestampFormat;

		return CompletableFuture.supplyAsync(() -> {
			Map<String, List<ChatMessage>> result = new LinkedHashMap<>();
			for (String id : ids) {
				if (id != null && !id.isBlank()) {
					List<ChatMessage> loaded = loadWindowSync(id, safeMax, safeDays, safeFormat);
					if (!loaded.isEmpty()) {
						result.put(id, loaded);
					}
				}
			}
			return result;
		}, executor);
	}

	/**
	 * Synchronously saves a window's history file (pruning expired entries and trimming to {@code maxSavedMessages}).
	 */
	public void saveWindowSync(
			String windowId,
			List<ChatMessage> messages,
			int maxSavedMessages,
			int retentionDays
	) {
		if (windowId == null || windowId.isBlank()) {
			return;
		}
		List<ChatMessage> pruned = pruneAndTrim(
				messages == null ? List.of() : messages,
				clampMaxSaved(maxSavedMessages),
				clampRetentionDays(retentionDays),
				clock.instant()
		);

		DynamicOps<JsonElement> ops = safeOps();
		List<HistoryEntryDto> dtos = new ArrayList<>(pruned.size());
		for (ChatMessage msg : pruned) {
			if (msg != null) {
				dtos.add(HistoryEntryDto.fromMessage(msg, ops));
			}
		}

		Path targetFile = resolveWindowFile(windowId);
		Path tempFile = targetFile.resolveSibling(targetFile.getFileName() + ".tmp");
		try {
			Files.createDirectories(historyDir);
			try (Writer writer = Files.newBufferedWriter(tempFile, StandardCharsets.UTF_8)) {
				GSON.toJson(dtos, ENTRY_LIST_TYPE, writer);
			}
			Files.move(tempFile, targetFile, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException ex) {
			SkyChatClient.LOGGER.warn("Failed to save chat history for window {}: {}", windowId, ex.getMessage());
			try {
				Files.deleteIfExists(tempFile);
			} catch (IOException ignored) {
				// Best-effort temp cleanup
			}
		}
	}

	/**
	 * Synchronously loads a single window's saved history, pruning expired entries, trimming to
	 * {@code maxSavedMessages}, and marking all restored entries as {@code fromPreviousSession = true}.
	 */
	public List<ChatMessage> loadWindowSync(
			String windowId,
			int maxSavedMessages,
			int retentionDays,
			TimestampFormat timestampFormat
	) {
		if (windowId == null || windowId.isBlank()) {
			return List.of();
		}
		Path file = resolveWindowFile(windowId);
		if (!Files.exists(file)) {
			return List.of();
		}

		try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
			List<HistoryEntryDto> dtos = GSON.fromJson(reader, ENTRY_LIST_TYPE);
			if (dtos == null || dtos.isEmpty()) {
				return List.of();
			}

			DynamicOps<JsonElement> ops = safeOps();
			ZoneId zone = clock.getZone();
			HypixelChatParser formatter = new HypixelChatParser(clock, timestampFormat == null ? TimestampFormat.SHORT : timestampFormat);
			List<ChatMessage> decoded = new ArrayList<>(dtos.size());

			for (HistoryEntryDto dto : dtos) {
				if (dto == null) {
					continue;
				}
				ChatMessage msg = dto.toMessage(ops, zone, formatter, timestampFormat == null ? TimestampFormat.SHORT : timestampFormat);
				if (msg != null) {
					decoded.add(msg);
				}
			}

			return pruneAndTrim(decoded, clampMaxSaved(maxSavedMessages), clampRetentionDays(retentionDays), clock.instant());
		} catch (IOException | JsonParseException | IllegalStateException ex) {
			SkyChatClient.LOGGER.warn("Failed to load chat history from {} (skipping corrupt file): {}", file, ex.getMessage());
			return List.of();
		}
	}

	/**
	 * Deletes saved history for a specific window ID asynchronously on the I/O executor.
	 */
	public CompletableFuture<Void> clearWindowAsync(String windowId) {
		if (windowId == null || windowId.isBlank()) {
			return CompletableFuture.completedFuture(null);
		}
		pendingWrites.remove(windowId);
		ScheduledFuture<?> task = scheduledTasks.remove(windowId);
		if (task != null && !task.isDone()) {
			task.cancel(false);
		}
		return CompletableFuture.runAsync(() -> clearWindowSync(windowId), executor);
	}

	/**
	 * Deletes all saved history files in {@code config/skychat/history/} asynchronously on the I/O executor.
	 */
	public CompletableFuture<Void> clearAllAsync() {
		pendingWrites.clear();
		for (ScheduledFuture<?> task : scheduledTasks.values()) {
			if (task != null && !task.isDone()) {
				task.cancel(false);
			}
		}
		scheduledTasks.clear();
		return CompletableFuture.runAsync(this::clearAllSync, executor);
	}

	public void clearWindowSync(String windowId) {
		if (windowId == null || windowId.isBlank()) {
			return;
		}
		try {
			Files.deleteIfExists(resolveWindowFile(windowId));
		} catch (IOException ex) {
			SkyChatClient.LOGGER.warn("Failed to delete history file for {}: {}", windowId, ex.getMessage());
		}
	}

	public void clearAllSync() {
		if (!Files.exists(historyDir)) {
			return;
		}
		try (Stream<Path> files = Files.list(historyDir)) {
			files.filter(p -> p.getFileName().toString().endsWith(".json")
							|| p.getFileName().toString().endsWith(".json.tmp"))
					.forEach(p -> {
						try {
							Files.deleteIfExists(p);
						} catch (IOException ex) {
							SkyChatClient.LOGGER.warn("Failed to delete history file {}: {}", p, ex.getMessage());
						}
					});
		} catch (IOException ex) {
			SkyChatClient.LOGGER.warn("Failed to list history directory {}: {}", historyDir, ex.getMessage());
		}
	}

	public Path resolveWindowFile(String windowId) {
		String sanitized = windowId.replaceAll("[^A-Za-z0-9._-]", "_");
		if (sanitized.isBlank()) {
			sanitized = "window";
		}
		return historyDir.resolve(sanitized + ".json");
	}

	private void writePendingWindow(String windowId) {
		PendingWrite write = pendingWrites.remove(windowId);
		scheduledTasks.remove(windowId);
		if (write != null) {
			saveWindowSync(windowId, write.messages(), write.maxSavedMessages(), write.retentionDays());
		}
	}

	private DynamicOps<JsonElement> safeOps() {
		try {
			DynamicOps<JsonElement> ops = opsSupplier.get();
			return ops == null ? JsonOps.INSTANCE : ops;
		} catch (Exception ignored) {
			return JsonOps.INSTANCE;
		}
	}

	static List<ChatMessage> pruneAndTrim(
			List<ChatMessage> messages,
			int maxSavedMessages,
			int retentionDays,
			Instant now
	) {
		Instant cutoff = retentionDays > 0 ? now.minus(Duration.ofDays(retentionDays)) : null;
		List<ChatMessage> kept = new ArrayList<>(messages.size());
		for (ChatMessage msg : messages) {
			if (msg == null) {
				continue;
			}
			if (cutoff != null && msg.receivedAt().isBefore(cutoff)) {
				continue;
			}
			kept.add(msg);
		}
		if (kept.size() > maxSavedMessages) {
			return List.copyOf(kept.subList(kept.size() - maxSavedMessages, kept.size()));
		}
		return List.copyOf(kept);
	}

	public static int clampMaxSaved(int value) {
		return Math.max(MIN_SAVED_MESSAGES, Math.min(MAX_SAVED_MESSAGES, value));
	}

	public static int clampRetentionDays(int value) {
		return Math.max(MIN_RETENTION_DAYS, Math.min(MAX_RETENTION_DAYS, value));
	}

	private record PendingWrite(List<ChatMessage> messages, int maxSavedMessages, int retentionDays) {
	}

	private static final class HistoryEntryDto {
		String messageId;
		long epochMillis;
		String channel;
		JsonElement textJson;
		String plainText;
		Integer highlightColor;
		Map<String, Integer> reactions;

		static HistoryEntryDto fromMessage(ChatMessage msg, DynamicOps<JsonElement> ops) {
			HistoryEntryDto dto = new HistoryEntryDto();
			dto.messageId = msg.messageId().toString();
			dto.epochMillis = msg.receivedAt().toEpochMilli();
			dto.channel = msg.channel().name();
			dto.plainText = msg.plainText();
			dto.highlightColor = msg.highlightColor();
			dto.reactions = msg.reactions().isEmpty() ? null : new LinkedHashMap<>(msg.reactions());

			try {
				DataResult<JsonElement> encoded = ComponentSerialization.CODEC.encodeStart(ops, msg.originalText());
				if (encoded.isError() && ops != JsonOps.INSTANCE) {
					encoded = ComponentSerialization.CODEC.encodeStart(JsonOps.INSTANCE, msg.originalText());
				}
				dto.textJson = encoded.result().orElse(null);
			} catch (RuntimeException | LinkageError ignored) {
				// Graceful fallback: plainText is always stored alongside textJson
				dto.textJson = null;
			}
			return dto;
		}

		ChatMessage toMessage(
				DynamicOps<JsonElement> ops,
				ZoneId zone,
				HypixelChatParser parser,
				TimestampFormat format
		) {
			UUID uuid;
			try {
				uuid = (messageId == null || messageId.isBlank()) ? UUID.randomUUID() : UUID.fromString(messageId);
			} catch (IllegalArgumentException ex) {
				uuid = UUID.randomUUID();
			}

			ChatChannel parsedChannel = ChatChannel.PUBLIC;
			if (channel != null) {
				try {
					parsedChannel = ChatChannel.valueOf(channel);
				} catch (IllegalArgumentException ignored) {
					parsedChannel = ChatChannel.PUBLIC;
				}
			}

			Instant receivedAt = epochMillis > 0L ? Instant.ofEpochMilli(epochMillis) : Instant.now();
			LocalTime localTime = receivedAt.atZone(zone).toLocalTime();

			Component original = decodeComponent(ops);
			if (original == null) {
				if (plainText == null) {
					return null;
				}
				original = Component.literal(plainText);
			}

			String safePlain = (plainText != null && !plainText.isEmpty())
					? plainText
					: HypixelChatParser.stripFormatting(original.getString());
			Component formatted = parser.prependTimestamp(original, localTime, format);

			Map<String, Integer> safeReactions = new LinkedHashMap<>();
			if (reactions != null) {
				for (Map.Entry<String, Integer> entry : reactions.entrySet()) {
					if (entry.getKey() != null && !entry.getKey().isBlank()
							&& entry.getValue() != null && entry.getValue() > 0) {
						safeReactions.put(entry.getKey(), entry.getValue());
					}
				}
			}

			return new ChatMessage(
					uuid,
					parsedChannel,
					receivedAt,
					localTime,
					original,
					formatted,
					safePlain,
					safeReactions,
					highlightColor,
					true
			);
		}

		private Component decodeComponent(DynamicOps<JsonElement> ops) {
			if (textJson == null || textJson.isJsonNull()) {
				return null;
			}
			try {
				DataResult<Component> parsed = ComponentSerialization.CODEC.parse(ops, textJson);
				if (parsed.isError() && ops != JsonOps.INSTANCE) {
					parsed = ComponentSerialization.CODEC.parse(JsonOps.INSTANCE, textJson);
				}
				return parsed.result().orElse(null);
			} catch (RuntimeException | LinkageError ignored) {
				return null;
			}
		}
	}
}
