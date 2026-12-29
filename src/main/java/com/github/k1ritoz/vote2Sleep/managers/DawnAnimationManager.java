package com.github.k1ritoz.vote2Sleep.managers;

import com.github.k1ritoz.vote2Sleep.Vote2Sleep;
import com.github.k1ritoz.vote2Sleep.utils.DawnAnimationMath;
import com.github.k1ritoz.vote2Sleep.utils.DawnAnimationMath.EasingMode;
import com.github.k1ritoz.vote2Sleep.utils.SoundResolver;
import com.github.k1ritoz.vote2Sleep.utils.WorldIdentity;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Manages smooth, tick-by-tick dawn animation effects when sleep voting succeeds.
 * Uses monotonic {@code world.setFullTime(...)} with configurable easing so the day counter
 * advances naturally and game simulation speed (crops, furnaces, random ticks) is never altered.
 */
public class DawnAnimationManager {
    private static final int PARTICLE_INTERVAL_TICKS = 4;

    private final Vote2Sleep plugin;
    private final Map<UUID, BukkitTask> activeAnimations;
    private final Map<UUID, BossBar> animationBossBars;
    private final Object animationLock = new Object();

    public DawnAnimationManager(Vote2Sleep plugin) {
        this.plugin = plugin;
        this.activeAnimations = new ConcurrentHashMap<>();
        this.animationBossBars = new ConcurrentHashMap<>();
    }

    /**
     * Starts the dawn animation for a world (only for night skip) with no completion callback.
     */
    public void startDawnAnimation(World world) {
        startDawnAnimation(world, null);
    }

    /**
     * Starts the dawn animation for a world (only for night skip).
     * Invokes {@code onComplete} on the world/global thread when the animation finishes naturally.
     */
    public void startDawnAnimation(World world, Runnable onComplete) {
        if (!plugin.getConfigManager().isDawnAnimationEnabled()) {
            if (onComplete != null) {
                onComplete.run();
            }
            return;
        }

        synchronized (animationLock) {
            if (activeAnimations.containsKey(world.getUID())) {
                return;
            }

            if (!isNight(world)) {
                if (plugin.getConfigManager().isDebugMode()) {
                    plugin.getLogger().info("Dawn animation skipped - not night time");
                }
                if (onComplete != null) {
                    onComplete.run();
                }
                return;
            }

            if (plugin.getConfigManager().isDebugMode()) {
                plugin.getLogger().info("Starting smooth dawn animation for world: " + WorldIdentity.key(world));
            }

            startTimeAcceleration(world, onComplete);
        }
    }

    private void startTimeAcceleration(World world, Runnable onComplete) {
        int durationSeconds = Math.max(1, Math.min(plugin.getConfigManager().getDawnAnimationDuration(), 30));
        int totalTicks = durationSeconds * 20;
        long targetTimeOfDay = plugin.getConfigManager().getDawnTargetTime();
        EasingMode easingMode = EasingMode.fromConfig(plugin.getConfigManager().getDawnEasing());

        long startFullTime = world.getFullTime();
        long endFullTime = DawnAnimationMath.computeNextMorningFullTime(startFullTime, targetTimeOfDay);
        long totalDistance = endFullTime - startFullTime;

        if (plugin.getConfigManager().isDebugMode()) {
            plugin.getLogger().info("Dawn animation: fullTime " + startFullTime + " -> " + endFullTime +
                    " (+" + totalDistance + " ticks) over " + totalTicks + " server ticks (" +
                    durationSeconds + "s, easing=" + easingMode + ")");
        }

        createAnimationVisuals(world);

        AtomicInteger currentTick = new AtomicInteger(0);
        BukkitTask animationTask = plugin.getPlatformAdapter().runTaskTimerForWorld(world, (w) -> {
            if (!activeAnimations.containsKey(w.getUID())) {
                return;
            }

            int tick = currentTick.incrementAndGet();
            if (tick >= totalTicks) {
                finalizeDawnAnimation(w, endFullTime, onComplete);
                return;
            }

            double linearProgress = (double) tick / totalTicks;
            try {
                long newFullTime = DawnAnimationMath.interpolateFullTime(startFullTime, totalDistance, linearProgress, easingMode);
                w.setFullTime(newFullTime);
                updateAnimationProgress(w, linearProgress, tick);
            } catch (Exception e) {
                if (plugin.getConfigManager().isDebugMode()) {
                    plugin.getLogger().warning("Error during dawn animation tick: " + e.getMessage());
                }
                stopDawnAnimation(w);
            }
        }, 1L, 1L);

        activeAnimations.put(world.getUID(), animationTask);
    }

