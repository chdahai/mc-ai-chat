package com.aichat.bukkit;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * 调用 OpenAI 兼容接口。负责上下文、流式输出、主动回答、限流与内容防护，
 * 并可将上下文持久化到磁盘（带 TTL）。
 */
public class AiChatService {
    private static final String PROACTIVE_NOTE =
            "（主动插话）请根据以上聊天内容，用一句简短自然的话参与讨论，不要复述问题、不要客套。";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .executor(Executors.newCachedThreadPool(r -> {
                Thread t = new Thread(r, "aichat-http");
                t.setDaemon(true);
                return t;
            }))
            .build();

    /** key 为玩家 UUID 字符串（私密模式）或 "shared"（公开模式） */
    private final Map<String, Deque<Msg>> histories = new ConcurrentHashMap<>();
    private final Map<String, Long> lastUsed = new ConcurrentHashMap<>();
    private final Map<String, Long> nextProactiveAt = new ConcurrentHashMap<>();
    private final Map<UUID, PlayerState> playerStates = new ConcurrentHashMap<>();
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();
    private final AtomicInteger active = new AtomicInteger();
    private final AtomicBoolean dirty = new AtomicBoolean();

    private volatile Path storagePath;
    private volatile boolean persist;
    private volatile int ttlMinutes = 1440;
    private ScheduledExecutorService saver;

    public record Msg(String role, String content) {
    }

    public record Options(String apiUrl, String apiKey, String model, String systemPrompt,
                          int maxHistory, int maxTokens, double temperature, int timeoutSeconds,
                          int maxOutputChars, boolean filterFormatCodes) {
    }

    private static final class PlayerState {
        long lastAsk;
        long day = Long.MIN_VALUE;
        int count;
    }

