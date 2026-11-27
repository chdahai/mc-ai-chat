package com.aichat.bukkit;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * 插件入口：读取 config.yml，拦截带前缀的聊天，调用 AI 并广播回答。
 */
public class AiChatPlugin extends JavaPlugin implements TabExecutor {
    private static final String LOG_PREFIX = "§b[AI] ";

    private AiChatService service;

    private boolean enabled;
    private boolean publicMode;
    private boolean stream;
    private boolean proactive;
    private double proactiveChance;
    private int proactiveCooldownSeconds;
    private int maxInputChars;
    private int maxOutputChars;
    private boolean filterFormatCodes;
    private int playerCooldownSeconds;
    private int playerDailyLimit;
    private int globalConcurrency;
    private boolean persistContext;
    private int contextTtlMinutes;
    private String prefix;

    private Method paperMessageMethod;
    private Object paperSerializer;
    private Method paperSerializeMethod;
    private String apiKey;
    private boolean showThinking;
    private AiChatService.Options options;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        reloadSettings();
        service = new AiChatService();
        service.init(new File(getDataFolder(), "context.json").toPath(), persistContext, contextTtlMinutes);

        if (registerPaperChatListener()) {
            getLogger().info("使用 Paper 原生 AsyncChatEvent 监听");
        } else {
            getServer().getPluginManager().registerEvents(new ChatListener(this), this);
            getLogger().info("未检测到 Paper 原生事件，使用传统 AsyncPlayerChatEvent 监听");
        }

        PluginCommand command = getCommand("aichat");
        if (command != null) {
            command.setExecutor(this);
            command.setTabCompleter(this);
        }

