package com.aichat;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

/**
 * 客户端入口：拦截带前缀的聊天消息，改发到 AI 接口，并把回复显示在本地聊天框。
 */
public class AiChatMod implements ClientModInitializer {
    private static final String LOG_PREFIX = "[AI] ";
    private static final AiChatService SERVICE = new AiChatService();
    private static AiChatConfig config;

    @Override
    public void onInitializeClient() {
        config = AiChatConfig.load();
        if (config.apiKey == null || config.apiKey.isBlank()) {
            log(Text.literal("[AI Chat] 请先在 config/aichat.json 中填写 apiKey").formatted(Formatting.YELLOW));
        }

        ClientSendMessageEvents.ALLOW_CHAT.register(AiChatMod::allowChat);

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommandManager.literal("aichat")
                        .then(ClientCommandManager.literal("reload").executes(ctx -> {
                            config = AiChatConfig.load();
                            ctx.getSource().sendFeedback(Text.literal("[AI Chat] 配置已重新加载"));
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("clear").executes(ctx -> {
                            SERVICE.clear();
                            ctx.getSource().sendFeedback(Text.literal("[AI Chat] 对话上下文已清空"));
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("status").executes(ctx -> {
                            String info = "enabled=" + config.enabled + ", model=" + config.model
                                    + ", prefix=\"" + config.prefix + "\", 上下文=" + SERVICE.historySize() + " 条";
                            ctx.getSource().sendFeedback(Text.literal("[AI Chat] " + info));
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("prefix")
                                .executes(ctx -> {
                                    ctx.getSource().sendFeedback(Text.literal(
                                            "[AI Chat] 当前触发关键词: \"" + config.prefix + "\""));
                                    return 1;
                                })
                                .then(ClientCommandManager.argument("keyword", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            String keyword = StringArgumentType.getString(ctx, "keyword");
                                            if (keyword == null || keyword.isBlank()) {
                                                ctx.getSource().sendError(Text.literal("[AI Chat] 触发关键词不能为空"));
                                                return 0;
                                            }
                                            config.prefix = keyword;
                                            config.save();
                                            ctx.getSource().sendFeedback(Text.literal(
                                                    "[AI Chat] 触发关键词已设为 \"" + keyword + "\"，例如: "
                                                            + keyword + "你好"));
                                            return 1;
                                        })))
                ));
    }

    private static boolean allowChat(String message) {
        AiChatConfig cfg = config;
        if (cfg == null || !cfg.enabled || message == null) {
            return true;
        }
        String prefix = cfg.prefix == null ? "" : cfg.prefix;
        if (prefix.isEmpty() || !message.startsWith(prefix)) {
            return true;
        }
        String prompt = message.substring(prefix.length()).trim();
        if (prompt.isEmpty()) {
            log(Text.literal("[AI Chat] 请在 \"" + prefix + "\" 后面输入内容").formatted(Formatting.GRAY));
            return false;
        }
        ask(prompt);
        // 返回 false：这条消息不会再发送到服务器
        return false;
    }

    private static void ask(String prompt) {
        AiChatConfig cfg = config;
        if (cfg.apiKey == null || cfg.apiKey.isBlank()) {
            log(Text.literal("[AI Chat] 未配置 apiKey，请编辑 config/aichat.json").formatted(Formatting.RED));
            return;
        }
        if (cfg.showThinking) {
            log(Text.literal(LOG_PREFIX + "正在思考…").formatted(Formatting.DARK_GRAY));
        }
        SERVICE.ask(prompt, cfg).whenComplete((reply, error) -> execute(() -> {
            if (error != null) {
                log(Text.literal(LOG_PREFIX + "出错: " + rootMessage(error)).formatted(Formatting.RED));
                return;
            }
            showReply(reply);
        }));
    }

    private static void showReply(String content) {
        String[] lines = content.split("\\R");
        for (int i = 0; i < lines.length; i++) {
            MutableText line;
            if (i == 0) {
                line = Text.literal(LOG_PREFIX).formatted(Formatting.AQUA)
                        .append(Text.literal(lines[i]).formatted(Formatting.WHITE));
            } else {
                line = Text.literal("   ").append(Text.literal(lines[i]).formatted(Formatting.WHITE));
            }
            log(line);
        }
    }

    private static void log(Text text) {
        execute(() -> {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client != null && client.inGameHud != null) {
                client.inGameHud.getChatHud().addMessage(text);
            }
        });
    }

    private static void execute(Runnable task) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client != null) {
            client.execute(task);
        } else {
            task.run();
        }
    }

    private static String rootMessage(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        String message = current.getMessage();
        return message == null ? current.getClass().getSimpleName() : message;
    }
}