    public void init(Path path, boolean persistEnabled, int contextTtlMinutes) {
        this.storagePath = path;
        this.persist = persistEnabled;
        this.ttlMinutes = Math.max(0, contextTtlMinutes);
        if (persist) {
            loadContexts();
            saver = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "aichat-saver");
                t.setDaemon(true);
                return t;
            });
            saver.scheduleWithFixedDelay(this::saveContexts, 30, 30, TimeUnit.SECONDS);
        }
    }

    public void clearAll() {
        histories.clear();
        lastUsed.clear();
        nextProactiveAt.clear();
        dirty.set(true);
    }

    public int activeCount() {
        return active.get();
    }

    public boolean busy(int limit) {
        return limit > 0 && active.get() >= limit;
    }

    /** 玩家级限流：返回 null 表示放行，否则返回提示文本 */
    public String tryAcquire(UUID player, int cooldownSeconds, int dailyLimit) {
        PlayerState state = playerStates.computeIfAbsent(player, k -> new PlayerState());
        synchronized (state) {
            long now = System.currentTimeMillis();
            long today = LocalDate.now().toEpochDay();
            if (state.day != today) {
                state.day = today;
                state.count = 0;
            }
            if (dailyLimit > 0 && state.count >= dailyLimit) {
                return "今日 AI 提问次数已达上限（" + dailyLimit + " 次）";
            }
            if (cooldownSeconds > 0 && state.lastAsk > 0) {
                long wait = cooldownSeconds * 1000L - (now - state.lastAsk);
                if (wait > 0) {
                    return "提问太快，请等待 " + ((wait + 999) / 1000) + " 秒";
                }
            }
            state.lastAsk = now;
            state.count++;
            return null;
        }
    }

    /** 只记录上下文，不发起请求（用于普通聊天） */
    public void remember(String key, String content, int maxHistory) {
        Deque<Msg> history = histories.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (history) {
            history.addLast(new Msg("user", content));
            trim(history, maxHistory);
        }
        touch(key);
    }

    /** 是否应该主动回答：开关 + 冷却 + 概率 + 无进行中请求 + 全局并发未满 */
    public boolean shouldProactive(String key, boolean enabled, double chance, int cooldownSeconds, int concurrencyLimit) {
        if (!enabled || busy(concurrencyLimit)) {
            return false;
        }
        long now = System.currentTimeMillis();
        Long next = nextProactiveAt.get(key);
        if (next != null && now < next) {
            return false;
        }
        if (inFlight.contains(key)) {
            return false;
        }
        double safeChance = Math.max(0.0, Math.min(1.0, chance));
        if (ThreadLocalRandom.current().nextDouble() >= safeChance) {
            return false;
        }
        nextProactiveAt.put(key, now + Math.max(0, cooldownSeconds) * 1000L);
        return true;
    }

    public CompletableFuture<String> ask(String key, String userMessage, Options opts) {
        return send(key, userMessage, opts, null, false, null);
    }

    /** onPartial 可为 null；流式模式下会以累积文本回调（已在服务层限流） */
    public CompletableFuture<String> ask(String key, String userMessage, boolean stream, Options opts,
                                         Consumer<String> onPartial) {
        return send(key, userMessage, opts, null, stream, onPartial);
    }

    /** 主动回答：不再追加用户消息，只基于已有上下文请求 */
    public CompletableFuture<String> askProactive(String key, boolean stream, Options opts) {
        return send(key, null, opts, PROACTIVE_NOTE, stream, null);
    }

    private CompletableFuture<String> send(String key, String userMessage, Options opts,
                                           String extraSystemNote, boolean stream, Consumer<String> onPartial) {
        Deque<Msg> history = histories.computeIfAbsent(key, k -> new ArrayDeque<>());
        List<Msg> snapshot;
        synchronized (history) {
            if (userMessage != null) {
                history.addLast(new Msg("user", userMessage));
                trim(history, opts.maxHistory());
            }
            if (history.isEmpty()) {
                return CompletableFuture.completedFuture("");
            }
            snapshot = new ArrayList<>(history);
        }
        touch(key);

        JsonArray messages = new JsonArray();
        if (opts.systemPrompt() != null && !opts.systemPrompt().isBlank()) {
            messages.add(message("system", opts.systemPrompt()));
        }
        if (extraSystemNote != null) {
            messages.add(message("system", extraSystemNote));
        }
        for (Msg m : snapshot) {
            messages.add(message(m.role(), m.content()));
        }

        JsonObject body = new JsonObject();
        body.addProperty("model", opts.model());
        body.add("messages", messages);
        body.addProperty("stream", stream);
        body.addProperty("max_tokens", Math.max(16, opts.maxTokens()));
        body.addProperty("temperature", opts.temperature());

        HttpRequest request;
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(opts.apiUrl()))
                    .timeout(Duration.ofSeconds(Math.max(5, opts.timeoutSeconds())))
                    .header("Content-Type", "application/json");
            if (stream) {
                builder.header("Accept", "text/event-stream");
            }
            if (opts.apiKey() != null && !opts.apiKey().isBlank()) {
                builder.header("Authorization", "Bearer " + opts.apiKey());
            }
            request = builder.POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8)).build();
        } catch (Exception e) {
            return CompletableFuture.failedFuture(new RuntimeException("接口地址无效: " + opts.apiUrl()));
        }

        inFlight.add(key);
        active.incrementAndGet();
        CompletableFuture<String> future = stream
                ? streamRequest(request, history, opts, onPartial)
                : blockingRequest(request, history, opts);
        return future.whenComplete((result, error) -> {
            inFlight.remove(key);
            active.decrementAndGet();
        });
    }

    private static CompletableFuture<String> blockingRequest(HttpRequest request, Deque<Msg> history, Options opts) {
        return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(resp -> {
                    String text = resp.body() == null ? "" : resp.body();
                    if (resp.statusCode() != 200) {
                        throw new RuntimeException("HTTP " + resp.statusCode() + " " + trim(text, 300));
                    }
                    JsonObject root = JsonParser.parseString(text).getAsJsonObject();
                    JsonArray choices = root.getAsJsonArray("choices");
                    if (choices == null || choices.isEmpty()) {
                        throw new RuntimeException("响应缺少 choices: " + trim(text, 200));
                    }
                    JsonObject responseMessage = choices.get(0).getAsJsonObject().getAsJsonObject("message");
                    if (responseMessage == null || !responseMessage.has("content")) {
                        throw new RuntimeException("响应缺少 message.content: " + trim(text, 200));
                    }
                    String content = sanitize(responseMessage.get("content").getAsString(),
                            opts.maxOutputChars(), opts.filterFormatCodes());
                    if (content.isEmpty()) {
                        throw new RuntimeException("响应内容为空");
                    }
                    appendAssistant(history, opts, content);
                    return content;
                });
    }

    /** SSE 流式解析：逐行读取 data: 片段，累计文本并限流回调 */
    private static CompletableFuture<String> streamRequest(HttpRequest request, Deque<Msg> history,
                                                           Options opts, Consumer<String> onPartial) {
        return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofLines())
                .thenApply(resp -> {
                    if (resp.statusCode() != 200) {
                        StringBuilder err = new StringBuilder();
                        resp.body().limit(20).forEach(line -> err.append(line).append('\n'));
                        throw new RuntimeException("HTTP " + resp.statusCode() + " " + trim(err.toString(), 300));
                    }
                    StringBuilder text = new StringBuilder();
                    long[] lastEmit = {0L};
                    resp.body().forEach(line -> {
                        if (!line.startsWith("data:")) {
                            return;
                        }
                        String data = line.substring(5).trim();
                        if (data.isEmpty() || "[DONE]".equals(data)) {
                            return;
                        }
                        try {
                            JsonObject chunk = JsonParser.parseString(data).getAsJsonObject();
                            JsonArray choices = chunk.getAsJsonArray("choices");
                            if (choices == null || choices.isEmpty()) {
                                return;
                            }
                            JsonObject delta = choices.get(0).getAsJsonObject().getAsJsonObject("delta");
                            if (delta == null || !delta.has("content")) {
                                return;
                            }
                            text.append(delta.get("content").getAsString());
                            if (onPartial != null) {
                                long now = System.currentTimeMillis();
                                if (now - lastEmit[0] >= 150L) {
                                    lastEmit[0] = now;
                                    onPartial.accept(sanitize(text.toString(), 0, opts.filterFormatCodes()));
                                }
                            }
                        } catch (Exception ignored) {
                            // 跳过无法解析的行（心跳、注释等）
                        }
                    });
                    String content = sanitize(text.toString(), opts.maxOutputChars(), opts.filterFormatCodes());
                    if (content.isEmpty()) {
                        throw new RuntimeException("流式响应为空");
                    }
                    if (onPartial != null) {
                        onPartial.accept(content);
                    }
                    appendAssistant(history, opts, content);
                    return content;
                });
    }

    private static void appendAssistant(Deque<Msg> history, Options opts, String content) {
        synchronized (history) {
            history.addLast(new Msg("assistant", content));
            trim(history, opts.maxHistory());
        }
    }

    /** 过滤颜色符/控制字符，并按需截断输出 */
    private static String sanitize(String input, int maxChars, boolean filterFormatCodes) {
        if (input == null) {
            return "";
        }
        String text = input;
        if (filterFormatCodes) {
            StringBuilder sb = new StringBuilder(text.length());
            boolean skipNext = false;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (skipNext) {
                    skipNext = false;
                    continue;
                }
                if (c == '§') {
                    skipNext = true;
                    continue;
                }
                if (c == '\n' || c == '\t' || c >= 32) {
                    sb.append(c);
                }
            }
            text = sb.toString();
        }
        text = text.trim();
        if (maxChars > 0 && text.length() > maxChars) {
            text = text.substring(0, maxChars) + "…";
        }
        return text;
    }

    private static JsonObject message(String role, String content) {
        JsonObject obj = new JsonObject();
        obj.addProperty("role", role);
        obj.addProperty("content", content);
        return obj;
    }

    private static void trim(Deque<Msg> history, int maxHistory) {
        int limit = Math.max(2, maxHistory);
        while (history.size() > limit) {
            history.removeFirst();
        }
    }

    private static String trim(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n) + "...";
    }

    private void touch(String key) {
        lastUsed.put(key, System.currentTimeMillis());
        dirty.set(true);
    }

    /** 把上下文刷到磁盘（供停服时调用） */
    public void flush() {
        saveContexts();
        if (saver != null) {
            saver.shutdownNow();
            saver = null;
        }
    }

    private void loadContexts() {
        if (storagePath == null || !Files.exists(storagePath)) {
            return;
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(storagePath, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonObject sessions = root.getAsJsonObject("sessions");
            if (sessions == null) {
                return;
            }
            long now = System.currentTimeMillis();
            long ttl = ttlMinutes <= 0 ? Long.MAX_VALUE : ttlMinutes * 60_000L;
            for (Map.Entry<String, JsonElement> entry : sessions.entrySet()) {
                JsonObject session = entry.getValue().getAsJsonObject();
                long used = session.has("lastUsed") ? session.get("lastUsed").getAsLong() : now;
                if (now - used > ttl) {
                    continue;
                }
                JsonArray array = session.getAsJsonArray("messages");
                if (array == null) {
                    continue;
                }
                Deque<Msg> deque = new ArrayDeque<>();
                for (JsonElement element : array) {
                    JsonObject msg = element.getAsJsonObject();
                    if (msg.has("role") && msg.has("content")) {
                        deque.addLast(new Msg(msg.get("role").getAsString(), msg.get("content").getAsString()));
                    }
                }
                if (!deque.isEmpty()) {
                    histories.put(entry.getKey(), deque);
                    lastUsed.put(entry.getKey(), used);
                }
            }
        } catch (Exception e) {
            System.out.println("[AI Chat] 上下文加载失败: " + e.getMessage());
        }
    }

    private void saveContexts() {
        if (!persist || storagePath == null || !dirty.getAndSet(false)) {
            return;
        }
        try {
            long now = System.currentTimeMillis();
            long ttl = ttlMinutes <= 0 ? Long.MAX_VALUE : ttlMinutes * 60_000L;
            JsonObject sessions = new JsonObject();
            for (Map.Entry<String, Deque<Msg>> entry : histories.entrySet()) {
                long used = lastUsed.getOrDefault(entry.getKey(), now);
                if (now - used > ttl) {
                    continue;
                }
                JsonArray array = new JsonArray();
                synchronized (entry.getValue()) {
                    for (Msg msg : entry.getValue()) {
                        JsonObject obj = new JsonObject();
                        obj.addProperty("role", msg.role());
                        obj.addProperty("content", msg.content());
                        array.add(obj);
                    }
                }
                if (array.isEmpty()) {
                    continue;
                }
                JsonObject session = new JsonObject();
                session.addProperty("lastUsed", used);
                session.add("messages", array);
                sessions.add(entry.getKey(), session);
            }
            JsonObject root = new JsonObject();
            root.addProperty("version", 1);
            root.add("sessions", sessions);

            Files.createDirectories(storagePath.getParent());
            Path temp = storagePath.resolveSibling(storagePath.getFileName() + ".tmp");
            Files.writeString(temp, GSON.toJson(root), StandardCharsets.UTF_8);
            try {
                Files.move(temp, storagePath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception e) {
                Files.move(temp, storagePath, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            dirty.set(true);
            System.out.println("[AI Chat] 上下文保存失败: " + e.getMessage());
        }
    }
}