        getLogger().info("AI Chat 已启用，触发关键词: \"" + prefix + "\"");
        if (apiKey == null || apiKey.isBlank()) {
            getLogger().warning("尚未配置 api-key，请编辑 plugins/AiChat/config.yml 后执行 /aichat reload");
        }
    }

    @Override
    public void onDisable() {
        if (service != null) {
            service.flush();
        }
    }

    private void reloadSettings() {
        reloadConfig();
        var cfg = getConfig();
        enabled = cfg.getBoolean("enabled", true);
        publicMode = cfg.getBoolean("public-mode", true);
        prefix = cfg.getString("prefix", "ai ");
        apiKey = cfg.getString("api-key", "");
        showThinking = cfg.getBoolean("show-thinking", true);
        stream = cfg.getBoolean("stream", false);
        maxInputChars = cfg.getInt("max-input-chars", 200);
        maxOutputChars = cfg.getInt("max-output-chars", 800);
        filterFormatCodes = cfg.getBoolean("filter-format-codes", true);
        playerCooldownSeconds = cfg.getInt("player-cooldown-seconds", 5);
        playerDailyLimit = cfg.getInt("player-daily-limit", 100);
        globalConcurrency = cfg.getInt("global-concurrency", 4);
        persistContext = cfg.getBoolean("persist-context", true);
        contextTtlMinutes = cfg.getInt("context-ttl-minutes", 1440);
        proactive = cfg.getBoolean("proactive", false);
        proactiveChance = cfg.getDouble("proactive-chance", 0.05);
        proactiveCooldownSeconds = cfg.getInt("proactive-cooldown-seconds", 120);
        options = new AiChatService.Options(
                cfg.getString("api-url", "https://api.deepseek.com/chat/completions"),
                apiKey,
                cfg.getString("model", "deepseek-chat"),
                cfg.getString("system-prompt", ""),
                cfg.getInt("max-history", 10),
                cfg.getInt("max-tokens", 512),
                cfg.getDouble("temperature", 0.7),
                cfg.getInt("timeout-seconds", 60),
                maxOutputChars,
                filterFormatCodes);
    }

    /** 命中前缀时返回去掉前缀的提问内容，否则返回 null */
    String extractPrompt(String message) {
        if (!enabled || !isEnabled()) {
            return null;
        }
        String p = prefix == null ? "" : prefix;
        if (p.isEmpty() || message == null || !message.startsWith(p)) {
            return null;
        }
        return message.substring(p.length()).trim();
    }

    String getPrefix() {
        return prefix;
    }

    boolean isPublicMode() {
        return publicMode;
    }

    private String modeName() {
        return publicMode ? "public（全服可见、共享上下文）" : "private（仅提问者可见、独立上下文）";
    }

    void ask(Player player, String prompt, boolean privateReply) {
        if (apiKey == null || apiKey.isBlank()) {
            tell(player, "§c[AI Chat] 服务器未配置 api-key（plugins/AiChat/config.yml）");
            return;
        }
        UUID uuid = player.getUniqueId();
        if (maxInputChars > 0 && prompt.length() > maxInputChars) {
            tell(player, "§c[AI Chat] 提问过长，最多 " + maxInputChars + " 字");
            return;
        }
        if (service.busy(globalConcurrency)) {
            tell(player, "§e[AI Chat] AI 正忙（并发已满），请稍后再试");
            return;
        }
        String denied = service.tryAcquire(uuid, playerCooldownSeconds, playerDailyLimit);
        if (denied != null) {
            tell(player, "§e[AI Chat] " + denied);
            return;
        }
        String name = player.getName();
        if (showThinking) {
            tell(player, "§7[AI] 正在思考…");
        }
        // 私密模式：每人独立上下文；公开模式：全服共享上下文，问题带上玩家名便于接话
        String key = privateReply ? uuid.toString() : "shared";
        String content = privateReply ? prompt : name + ": " + prompt;
        Consumer<String> onPartial = stream ? partial -> {
            String preview = LOG_PREFIX + partial.replace('\n', ' ');
            Bukkit.getScheduler().runTask(this, () -> player.sendTitle("", preview, 0, 40, 10));
        } : null;
        service.ask(key, content, stream, options, onPartial).whenComplete((reply, error) ->
                Bukkit.getScheduler().runTask(this, () -> {
                    if (error != null) {
                        String message = "§c" + LOG_PREFIX + name + " 提问失败: " + rootMessage(error);
                        if (privateReply) {
                            player.sendMessage(message);
                        } else {
                            broadcast(message);
                        }
                        return;
                    }
                    if (privateReply) {
                        replyPrivate(player, reply);
                    } else {
                        broadcastReply(name, reply);
                    }
                }));
    }

    /** 普通聊天（非触发词）：记录上下文，按概率/冷却决定是否主动插话 */
    void onNormalChat(Player player, String message) {
        if (!enabled || !proactive || message == null || message.isEmpty()) {
            return;
        }
        String key = publicMode ? "shared" : player.getUniqueId().toString();
        service.remember(key, player.getName() + ": " + message, options.maxHistory());
        if (service.shouldProactive(key, true, proactiveChance, proactiveCooldownSeconds, globalConcurrency)) {
            askProactive(player);
        }
    }

    private void askProactive(Player speaker) {
        if (apiKey == null || apiKey.isBlank()) {
            return;
        }
        String key = publicMode ? "shared" : speaker.getUniqueId().toString();
        String name = speaker.getName();
        service.askProactive(key, stream, options).whenComplete((reply, error) ->
                Bukkit.getScheduler().runTask(this, () -> {
                    if (error != null || reply == null || reply.isBlank()) {
                        // 主动回答失败时静默处理，避免刷屏
                        return;
                    }
                    if (publicMode) {
                        broadcastReply(name, reply);
                    } else {
                        replyPrivate(speaker, reply);
                    }
                }));
    }

    private String proactiveInfo() {
        if (!proactive) {
            return "off";
        }
        return "on（概率 " + Math.round(proactiveChance * 100) + "%，冷却 "
                + proactiveCooldownSeconds + "s）";
    }

    private void replyPrivate(Player player, String content) {
        String[] lines = content.split("\\R");
        for (int i = 0; i < lines.length; i++) {
            player.sendMessage(i == 0 ? LOG_PREFIX + "§f" + lines[i] : "   §f" + lines[i]);
        }
    }

    private void broadcastReply(String askerName, String content) {
        String[] lines = content.split("\\R");
        for (int i = 0; i < lines.length; i++) {
            if (i == 0) {
                broadcast(LOG_PREFIX + "§e" + askerName + "§7: §f" + lines[i]);
            } else {
                broadcast("   §f" + lines[i]);
            }
        }
    }

    void tell(Player player, String message) {
        if (!isEnabled()) {
            return;
        }
        Bukkit.getScheduler().runTask(this, () -> player.sendMessage(message));
    }

    private void broadcast(String message) {
        for (Player online : Bukkit.getOnlinePlayers()) {
            online.sendMessage(message);
        }
        Bukkit.getConsoleSender().sendMessage(message.replace("§", "&"));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage("§b[AI Chat] §f/aichat reload | mode | stream | proactive | limits | prefix [关键词] | clear | status");
            return true;
        }
        switch (args[0].toLowerCase()) {
            case "reload" -> {
                reloadSettings();
                sender.sendMessage("§b[AI Chat] §f配置已重新加载，触发关键词: \"" + prefix + "\"");
            }
            case "prefix" -> {
                if (args.length == 1) {
                    sender.sendMessage("§b[AI Chat] §f当前触发关键词: \"" + prefix + "\"");
                    return true;
                }
                String keyword = joinArgs(args);
                if (keyword.length() >= 2 && keyword.startsWith("\"") && keyword.endsWith("\"")) {
                    keyword = keyword.substring(1, keyword.length() - 1);
                }
                if (keyword.isBlank()) {
                    sender.sendMessage("§c[AI Chat] 触发关键词不能为空");
                    return true;
                }
                getConfig().set("prefix", keyword);
                saveConfig();
                reloadSettings();
                sender.sendMessage("§b[AI Chat] §f触发关键词已设为 \"" + keyword + "\"");
            }
            case "mode" -> {
                if (args.length == 1) {
                    sender.sendMessage("§b[AI Chat] §f当前模式: " + modeName());
                    return true;
                }
                String mode = args[1].toLowerCase();
                if (!mode.equals("public") && !mode.equals("private")) {
                    sender.sendMessage("§c[AI Chat] 用法: /aichat mode public|private");
                    return true;
                }
                getConfig().set("public-mode", mode.equals("public"));
                saveConfig();
                reloadSettings();
                if (publicMode) {
                    service.clearAll();
                }
                sender.sendMessage("§b[AI Chat] §f模式已切换为 " + modeName());
            }
            case "limits" -> sender.sendMessage("§b[AI Chat] §f输入≤" + maxInputChars + "字, 输出≤"
                    + maxOutputChars + "字, 过滤格式符=" + filterFormatCodes
                    + ", 冷却=" + playerCooldownSeconds + "s"
                    + ", 日限=" + playerDailyLimit
                    + ", 并发=" + globalConcurrency
                    + ", 持久化=" + persistContext
                    + ", TTL=" + contextTtlMinutes + "分钟");
            case "stream" -> {
                if (args.length == 1) {
                    sender.sendMessage("§b[AI Chat] §f流式输出: " + (stream ? "on" : "off"));
                    return true;
                }
                switch (args[1].toLowerCase()) {
                    case "on" -> {
                        getConfig().set("stream", true);
                        saveConfig();
                        reloadSettings();
                        sender.sendMessage("§b[AI Chat] §f流式输出已开启：回答生成时会在屏幕副标题实时预览");
                    }
                    case "off" -> {
                        getConfig().set("stream", false);
                        saveConfig();
                        reloadSettings();
                        sender.sendMessage("§b[AI Chat] §f流式输出已关闭");
                    }
                    default -> sender.sendMessage("§c用法: /aichat stream on|off");
                }
            }
            case "proactive" -> {
                if (args.length == 1) {
                    sender.sendMessage("§b[AI Chat] §f主动回答: " + proactiveInfo());
                    return true;
                }
                switch (args[1].toLowerCase()) {
                    case "on" -> {
                        getConfig().set("proactive", true);
                        saveConfig();
                        reloadSettings();
                        sender.sendMessage("§b[AI Chat] §f主动回答已开启，当前 " + proactiveInfo());
                    }
                    case "off" -> {
                        getConfig().set("proactive", false);
                        saveConfig();
                        reloadSettings();
                        sender.sendMessage("§b[AI Chat] §f主动回答已关闭");
                    }
                    case "chance" -> {
                        if (args.length < 3) {
                            sender.sendMessage("§c用法: /aichat proactive chance <0-100>");
                            return true;
                        }
                        try {
                            int percent = Integer.parseInt(args[2]);
                            if (percent < 0 || percent > 100) {
                                sender.sendMessage("§c[AI Chat] 概率范围是 0-100");
                                return true;
                            }
                            getConfig().set("proactive-chance", percent / 100.0);
                            saveConfig();
                            reloadSettings();
                            sender.sendMessage("§b[AI Chat] §f主动回答概率已设为 " + percent + "%");
                        } catch (NumberFormatException e) {
                            sender.sendMessage("§c[AI Chat] 请输入 0-100 的整数");
                        }
                    }
                    case "cooldown" -> {
                        if (args.length < 3) {
                            sender.sendMessage("§c用法: /aichat proactive cooldown <秒>");
                            return true;
                        }
                        try {
                            int seconds = Integer.parseInt(args[2]);
                            if (seconds < 0 || seconds > 86400) {
                                sender.sendMessage("§c[AI Chat] 冷却范围是 0-86400 秒");
                                return true;
                            }
                            getConfig().set("proactive-cooldown-seconds", seconds);
                            saveConfig();
                            reloadSettings();
                            sender.sendMessage("§b[AI Chat] §f主动回答冷却已设为 " + seconds + "s");
                        } catch (NumberFormatException e) {
                            sender.sendMessage("§c[AI Chat] 请输入整数秒");
                        }
                    }
                    default -> sender.sendMessage(
                            "§c用法: /aichat proactive on|off|chance <0-100>|cooldown <秒>");
                }
            }
            case "clear" -> {
                service.clearAll();
                sender.sendMessage("§b[AI Chat] §f所有玩家的对话上下文已清空");
            }
            case "status" -> sender.sendMessage("§b[AI Chat] §fenabled=" + enabled + ", mode="
                    + (publicMode ? "public" : "private") + ", model=" + options.model()
                    + ", prefix=\"" + prefix + "\", stream=" + (stream ? "on" : "off")
                    + ", proactive=" + (proactive ? "on" : "off")
                    + ", 并发=" + service.activeCount() + "/" + globalConcurrency);
            default -> sender.sendMessage("§b[AI Chat] §f/aichat reload | mode | stream | proactive | limits | prefix [关键词] | clear | status");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> out = new ArrayList<>();
            for (String option : Arrays.asList("reload", "mode", "stream", "proactive", "limits", "prefix", "clear", "status")) {
                if (option.startsWith(args[0].toLowerCase())) {
                    out.add(option);
                }
            }
            return out;
        }
        return List.of();
    }

    private static String joinArgs(String[] args) {
        StringBuilder sb = new StringBuilder();
        for (int i = 1; i < args.length; i++) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(args[i]);
        }
        return sb.toString();
    }

    /** Paper 上优先使用原生 AsyncChatEvent；失败则回退传统事件 */
    @SuppressWarnings("unchecked")
    private boolean registerPaperChatListener() {
        try {
            Class<?> eventClass = Class.forName("io.papermc.paper.event.player.AsyncChatEvent");
            Class<?> componentClass = Class.forName("net.kyori.adventure.text.Component");
            Class<?> serializerClass = Class.forName("net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer");
            paperMessageMethod = eventClass.getMethod("message");
            paperSerializer = serializerClass.getMethod("plainText").invoke(null);
            paperSerializeMethod = serializerClass.getMethod("serialize", componentClass);
            Listener marker = new Listener() {
            };
            getServer().getPluginManager().registerEvent((Class<? extends Event>) eventClass, marker,
                    EventPriority.LOWEST, (listener, event) -> handlePaperChat(event), this);
            return true;
        } catch (Throwable t) {
            paperMessageMethod = null;
            paperSerializer = null;
            paperSerializeMethod = null;
            return false;
        }
    }

    private void handlePaperChat(Event event) {
        if (!(event instanceof PlayerEvent playerEvent) || event instanceof Cancellable cancellable && cancellable.isCancelled()) {
            return;
        }
        String text = readPaperMessage(event);
        if (text == null) {
            return;
        }
        Player player = playerEvent.getPlayer();
        String prompt = extractPrompt(text);
        if (prompt == null) {
            onNormalChat(player, text);
            return;
        }
        boolean privateMode = !isPublicMode();
        if (privateMode && event instanceof Cancellable cancellable) {
            cancellable.setCancelled(true);
        }
        if (prompt.isEmpty()) {
            tell(player, "§7[AI Chat] 请在 \"" + prefix + "\" 后面输入内容");
            return;
        }
        ask(player, prompt, privateMode);
    }

    private String readPaperMessage(Event event) {
        if (paperMessageMethod == null || paperSerializer == null || paperSerializeMethod == null) {
            return null;
        }
        try {
            Object component = paperMessageMethod.invoke(event);
            return (String) paperSerializeMethod.invoke(paperSerializer, component);
        } catch (Throwable t) {
            return null;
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
