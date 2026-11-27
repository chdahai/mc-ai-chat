package com.aichat.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 服务端配置，保存在 config/aichat-server.json，首次启动自动生成。
 */
public class AiChatConfig {
    public boolean enabled = true;
    /** true=公开模式：发言与回答全员可见、全服共享上下文；false=私密模式：拦截发言、仅提问者可见、每人独立上下文 */
    public boolean publicMode = true;
    public String apiUrl = "https://api.deepseek.com/chat/completions";
    public String apiKey = "";
    public String model = "deepseek-chat";
    public String prefix = "ai ";
    public String systemPrompt = "你是一个 Minecraft 服务器助手，回答简洁、口语化，使用中文，会被广播给全服玩家。";
    public int maxHistory = 10;
    public int maxTokens = 512;
    public double temperature = 0.7;
    public int timeoutSeconds = 60;
    public boolean showThinking = true;
    /** 流式输出：提问者可在动作栏实时看到生成内容，结束后再正式广播 */
    public boolean stream = false;
    /** 单次提问最大字数（0 = 不限制） */
    public int maxInputChars = 200;
    /** 回答最大字数，超出截断（0 = 不限制） */
    public int maxOutputChars = 800;
    /** 是否过滤回答里的颜色符/控制字符 */
    public boolean filterFormatCodes = true;
    /** 同一玩家两次提问的最小间隔秒数（0 = 不限制） */
    public int playerCooldownSeconds = 5;
    /** 同一玩家每日提问上限（0 = 不限制） */
    public int playerDailyLimit = 100;
    /** 全局同时进行的最大请求数（0 = 不限制） */
    public int globalConcurrency = 4;
    /** 是否把上下文持久化到磁盘 */
    public boolean persistContext = true;
    /** 上下文过期时间（分钟，0 = 不过期） */
    public int contextTtlMinutes = 1440;
    /** 主动回答：普通聊天中 AI 是否偶尔插话 */
    public boolean proactive = false;
    /** 主动回答概率（0~1），每条普通聊天触发判定 */
    public double proactiveChance = 0.05;
    /** 主动回答冷却秒数，冷却期内不会再次插话 */
    public int proactiveCooldownSeconds = 120;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("aichat-server.json");
    }

    public static Path contextPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("aichat-context.json");
    }

    public static AiChatConfig load() {
        Path file = path();
        AiChatConfig cfg = null;
        try {
            if (Files.exists(file)) {
                cfg = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), AiChatConfig.class);
            }
        } catch (Exception ignored) {
        }
        if (cfg == null) {
            cfg = new AiChatConfig();
        }
        cfg.save();
        return cfg;
    }

    public void save() {
        try {
            Files.createDirectories(path().getParent());
            Files.writeString(path(), GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException ignored) {
        }
    }
}
