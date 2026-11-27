package com.aichat;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 模组配置，保存在 config/aichat.json，首次启动会自动生成默认配置。
 */
public class AiChatConfig {
    /** 是否启用聊天拦截 */
    public boolean enabled = true;
    /** OpenAI 兼容接口地址，例如 https://api.deepseek.com/chat/completions */
    public String apiUrl = "https://api.deepseek.com/chat/completions";
    /** API Key（只保存在本地配置文件中） */
    public String apiKey = "";
    /** 模型名，例如 deepseek-chat / gpt-4o-mini */
    public String model = "deepseek-chat";
    /** 聊天触发前缀，例如输入 "ai 你好" 就会问 AI */
    public String prefix = "ai ";
    /** 系统人设 */
    public String systemPrompt = "你是一个 Minecraft 助手，回答简洁、口语化，使用中文。";
    /** 保留的上下文消息条数 */
    public int maxHistory = 10;
    /** 单次回复最大 token 数 */
    public int maxTokens = 512;
    /** 采样温度 */
    public double temperature = 0.7;
    /** 请求超时（秒） */
    public int timeoutSeconds = 60;
    /** 请求期间是否在聊天框提示“正在思考” */
    public boolean showThinking = true;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("aichat.json");
    }

    public static AiChatConfig load() {
        Path file = path();
        AiChatConfig cfg = null;
        try {
            if (Files.exists(file)) {
                cfg = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), AiChatConfig.class);
            }
        } catch (Exception ignored) {
            // 配置损坏时回退到默认值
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
