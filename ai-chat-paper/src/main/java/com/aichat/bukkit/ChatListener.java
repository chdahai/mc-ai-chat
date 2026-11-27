package com.aichat.bukkit;

import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;

/**
 * 监听聊天，命中前缀时取消正常聊天并转交 AI。
 */
public class ChatListener implements Listener {
    private final AiChatPlugin plugin;

    public ChatListener(AiChatPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncPlayerChatEvent event) {
        String prompt = plugin.extractPrompt(event.getMessage());
        if (prompt == null) {
            plugin.onNormalChat(event.getPlayer(), event.getMessage());
            return;
        }
        // 私密模式：取消发言，其他玩家看不到；公开模式：保留原聊天
        boolean privateMode = !plugin.isPublicMode();
        if (privateMode) {
            event.setCancelled(true);
        }
        if (prompt.isEmpty()) {
            plugin.tell(event.getPlayer(), "§7[AI Chat] 请在 \"" + plugin.getPrefix() + "\" 后面输入内容");
            return;
        }
        plugin.ask(event.getPlayer(), prompt, privateMode);
    }
}