    private void createAnimationVisuals(World world) {
        if (plugin.getConfigManager().isDawnBossBarEnabled()) {
            createAnimationBossBar(world);
        }

        if (plugin.getConfigManager().isDawnTitleEnabled() && plugin.getConfigManager().areTitlesEnabled()) {
            sendAnimationTitle(world, "dawn-animation-start");
        }

        if (plugin.getConfigManager().areSoundsEnabled()) {
            playDawnSound(world, plugin.getConfigManager().getDawnSound());
        }
    }

    private void updateAnimationProgress(World world, double progress, int tick) {
        BossBar bossBar = animationBossBars.get(world.getUID());
        if (bossBar != null) {
            double clamped = Math.max(0.0, Math.min(1.0, progress));
            bossBar.setProgress(clamped);

            String title = plugin.getMessageManager().getMessage("dawn-animation-progress",
                    Map.of("progress", String.valueOf((int) Math.round(clamped * 100.0))));
            bossBar.setTitle(title);
        }

        if (plugin.getConfigManager().isDawnParticlesEnabled() && tick % PARTICLE_INTERVAL_TICKS == 0) {
            spawnDawnParticles(world);
        }
    }

    private void spawnDawnParticles(World world) {
        Particle particle = resolveParticle(plugin.getConfigManager().getDawnParticleType());

        for (Player player : world.getPlayers()) {
            if (isNpc(player) || Math.random() >= 0.6) {
                continue;
            }
            plugin.getPlatformAdapter().runTaskLaterForPlayer(player, p -> {
                if (!p.isOnline() || !p.getWorld().equals(world)) {
                    return;
                }
                Location loc = p.getLocation().add(0, 2, 0);
                p.getWorld().spawnParticle(particle, loc, 3, 1.5, 0.8, 1.5, 0.05);
            }, 1L);
        }
    }

    private Particle resolveParticle(String particleType) {
        if (particleType == null || particleType.isBlank()) {
            return Particle.ENCHANT;
        }
        try {
            return Particle.valueOf(particleType.trim().toUpperCase());
        } catch (IllegalArgumentException ignored) {
            return Particle.ENCHANT;
        }
    }

    private void createAnimationBossBar(World world) {
        String title = plugin.getMessageManager().getMessage("dawn-animation-title");
        BarColor color = parseBarColor(plugin.getConfigManager().getDawnBossBarColor());
        BarStyle style = parseBarStyle(plugin.getConfigManager().getDawnBossBarStyle());

        BossBar bossBar = Bukkit.createBossBar(title, color, style);
        for (Player player : world.getPlayers()) {
            if (!isNpc(player)) {
                bossBar.addPlayer(player);
            }
        }

        bossBar.setProgress(0.0);
        bossBar.setVisible(true);
        animationBossBars.put(world.getUID(), bossBar);
    }

    private BarColor parseBarColor(String value) {
        if (value == null || value.isBlank()) {
            return BarColor.YELLOW;
        }
        try {
            return BarColor.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException ignored) {
            plugin.getLogger().warning("Invalid dawn boss bar color '" + value + "', using YELLOW");
            return BarColor.YELLOW;
        }
    }

    private BarStyle parseBarStyle(String value) {
        if (value == null || value.isBlank()) {
            return BarStyle.SOLID;
        }
        try {
            return BarStyle.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException ignored) {
            plugin.getLogger().warning("Invalid dawn boss bar style '" + value + "', using SOLID");
            return BarStyle.SOLID;
        }
    }

