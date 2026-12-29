package com.github.k1ritoz.vote2Sleep.listeners;

import com.github.k1ritoz.vote2Sleep.Vote2Sleep;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginEnableEvent;

public class PluginHookListener implements Listener {

    private final Vote2Sleep plugin;

    public PluginHookListener(Vote2Sleep plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onPluginEnable(PluginEnableEvent event) {
        if (plugin.getHooksManager() != null) {
            plugin.getHooksManager().handlePluginEnable(event.getPlugin().getName());
        }
    }
}
