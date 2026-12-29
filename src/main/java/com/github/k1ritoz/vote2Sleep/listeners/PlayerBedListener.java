package com.github.k1ritoz.vote2Sleep.listeners;

import com.github.k1ritoz.vote2Sleep.Vote2Sleep;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerBedLeaveEvent;

public class PlayerBedListener implements Listener {

    private final Vote2Sleep plugin;

    public PlayerBedListener(Vote2Sleep plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerBedEnter(PlayerBedEnterEvent event) {
        if (event.isCancelled()) return;

        Player player = event.getPlayer();
        if (plugin.getHooksManager() != null && plugin.getHooksManager().isNpc(player)) {
            return;
        }

        // Only notify about disabled bed interaction in worlds where Vote2Sleep is enabled
        if (!plugin.getConfigManager().isBedInteractionEnabled()) {
            if (plugin.getConfigManager().isWorldEnabled(player.getWorld())) {
                plugin.getMessageManager().sendMessage(player, "bed-interaction-disabled");
            }
            return;
        }

        // Verify player is still online and actually sleeping on all platforms (prevents same-tick race)
        try {
            long delay = plugin.getPlatformAdapter().getPlatformName().equals("Folia") ? 2L : 1L;
            plugin.getPlatformAdapter().runTaskLaterForPlayer(player, (p) -> {
                if (p.isOnline() && p.isSleeping()) {
                    plugin.getVoteManager().startSleepVoteFromBed(p);
                }
            }, delay);
        } catch (Exception e) {
            plugin.getLogger().warning("Error scheduling sleep vote for player " + player.getName() + ": " + e.getMessage());

            // Fallback: try to start vote immediately if still sleeping
            try {
                if (player.isOnline() && player.isSleeping()) {
                    plugin.getVoteManager().startSleepVoteFromBed(player);
                }
            } catch (Exception fallbackError) {
                plugin.getLogger().severe("Failed to start sleep vote even with fallback: " + fallbackError.getMessage());
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerBedLeave(PlayerBedLeaveEvent event) {
        Player player = event.getPlayer();
        if (plugin.getHooksManager() != null && plugin.getHooksManager().isNpc(player)) {
            return;
        }

        try {
            plugin.getVoteManager().removeSleepVote(player);
        } catch (Exception e) {
            plugin.getLogger().warning("Error removing sleep vote for player " + player.getName() + ": " + e.getMessage());
        }
    }
}