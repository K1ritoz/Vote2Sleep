package com.github.k1ritoz.vote2Sleep.managers;

import com.github.k1ritoz.vote2Sleep.Vote2Sleep;
import com.github.k1ritoz.vote2Sleep.data.SleepVote;
import com.github.k1ritoz.vote2Sleep.utils.SoundResolver;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.util.List;

public class EffectsManager {

    private final Vote2Sleep plugin;

    public EffectsManager(Vote2Sleep plugin) {
        this.plugin = plugin;
    }

    public void playVoteEffects(World world, Player voter) {
        // Sound effect (scheduled per player for Folia thread safety)
        if (plugin.getConfigManager().areSoundsEnabled()) {
            playSound(world, plugin.getConfigManager().getVoteSound());
        }

        // Particle effect around voter (scheduled on voter's entity thread for Folia)
        if (plugin.getConfigManager().areParticleEffectsEnabled() && voter.isOnline() && !isNpc(voter)) {
            plugin.getPlatformAdapter().runTaskLaterForPlayer(voter, p -> {
                if (p.isOnline()) {
                    Location loc = p.getLocation().add(0, 1, 0);
                    p.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, loc, 10, 0.5, 0.5, 0.5, 0.1);
                }
            }, 1L);
        }
    }

    public void playSkipEffects(World world, List<SleepVote> votes, boolean wasNight) {
        // Sound effect (per player for Folia safety)
        if (plugin.getConfigManager().areSoundsEnabled()) {
            playSound(world, plugin.getConfigManager().getSkipSound());
        }

        // Title effect (per player for Folia safety)
        if (plugin.getConfigManager().areTitlesEnabled()) {
            int fadeIn = plugin.getConfigManager().getTitleFadeIn();
            int stay = plugin.getConfigManager().getTitleStay();
            int fadeOut = plugin.getConfigManager().getTitleFadeOut();

            String titleKey = wasNight ? "skip-title" : "storm-skip-title";
            String subtitleKey = wasNight ? "skip-subtitle" : "storm-skip-subtitle";

            for (Player player : world.getPlayers()) {
                if (isNpc(player)) {
                    continue;
                }
                plugin.getPlatformAdapter().runTaskLaterForPlayer(player, p -> {
                    if (p.isOnline() && p.getWorld().equals(world)) {
                        plugin.getMessageManager().sendTitle(p, titleKey, subtitleKey, fadeIn, stay, fadeOut);
                    }
                }, 1L);
            }
        }

        // Particle effects at voting locations (scheduled on each location's region thread for Folia)
        if (plugin.getConfigManager().areParticleEffectsEnabled()) {
            for (SleepVote vote : votes) {
                Location voteLoc = vote.getLocation();
                if (voteLoc != null && voteLoc.getWorld() != null && voteLoc.getWorld().equals(world)) {
                    Location particleLoc = voteLoc.clone().add(0, 2, 0);
                    plugin.getPlatformAdapter().runTaskForLocation(particleLoc, () ->
                            world.spawnParticle(Particle.END_ROD, particleLoc, 20, 1, 1, 1, 0.1), 1L);
                }
            }
        }

        // Lightning effect (visual only, scheduled on each player's entity thread for Folia)
        if (plugin.getConfigManager().isLightningOnSkipEnabled()) {
            double lightningChance = plugin.getConfigManager().getLightningChance();

            for (Player player : world.getPlayers()) {
                if (isNpc(player) || Math.random() >= lightningChance) {
                    continue;
                }
                plugin.getPlatformAdapter().runTaskLaterForPlayer(player, p -> {
                    if (p.isOnline() && p.getWorld().equals(world)) {
                        Location loc = p.getLocation();
                        p.getWorld().strikeLightningEffect(loc);

                        if (plugin.getConfigManager().isDebugMode()) {
                            plugin.getLogger().info("Lightning effect triggered for player " + p.getName() + " at " + loc);
                        }
                    }
                }, 1L);
            }
        } else if (plugin.getConfigManager().isDebugMode()) {
            plugin.getLogger().info("Lightning effects are disabled to prevent 'Surge Protector' achievement");
        }
    }

    private void playSound(World world, String soundName) {
        Sound sound = SoundResolver.resolve(soundName);
        if (sound == null) {
            plugin.getLogger().warning("Invalid sound name: " + soundName);
            sound = SoundResolver.resolveKey("minecraft:entity.experience_orb.pickup");
        }

        if (sound == null) {
            return;
        }

        Sound finalSound = sound;
        for (Player player : world.getPlayers()) {
            if (isNpc(player)) {
                continue;
            }
            plugin.getPlatformAdapter().runTaskLaterForPlayer(player, p -> {
                if (p.isOnline() && p.getWorld().equals(world)) {
                    p.playSound(p.getLocation(), finalSound, 1.0f, 1.0f);
                }
            }, 1L);
        }
    }

    private boolean isNpc(Player player) {
        return plugin.getHooksManager() != null && plugin.getHooksManager().isNpc(player);
    }

    public void cleanup() {
        // Nothing to cleanup for now
    }
}