    private void sendAnimationTitle(World world, String messageKey) {
        if (!plugin.getConfigManager().areTitlesEnabled()) {
            return;
        }

        for (Player player : world.getPlayers()) {
            if (isNpc(player)) {
                continue;
            }
            plugin.getPlatformAdapter().runTaskLaterForPlayer(player, p -> {
                if (p.isOnline() && p.getWorld().equals(world)) {
                    plugin.getMessageManager().sendTitle(p, messageKey + "-title", messageKey + "-subtitle", 10, 40, 10);
                }
            }, 1L);
        }
    }

    private void playDawnSound(World world, String soundName) {
        Sound sound = SoundResolver.resolve(soundName);
        if (sound == null) {
            sound = SoundResolver.resolveKey("minecraft:block.amethyst_block.chime");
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
                    p.playSound(p.getLocation(), finalSound, 0.6f, 1.1f);
                }
            }, 1L);
        }
    }

    private void finalizeDawnAnimation(World world, long endFullTime, Runnable onComplete) {
        stopDawnAnimation(world);

        try {
            world.setFullTime(endFullTime);

            if (plugin.getConfigManager().shouldClearWeather()) {
                world.setStorm(false);
                world.setThundering(false);
            }
        } catch (Exception e) {
            if (plugin.getConfigManager().isDebugMode()) {
                plugin.getLogger().warning("Error finalizing dawn animation world operations: " + e.getMessage());
            }
        }

        if (onComplete != null) {
            try {
                onComplete.run();
            } catch (Exception e) {
                plugin.getLogger().warning("Error running dawn animation completion callback: " + e.getMessage());
            }
        }

        try {
            if (plugin.getConfigManager().isDawnTitleEnabled() && plugin.getConfigManager().areTitlesEnabled()) {
                sendAnimationTitle(world, "dawn-animation-complete");
            }

            if (plugin.getConfigManager().areSoundsEnabled()) {
                playDawnSound(world, plugin.getConfigManager().getDawnFinalSound());
            }

            plugin.getMessageManager().sendWorldMessage(world, "dawn-animation-complete");

            if (plugin.getConfigManager().isDebugMode()) {
                plugin.getLogger().info("Dawn animation completed for world: " + WorldIdentity.key(world));
            }
        } catch (Exception e) {
            if (plugin.getConfigManager().isDebugMode()) {
                plugin.getLogger().warning("Error sending dawn animation completion effects: " + e.getMessage());
            }
        }
    }

    private boolean isNight(World world) {
        long time = world.getTime();
        return time >= 12542 && time <= 23459;
    }

    private boolean isNpc(Player player) {
        return plugin.getHooksManager() != null && plugin.getHooksManager().isNpc(player);
    }

    public void stopDawnAnimation(World world) {
        synchronized (animationLock) {
            BukkitTask task = activeAnimations.remove(world.getUID());
            if (task != null && !task.isCancelled()) {
                task.cancel();
            }

            BossBar bossBar = animationBossBars.remove(world.getUID());
            if (bossBar != null) {
                bossBar.removeAll();
            }
        }
    }

    public boolean isAnimating(World world) {
        synchronized (animationLock) {
            return activeAnimations.containsKey(world.getUID());
        }
    }

    public void cleanup() {
        synchronized (animationLock) {
            for (BukkitTask task : activeAnimations.values()) {
                if (!task.isCancelled()) {
                    task.cancel();
                }
            }

            for (BossBar bossBar : animationBossBars.values()) {
                bossBar.removeAll();
            }

            activeAnimations.clear();
            animationBossBars.clear();
        }
    }

    public void handlePlayerJoin(Player player) {
        if (isNpc(player)) {
            return;
        }
        World world = player.getWorld();

        BossBar bossBar = animationBossBars.get(world.getUID());
        if (bossBar != null) {
            plugin.getPlatformAdapter().runTaskLater(() -> {
                if (player.isOnline() && player.getWorld().equals(world)) {
                    bossBar.addPlayer(player);
                }
            }, 1L);
        }
    }

    public void handlePlayerQuit() {
        // Boss bars automatically remove players when they disconnect
    }
}
