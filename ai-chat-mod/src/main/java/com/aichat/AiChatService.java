package com.aichat;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;

/**
 * 负责调用 OpenAI 兼容的 /chat/completions 接口，并维护本地对话上下文。
 */
public class AiChatService {
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .executor(Executors.newCachedThreadPool(r -> {
                Thread t = new Thread(r, "aichat-http");
                t.setDaemon(true);
                return t;
            }))
            .build();

    private final Deque<Msg> history = new ArrayDeque<>();

    public record Msg(String role, String content) {
    }

    public synchronized void clear() {
        history.clear();
    }

    public synchronized int historySize() {
        return history.size();
    }

    public CompletableFuture<String> ask(String userMessage, AiChatConfig cfg) {
        List<Msg> snapshot;
        synchronized (this) {
            history.addLast(new Msg("user", userMessage));
            int limit = Math.max(2, cfg.maxHistory);
            while (history.size() > limit) {
                history.removeFirst();
            }
            snapshot = new ArrayList<>(history);
        }

        JsonArray messages = new JsonArray();
        if (cfg.systemPrompt != null && !cfg.systemPrompt.isBlank()) {
            JsonObject sys = new JsonObject();
            sys.addProperty("role", "system");
            sys.addProperty("content", cfg.systemPrompt);
            messages.add(sys);
        }
        for (Msg m : snapshot) {
            JsonObject o = new JsonObject();
            o.addProperty("role", m.role());
            o.addProperty("content", m.content());
            messages.add(o);
        }

        JsonObject body = new JsonObject();
        body.addProperty("model", cfg.model);
        body.add("messages", messages);
        body.addProperty("stream", false);
        body.addProperty("max_tokens", Math.max(16, cfg.maxTokens));
        body.addProperty("temperature", cfg.temperature);

        HttpRequest request;
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(cfg.apiUrl))
                    .timeout(Duration.ofSeconds(Math.max(5, cfg.timeoutSeconds)))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8));
            if (cfg.apiKey != null && !cfg.apiKey.isBlank()) {
                builder.header("Authorization", "Bearer " + cfg.apiKey);
            }
            request = builder.build();
        } catch (Exception e) {
            return CompletableFuture.failedFuture(new RuntimeException("接口地址无效: " + cfg.apiUrl));
        }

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
                    JsonObject message = choices.get(0).getAsJsonObject().getAsJsonObject("message");
                    if (message == null || !message.has("content")) {
                        throw new RuntimeException("响应缺少 message.content: " + trim(text, 200));
                    }
                    String content = message.get("content").getAsString();
                    synchronized (this) {
                        history.addLast(new Msg("assistant", content));
                        int limit = Math.max(2, cfg.maxHistory);
                        while (history.size() > limit) {
                            history.removeFirst();
                        }
                    }
                    return content;
                });
    }

    private static String trim(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n) + "...";
    }
}
