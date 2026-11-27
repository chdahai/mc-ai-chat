package com.aichat.server;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.command.permission.Permission;
import net.minecraft.command.permission.PermissionLevel;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.UUID;
import java.util.function.Consumer;

/**
 * 服务端入口：拦截带前缀的聊天消息，调用 AI 后把回答广播给全服玩家。
 */
public class AiChatServerMod implements ModInitializer {
    private static final String LOG_PREFIX = "[AI] ";
    private static final AiChatService SERVICE = new AiChatService();
    private static AiChatConfig config;

    @Override
    public void onInitialize() {
        config = AiChatConfig.load();
        SERVICE.init(AiChatConfig.contextPath(), config.persistContext, config.contextTtlMinutes);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> SERVICE.flush());
        if (config.apiKey == null || config.apiKey.isBlank()) {
            System.out.println("[AI Chat] 请先在 config/aichat-server.json 中填写 apiKey");
        }

        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) -> {
            AiChatConfig cfg = config;
            if (cfg == null || !cfg.enabled) {
                return true;
            }
            String prefix = cfg.prefix == null ? "" : cfg.prefix;
            String raw = message.getContent().getString();
            boolean privateMode = !cfg.publicMode;
            String contextKey = privateMode ? sender.getUuid().toString() : "shared";
            if (prefix.isEmpty() || !raw.startsWith(prefix)) {
                // 普通聊天：记录进上下文，按概率/冷却决定是否主动插话
                if (cfg.proactive) {
                    SERVICE.remember(contextKey, sender.getName().getString() + ": " + raw, cfg.maxHistory);
                    if (SERVICE.shouldProactive(contextKey, true, cfg.proactiveChance,
                            cfg.proactiveCooldownSeconds, cfg.globalConcurrency)) {
                        askProactive(sender, privateMode);
                    }
                }
                return true;
            }
            String prompt = raw.substring(prefix.length()).trim();
            if (prompt.isEmpty()) {
                sender.sendMessage(Text.literal("[AI Chat] 请在 \"" + prefix + "\" 后面输入内容").formatted(Formatting.GRAY));
                return false;
            }
            ask(sender, prompt, privateMode);
            // 私密模式拦截发言（其他人看不见）；公开模式放行原聊天
            return !privateMode;
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(CommandManager.literal("aichatserver")
                        .requires(source -> source.getPermissions()
                                .hasPermission(new Permission.Level(PermissionLevel.GAMEMASTERS)))
                        .then(CommandManager.literal("reload").executes(ctx -> {
                            config = AiChatConfig.load();
                            ctx.getSource().sendFeedback(() -> Text.literal("[AI Chat] 配置已重新加载"), false);
                            return 1;
                        }))
                        .then(CommandManager.literal("clear").executes(ctx -> {
                            SERVICE.clearAll();
                            ctx.getSource().sendFeedback(() -> Text.literal("[AI Chat] 所有玩家的上下文已清空"), false);
                            return 1;
                        }))
                        .then(CommandManager.literal("prefix")
                                .executes(ctx -> {
                                    ctx.getSource().sendFeedback(() -> Text.literal(
                                            "[AI Chat] 当前触发关键词: \"" + config.prefix + "\""), false);
                                    return 1;
                                })
                                .then(CommandManager.argument("keyword", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            String keyword = StringArgumentType.getString(ctx, "keyword");
                                            if (keyword == null || keyword.isBlank()) {
                                                ctx.getSource().sendError(Text.literal("[AI Chat] 触发关键词不能为空"));
                                                return 0;
                                            }
                                            config.prefix = keyword;
                                            config.save();
                                            ctx.getSource().sendFeedback(() -> Text.literal(
                                                    "[AI Chat] 触发关键词已设为 \"" + keyword + "\""), false);
                                            return 1;
                                        })))
                        .then(CommandManager.literal("mode")
                                .executes(ctx -> {
                                    ctx.getSource().sendFeedback(() -> Text.literal(
                                            "[AI Chat] 当前模式: " + modeName(config)), false);
                                    return 1;
                                })
                                .then(CommandManager.literal("public").executes(ctx -> {
                                    setMode(ctx.getSource(), true);
                                    return 1;
                                }))
                                .then(CommandManager.literal("private").executes(ctx -> {
                                    setMode(ctx.getSource(), false);
                                    return 1;
                                })))
                        .then(CommandManager.literal("limits").executes(ctx -> {
                            ctx.getSource().sendFeedback(() -> Text.literal(
                                    "[AI Chat] 输入≤" + config.maxInputChars + "字, 输出≤" + config.maxOutputChars
                                            + "字, 过滤格式符=" + config.filterFormatCodes
                                            + ", 冷却=" + config.playerCooldownSeconds + "s"
                                            + ", 日限=" + config.playerDailyLimit
                                            + ", 并发=" + config.globalConcurrency
                                            + ", 持久化=" + config.persistContext
                                            + ", TTL=" + config.contextTtlMinutes + "分钟"), false);
                            return 1;
                        }))
                        .then(CommandManager.literal("stream")
                                .executes(ctx -> {
                                    ctx.getSource().sendFeedback(() -> Text.literal(
                                            "[AI Chat] 流式输出: " + (config.stream ? "on" : "off")), false);
                                    return 1;
                                })
                                .then(CommandManager.literal("on").executes(ctx -> {
                                    config.stream = true;
                                    config.save();
                                    ctx.getSource().sendFeedback(() -> Text.literal(
                                            "[AI Chat] 流式输出已开启：回答生成时会在动作栏实时预览"), false);
                                    return 1;
                                }))
                                .then(CommandManager.literal("off").executes(ctx -> {
                                    config.stream = false;
                                    config.save();
                                    ctx.getSource().sendFeedback(() -> Text.literal(
                                            "[AI Chat] 流式输出已关闭"), false);
                                    return 1;
                                })))
                        .then(CommandManager.literal("proactive")
                                .executes(ctx -> {
                                    ctx.getSource().sendFeedback(() -> Text.literal(
                                            "[AI Chat] 主动回答: " + proactiveInfo()), false);
                                    return 1;
                                })
                                .then(CommandManager.literal("on").executes(ctx -> {
                                    config.proactive = true;
                                    config.save();
                                    ctx.getSource().sendFeedback(() -> Text.literal(
                                            "[AI Chat] 主动回答已开启，当前 " + proactiveInfo()), false);
                                    return 1;
                                }))
                                .then(CommandManager.literal("off").executes(ctx -> {
                                    config.proactive = false;
                                    config.save();
                                    ctx.getSource().sendFeedback(() -> Text.literal("[AI Chat] 主动回答已关闭"), false);
                                    return 1;
                                }))
                                .then(CommandManager.literal("chance")
                                        .then(CommandManager.argument("percent", IntegerArgumentType.integer(0, 100))
                                                .executes(ctx -> {
                                                    int percent = IntegerArgumentType.getInteger(ctx, "percent");
                                                    config.proactiveChance = percent / 100.0;
                                                    config.save();
                                                    ctx.getSource().sendFeedback(() -> Text.literal(
                                                            "[AI Chat] 主动回答概率已设为 " + percent + "%"), false);
                                                    return 1;
                                                })))
                                .then(CommandManager.literal("cooldown")
                                        .then(CommandManager.argument("seconds", IntegerArgumentType.integer(0, 86400))
                                                .executes(ctx -> {
                                                    int seconds = IntegerArgumentType.getInteger(ctx, "seconds");
                                                    config.proactiveCooldownSeconds = seconds;
                                                    config.save();
                                                    ctx.getSource().sendFeedback(() -> Text.literal(
                                                            "[AI Chat] 主动回答冷却已设为 " + seconds + "s"), false);
                                                    return 1;
                                                }))))
                        .then(CommandManager.literal("status").executes(ctx -> {
                            ctx.getSource().sendFeedback(() -> Text.literal(
                                    "[AI Chat] enabled=" + config.enabled + ", mode=" + modeName(config)
                                            + ", model=" + config.model
                                            + ", prefix=\"" + config.prefix + "\""
                                            + ", stream=" + (config.stream ? "on" : "off")
                                            + ", proactive=" + (config.proactive ? "on" : "off")
                                            + ", 并发=" + SERVICE.activeCount() + "/" + config.globalConcurrency), false);
                            return 1;
                        }))
                ));
    }

    private static String modeName(AiChatConfig cfg) {
        return cfg.publicMode ? "public（全服可见、共享上下文）" : "private（仅提问者可见、独立上下文）";
    }

    private static void setMode(net.minecraft.server.command.ServerCommandSource source, boolean publicMode) {
        config.publicMode = publicMode;
        config.save();
        source.sendFeedback(() -> Text.literal("[AI Chat] 模式已切换为 " + modeName(config)), false);
        if (publicMode) {
            SERVICE.clearAll();
        }
    }

    private static void ask(ServerPlayerEntity sender, String prompt, boolean privateReply) {
        AiChatConfig cfg = config;
        if (cfg.apiKey == null || cfg.apiKey.isBlank()) {
            sender.sendMessage(Text.literal("[AI Chat] 服务器未配置 apiKey（config/aichat-server.json）")
                    .formatted(Formatting.RED));
            return;
        }
        UUID uuid = sender.getUuid();
        if (cfg.maxInputChars > 0 && prompt.length() > cfg.maxInputChars) {
            sender.sendMessage(Text.literal("[AI Chat] 提问过长，最多 " + cfg.maxInputChars + " 字")
                    .formatted(Formatting.RED));
            return;
        }
        if (SERVICE.busy(cfg.globalConcurrency)) {
            sender.sendMessage(Text.literal("[AI Chat] AI 正忙（并发已满），请稍后再试")
                    .formatted(Formatting.YELLOW));
            return;
        }
        String denied = SERVICE.tryAcquire(uuid, cfg.playerCooldownSeconds, cfg.playerDailyLimit);
        if (denied != null) {
            sender.sendMessage(Text.literal("[AI Chat] " + denied).formatted(Formatting.YELLOW));
            return;
        }
        String name = sender.getName().getString();
        MinecraftServer server = sender.getEntityWorld().getServer();
        if (server == null) {
            return;
        }
        if (cfg.showThinking) {
            sender.sendMessage(Text.literal(LOG_PREFIX + "正在思考…").formatted(Formatting.DARK_GRAY));
        }
        // 私密模式：每人独立上下文；公开模式：全服共享上下文，问题带上玩家名便于接话
        String key = privateReply ? uuid.toString() : "shared";
        String content = privateReply ? prompt : name + ": " + prompt;
        Consumer<String> onPartial = cfg.stream ? partial -> {
            Text preview = Text.literal(LOG_PREFIX + partial.replaceAll("\\R", " ")).formatted(Formatting.GRAY);
            server.execute(() -> sender.sendMessage(preview, true));
        } : null;
        SERVICE.ask(key, content, cfg, onPartial).whenComplete((reply, error) -> server.execute(() -> {
            if (error != null) {
                Text message = Text.literal(LOG_PREFIX + name + " 提问失败: " + rootMessage(error))
                        .formatted(Formatting.RED);
                if (privateReply) {
                    sender.sendMessage(message);
                } else {
                    server.getPlayerManager().broadcast(message, false);
                }
                return;
            }
            if (privateReply) {
                replyPrivate(sender, reply);
            } else {
                broadcastReply(server, name, reply);
            }
        }));
    }

    private static void askProactive(ServerPlayerEntity sender, boolean privateReply) {
        AiChatConfig cfg = config;
        if (cfg.apiKey == null || cfg.apiKey.isBlank()) {
            return;
        }
        MinecraftServer server = sender.getEntityWorld().getServer();
        if (server == null) {
            return;
        }
        String key = privateReply ? sender.getUuid().toString() : "shared";
        String name = sender.getName().getString();
        SERVICE.askProactive(key, cfg).whenComplete((reply, error) -> server.execute(() -> {
            if (error != null || reply == null || reply.isBlank()) {
                // 主动回答失败时静默处理，避免刷屏
                return;
            }
            if (privateReply) {
                replyPrivate(sender, reply);
            } else {
                broadcastReply(server, name, reply);
            }
        }));
    }

    private static String proactiveInfo() {
        if (!config.proactive) {
            return "off";
        }
        return "on（概率 " + Math.round(config.proactiveChance * 100) + "%，冷却 "
                + config.proactiveCooldownSeconds + "s）";
    }

    private static void replyPrivate(ServerPlayerEntity sender, String content) {
        String[] lines = content.split("\\R");
        for (int i = 0; i < lines.length; i++) {
            MutableText line;
            if (i == 0) {
                line = Text.literal(LOG_PREFIX).formatted(Formatting.AQUA)
                        .append(Text.literal(lines[i]).formatted(Formatting.WHITE));
            } else {
                line = Text.literal("   ").append(Text.literal(lines[i]).formatted(Formatting.WHITE));
            }
            sender.sendMessage(line);
        }
    }

    private static void broadcastReply(MinecraftServer server, String askerName, String content) {
        String[] lines = content.split("\\R");
        for (int i = 0; i < lines.length; i++) {
            MutableText line;
            if (i == 0) {
                line = Text.literal(LOG_PREFIX).formatted(Formatting.AQUA)
                        .append(Text.literal(askerName).formatted(Formatting.YELLOW))
                        .append(Text.literal(": ").formatted(Formatting.GRAY))
                        .append(Text.literal(lines[i]).formatted(Formatting.WHITE));
            } else {
                line = Text.literal("   ").append(Text.literal(lines[i]).formatted(Formatting.WHITE));
            }
            server.getPlayerManager().broadcast(line, false);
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
