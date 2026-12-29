package com.github.k1ritoz.vote2Sleep.managers;

import com.github.k1ritoz.vote2Sleep.Vote2Sleep;
import com.github.k1ritoz.vote2Sleep.api.events.*;
import com.github.k1ritoz.vote2Sleep.data.SleepVote;
import com.github.k1ritoz.vote2Sleep.data.WorldData;
import com.github.k1ritoz.vote2Sleep.utils.DawnAnimationMath;
import com.github.k1ritoz.vote2Sleep.utils.WorldIdentity;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

public class SleepVoteManager {

    private final Vote2Sleep plugin;
    private final Map<UUID, WorldData> worldDataMap;
    private final Map<UUID, BossBar> worldBossBars;
    private final Map<UUID, BukkitTask> skipTasks;
    private final Map<UUID, BukkitTask> voteTimeoutTasks;
    private final Map<UUID, BukkitTask> nightCheckTasks;
    private final Map<UUID, Long> lastVoteTimes;

    public SleepVoteManager(Vote2Sleep plugin) {
        this.plugin = plugin;
        this.worldDataMap = new ConcurrentHashMap<>();
        this.worldBossBars = new ConcurrentHashMap<>();
        this.skipTasks = new ConcurrentHashMap<>();
        this.voteTimeoutTasks = new ConcurrentHashMap<>();
        this.nightCheckTasks = new ConcurrentHashMap<>();
        this.lastVoteTimes = new ConcurrentHashMap<>();
    }

    /**
     * Starts sleep vote from command (/sleep) - allows voting even if bed interaction is disabled
     */
    public void startSleepVote(Player player) {
        startSleepVoteInternal(player);
    }

    /**
     * Starts sleep vote from bed interaction - respects bed-interaction config
     */
    public void startSleepVoteFromBed(Player player) {
        // Check if bed interaction is enabled
        if (!plugin.getConfigManager().isBedInteractionEnabled()) {
            plugin.getMessageManager().sendMessage(player, "bed-interaction-disabled");
            return;
        }

        startSleepVoteInternal(player);
    }

    /**
     * Internal method for processing sleep votes
     */
    private void startSleepVoteInternal(Player player) {
        if (plugin.getHooksManager() != null && !plugin.getHooksManager().isNpc(player)) {
            plugin.getHooksManager().recordPlayerActivity(player);
        }

        World world = player.getWorld();

        // Check if world is enabled
        if (!plugin.getConfigManager().isWorldEnabled(world)) {
            plugin.getMessageManager().sendMessage(player, "world-not-enabled");
            return;
        }

        // Check if dawn animation is active
        if (plugin.getDawnAnimationManager().isAnimating(world)) {
            plugin.getMessageManager().sendMessage(player, "dawn-animation-active");
            return;
        }

        // Check if player is exempt by rule (NPC, gamemode, permission) BEFORE AFK check
        if (isExemptByRule(player)) {
            plugin.getMessageManager().sendMessage(player, "player-exempt");
            return;
        }

        // Check if player is AFK
        if (isAfkVotingBlocked(player)) {
            plugin.getMessageManager().sendMessage(player, "player-afk");
            return;
        }

        // Check if sleeping is possible
        if (!canSleep(world)) {
            plugin.getMessageManager().sendMessage(player, "cannot-sleep-now");
            return;
        }

        WorldData worldData = getOrCreateWorldData(world);

        // Check if player already voted
        if (worldData.hasPlayerVoted(player.getUniqueId())) {
            plugin.getMessageManager().sendMessage(player, "already-voted");
            return;
        }

        // Enforce vote cooldown to prevent spam (does not block removing a vote)
        int cooldownSeconds = plugin.getConfigManager().getVoteCooldownSeconds();
        if (cooldownSeconds > 0) {
            long cooldownMs = cooldownSeconds * 1000L;
            long now = System.currentTimeMillis();
            Long lastVote = lastVoteTimes.get(player.getUniqueId());
            if (lastVote != null && now - lastVote < cooldownMs) {
                long remainingSeconds = (long) Math.ceil((cooldownMs - (now - lastVote)) / 1000.0);
                plugin.getMessageManager().sendMessage(player, "vote-cooldown",
                        Map.of("seconds", String.valueOf(remainingSeconds)));
                return;
            }
        }

        // Create sleep vote
        SleepVote vote = new SleepVote(
                player.getUniqueId(),
                player.getName(),
                LocalDateTime.now(),
                player.getLocation()
        );

        // Fire pre-vote event
        PreSleepVoteEvent preEvent = new PreSleepVoteEvent(player, world, vote);
        Bukkit.getPluginManager().callEvent(preEvent);

        if (preEvent.isCancelled()) {
            return;
        }

        // Add vote and record cooldown timestamp
        worldData.addVote(vote);
        lastVoteTimes.put(player.getUniqueId(), System.currentTimeMillis());

        // Fire public SleepVoteEvent
        SleepVoteEvent voteEvent = new SleepVoteEvent(player, world, vote, getCurrentVotes(world));
        Bukkit.getPluginManager().callEvent(voteEvent);

        // Update displays
        updateBossBar(world);
        sendVoteMessage(world);
        playVoteEffects(world, player);

        // Check if vote requirements are met (do NOT reset an already-running skip countdown)
        if (skipTasks.containsKey(world.getUID())) {
            if (plugin.getConfigManager().isDebugMode()) {
                plugin.getLogger().info("Skip countdown already running in world " + WorldIdentity.key(world) +
                        ", additional vote from " + player.getName() + " will not reset it");
            }
        } else if (areRequirementsMet(world)) {
            scheduleNightSkip(world);
        } else {
            scheduleVoteTimeout(world);
            scheduleNightCheckTask(world);
        }
    }

    public void removeSleepVote(Player player) {
        removeVoteFromWorld(player, player.getWorld(), true);
    }

    public void unvotePlayer(Player player) {
        World world = player.getWorld();
        WorldData worldData = worldDataMap.get(world.getUID());
        if (worldData == null || !worldData.hasPlayerVoted(player.getUniqueId())) {
            plugin.getMessageManager().sendMessage(player, "not-voted");
            return;
        }
        removeVoteFromWorld(player, world, true);
    }

    private void removeVoteFromWorld(Player player, World world, boolean notifyPlayer) {
        WorldData worldData = worldDataMap.get(world.getUID());

        if (worldData == null || !worldData.hasPlayerVoted(player.getUniqueId())) {
            return;
        }

        if (plugin.getDawnAnimationManager().isAnimating(world)) {
            if (notifyPlayer) {
                plugin.getMessageManager().sendMessage(player, "dawn-animation-active");
            }
            return;
        }

        SleepVote vote = worldData.getVote(player.getUniqueId());
        if (vote == null) {
            return;
        }

        worldData.removeVote(player.getUniqueId());

        SleepVoteRemovedEvent event = new SleepVoteRemovedEvent(player, world, vote);
        Bukkit.getPluginManager().callEvent(event);

        handleVoteCountChangedAfterRemoval(world, worldData);

        if (notifyPlayer) {
            plugin.getMessageManager().sendMessage(player, "vote-removed");
        }
    }

    private void handleVoteCountChangedAfterRemoval(World world, WorldData worldData) {
        if (worldData.isEmpty()) {
            clearVotes(world);
            return;
        }

        updateBossBar(world);

        if (!areRequirementsMet(world)) {
            cancelSkipTask(world);
            scheduleVoteMaintenance(world);
        }
    }

    private void scheduleVoteMaintenance(World world) {
        WorldData worldData = worldDataMap.get(world.getUID());
        if (worldData == null || worldData.isEmpty()) {
            return;
        }

        scheduleVoteTimeout(world);
        scheduleNightCheckTask(world);
    }

    /**
     * Schedules a task to detect when night ends naturally (preventing boss bar stuck bug)
     */
    private void scheduleNightCheckTask(World world) {
        cancelNightCheckTask(world);

        // Check every second if night has ended
        BukkitTask task = plugin.getPlatformAdapter().runTaskTimerForWorld(world, (w) -> {
            // If world is no longer enabled, cancel the task
            if (!plugin.getConfigManager().isWorldEnabled(w)) {
                cancelNightCheckTask(w);
                return;
            }

            WorldData worldData = worldDataMap.get(w.getUID());
            if (worldData == null || worldData.isEmpty()) {
                cancelNightCheckTask(w);
                return;
            }

            // Check if night has ended naturally
            if (!canSleep(w)) {
                // Night/storm has ended naturally, clear all votes and boss bar
                clearVotes(w);
                if (plugin.getConfigManager().isDebugMode()) {
                    plugin.getLogger().info("Natural night/storm end detected in world " + WorldIdentity.key(w) + ", clearing votes");
                }
                return;
            }

            // Re-evaluate vote threshold in case AFK state or exemptions changed
            reevaluateVotes(w);
        }, 20L, 20L); // Check every second

        nightCheckTasks.put(world.getUID(), task);
    }

    private void scheduleNightSkip(World world) {
        // Cancel existing tasks
        cancelSkipTask(world);
        cancelVoteTimeoutTask(world);
        cancelNightCheckTask(world);

        int delay = plugin.getConfigManager().getSkipDelaySeconds() * 20;

        // Use global scheduler for the countdown, but world operations will use region scheduler
        BukkitTask task = plugin.getPlatformAdapter().runTaskLater(() -> {
            try {
                // Verify night/storm is still active before executing skip
                if (!canSleep(world)) {
                    clearVotes(world);
                    return;
                }

                // Final check before executing skip
                if (areRequirementsMet(world)) {
                    executeNightSkip(world);
                } else if (getCurrentVotes(world) == 0) {
                    clearVotes(world);
                } else {
                    scheduleVoteMaintenance(world);
                }
            } finally {
                skipTasks.remove(world.getUID());
            }
        }, delay);

        skipTasks.put(world.getUID(), task);

        // Send countdown message using global scheduler
        plugin.getPlatformAdapter().runTaskLater(() -> {
            boolean night = isNight(world);

            String skipKey = night ? "skip-countdown" : "storm-skip-countdown";

            plugin.getMessageManager().sendWorldMessage(world, skipKey,
                    Map.of("seconds", String.valueOf(plugin.getConfigManager().getSkipDelaySeconds())));
        }, 1L);
    }

    private void scheduleVoteTimeout(World world) {
        cancelVoteTimeoutTask(world);

        int timeout = plugin.getConfigManager().getVoteTimeoutSeconds() * 20;

        // Use global scheduler for world operations
        BukkitTask task = plugin.getPlatformAdapter().runTaskLater(() -> {
            // Check if votes still exist before clearing
            WorldData worldData = worldDataMap.get(world.getUID());
            if (worldData != null && !worldData.isEmpty()) {
                clearVotes(world);
                plugin.getMessageManager().sendWorldMessage(world, "vote-timeout");
            }
        }, timeout);

        voteTimeoutTasks.put(world.getUID(), task);
    }

    /**
     * Executes night skip with optional dawn animation
     */
    private void executeNightSkip(World world) {
        if (!canSleep(world)) {
            clearVotes(world);
            return;
        }
        if (!areRequirementsMet(world)) {
            return;
        }

        WorldData worldData = worldDataMap.get(world.getUID());
        if (worldData == null) return;

        List<SleepVote> votes = getEligibleVotes(world, worldData);
        if (votes.isEmpty()) {
            clearVotes(world);
            return;
        }

        // Fire pre-skip event
        PreNightSkipEvent preEvent = new PreNightSkipEvent(world, votes);
        Bukkit.getPluginManager().callEvent(preEvent);

        if (preEvent.isCancelled()) {
            scheduleVoteMaintenance(world);
            return;
        }

        // Check if we should start dawn animation (only for night skip)
        boolean isNightTime = isNight(world);
        boolean shouldAnimate = plugin.getConfigManager().isDawnAnimationEnabled() &&
                isNightTime &&
                plugin.getConfigManager().isNightSkipAllowed();

        if (shouldAnimate) {
            if (plugin.getConfigManager().isDebugMode()) {
                plugin.getLogger().info("Starting dawn animation for night skip in world: " + WorldIdentity.key(world));
            }

            // Clear vote state and boss bar before starting the dawn animation
            clearVotes(world);

            // Start smooth tick-by-tick dawn animation; run skip actions & event on completion
            plugin.getDawnAnimationManager().startDawnAnimation(world, () -> {
                performSkipActions(world, votes, false);

                NightSkipEvent skipEvent = new NightSkipEvent(world, votes);
                Bukkit.getPluginManager().callEvent(skipEvent);
            });
        } else {
            if (plugin.getConfigManager().isDebugMode()) {
                plugin.getLogger().info("Performing immediate skip actions (no animation) for world: " + WorldIdentity.key(world));
            }

            // Clear votes and update displays
            clearVotes(world);

            // Immediately perform skip actions if animation is disabled or it's storm skip
            performSkipActions(world, votes, true);

            // Fire post-skip event immediately
            NightSkipEvent skipEvent = new NightSkipEvent(world, votes);
            Bukkit.getPluginManager().callEvent(skipEvent);
        }

        // Save statistics if enabled
        if (plugin.getConfigManager().isDatabaseEnabled()) {
            plugin.getDatabaseManager().saveSkipEvent(world, votes);
        }
    }

    /**
     * Performs the actual skip actions (world operations, player effects, messages)
     */
    private void performSkipActions(World world, List<SleepVote> votes, boolean shouldSetTime) {
        boolean wasNight = shouldSetTime && isNight(world);
        long targetTimeOfDay = plugin.getConfigManager().getDawnTargetTime();

        // WORLD OPERATIONS - For Folia, setFullTime() and weather must use GLOBAL scheduler
        plugin.getPlatformAdapter().runTaskLaterForWorld(world, (w) -> {
            try {
                if (shouldSetTime && isNight(w) && plugin.getConfigManager().isNightSkipAllowed()) {
                    long nextMorning = DawnAnimationMath.computeNextMorningFullTime(w.getFullTime(), targetTimeOfDay);
                    w.setFullTime(nextMorning);
                }

                if (plugin.getConfigManager().shouldClearWeather()) {
                    w.setStorm(false);
                    w.setThundering(false);
                }
            } catch (Exception e) {
                plugin.getLogger().log(Level.WARNING, "Error performing world skip actions", e);
            }
        }, 1L);

        // PLAYER OPERATIONS - each player needs its own entity task for Folia
        for (SleepVote vote : votes) {
            Player player = Bukkit.getPlayer(vote.getPlayerUUID());
            if (player != null && player.isOnline()) {
                plugin.getPlatformAdapter().runTaskLaterForPlayer(player, (p) -> {
                    try {
                        if (plugin.getConfigManager().shouldResetStatistics()) {
                            try {
                                p.setStatistic(Statistic.TIME_SINCE_REST, 0);
                            } catch (Exception e) {
                                // Silent fail for unsupported environments
                            }
                        }

                        if (plugin.getConfigManager().shouldHealPlayers()) {
                            p.setHealth(getMaxHealth(p));
                        }
                        if (plugin.getConfigManager().shouldFeedPlayers()) {
                            p.setFoodLevel(20);
                            p.setSaturation(20.0f);
                        }
                    } catch (Exception e) {
                        plugin.getLogger().log(Level.WARNING, "Error performing player actions for " + p.getName(), e);
                    }
                }, 2L);
            }
        }

        // MESSAGES & EFFECTS (only if animation is disabled or it's storm skip)
        if (shouldSetTime) {
            plugin.getPlatformAdapter().runTaskLater(() -> {
                try {
                    if (wasNight) {
                        plugin.getMessageManager().sendWorldMessage(world, "night-skipped");
                    } else {
                        plugin.getMessageManager().sendWorldMessage(world, "storm-skipped");
                    }
                } catch (Exception e) {
                    plugin.getLogger().log(Level.WARNING, "Error sending skip messages", e);
                }
            }, 3L);

            plugin.getPlatformAdapter().runTaskLater(() -> {
                try {
                    plugin.getEffectsManager().playSkipEffects(world, votes, wasNight);
                } catch (Exception e) {
                    plugin.getLogger().log(Level.WARNING, "Error playing skip effects", e);
                }
            }, 4L);
        }
    }

    // Utility methods
    private WorldData getOrCreateWorldData(World world) {
        return worldDataMap.computeIfAbsent(world.getUID(), ignored -> new WorldData(world));
    }

    public List<Player> getRealPlayers(World world) {
        return world.getPlayers().stream()
                .filter(p -> plugin.getHooksManager() == null || !plugin.getHooksManager().isNpc(p))
                .toList();
    }

    public List<Player> getVisibleRealPlayers(World world) {
        return world.getPlayers().stream()
                .filter(p -> plugin.getHooksManager() == null ||
                        (!plugin.getHooksManager().isNpc(p) && !plugin.getHooksManager().isVanished(p)))
                .toList();
    }

    public boolean isExemptByRule(Player player) {
        if (plugin.getHooksManager() != null &&
                (plugin.getHooksManager().isNpc(player) || plugin.getHooksManager().isVanished(player))) {
            return true;
        }

        // Check game mode exemptions
        String gameMode = player.getGameMode().name();
        if (plugin.getConfigManager().getExemptGameModes().contains(gameMode)) {
            return true;
        }

        // Check permission exemptions
        for (String permission : plugin.getConfigManager().getExemptPermissions()) {
            if (player.hasPermission(permission)) {
                return true;
            }
        }

        return false;
    }

    public boolean isPlayerExempt(Player player) {
        return isExemptByRule(player) || isAfkExcluded(player);
    }

    public boolean isPlayerAfk(Player player) {
        return plugin.getHooksManager() != null && plugin.getHooksManager().isPlayerAfk(player);
    }

    private boolean isAfkExcluded(Player player) {
        return plugin.getConfigManager().isAfkDetectionEnabled() && isPlayerAfk(player);
    }

    private boolean isAfkVotingBlocked(Player player) {
        return plugin.getConfigManager().shouldPreventAfkVoting() && isAfkExcluded(player);
    }

    public boolean canSleep(World world) {
        boolean isNight = isNight(world);
        boolean isStormy = world.hasStorm() || world.isThundering();

        return (isNight && plugin.getConfigManager().isNightSkipAllowed()) ||
                (isStormy && plugin.getConfigManager().isStormSkipAllowed());
    }

    private boolean isNight(World world) {
        long time = world.getTime();
        return time >= 12542 && time <= 23459;
    }

    private boolean areRequirementsMet(World world) {
        WorldData worldData = worldDataMap.get(world.getUID());
        if (worldData == null) return false;

        int currentVotes = getCurrentVotes(world);
        int requiredVotes = getRequiredVotes(world);

        return requiredVotes > 0 && currentVotes >= requiredVotes;
    }

    public void reevaluateVotes(World world) {
        if (world == null) {
            return;
        }

        if (plugin.getDawnAnimationManager() != null && plugin.getDawnAnimationManager().isAnimating(world)) {
            return;
        }

        WorldData worldData = worldDataMap.get(world.getUID());
        if (worldData == null || worldData.isEmpty()) {
            updateBossBar(world);
            return;
        }

        int currentVotes = getCurrentVotes(world);
        if (currentVotes == 0) {
            clearVotes(world);
            return;
        }

        updateBossBar(world);

        if (areRequirementsMet(world)) {
            if (!skipTasks.containsKey(world.getUID())) {
                scheduleNightSkip(world);
            }
        } else if (skipTasks.containsKey(world.getUID())) {
            cancelSkipTask(world);
            scheduleVoteMaintenance(world);
        }
    }

    public int getEligiblePlayerCount(World world) {
        return (int) getRealPlayers(world).stream()
                .filter(p -> !isPlayerExempt(p))
                .count();
    }

    private void updateBossBar(World world) {
        if (!plugin.getConfigManager().isBossBarEnabled()) {
            // If BossBar was disabled during reload, remove the existing one
            BossBar existingBar = worldBossBars.remove(world.getUID());
            if (existingBar != null) {
                try {
                    existingBar.removeAll();
                } catch (Exception e) {
                    if (plugin.getConfigManager().isDebugMode()) {
                        plugin.getLogger().warning("Error removing disabled BossBar: " + e.getMessage());
                    }
                }
            }
            return;
        }

        BossBar bossBar = worldBossBars.get(world.getUID());

        // Determine if we need to recreate the BossBar
        boolean needsRecreation = false;

        if (bossBar == null) {
            needsRecreation = true;
        } else {
            // Check if configuration has changed
            try {
                BarColor currentColor = bossBar.getColor();
                BarStyle currentStyle = bossBar.getStyle();

                BarColor configColor = BarColor.valueOf(plugin.getConfigManager().getBossBarColor());
                BarStyle configStyle = BarStyle.valueOf(plugin.getConfigManager().getBossBarStyle());

                // If color or style differ, mark for recreation
                if (currentColor != configColor || currentStyle != configStyle) {
                    needsRecreation = true;
                    if (plugin.getConfigManager().isDebugMode()) {
                        plugin.getLogger().info("BossBar settings changed after reload, recreating for world " + WorldIdentity.key(world));
                    }
                }

                // Validate existing BossBar by accessing its properties
                bossBar.getTitle();
                bossBar.getProgress();
                bossBar.isVisible();

            } catch (IllegalArgumentException e) {
                // Invalid configuration values
                if (plugin.getConfigManager().isDebugMode()) {
                    plugin.getLogger().warning("Invalid BossBar configuration detected, using defaults: " + e.getMessage());
                }
                needsRecreation = true;
            } catch (Exception e) {
                // Corrupted BossBar instance
                if (plugin.getConfigManager().isDebugMode()) {
                    plugin.getLogger().warning("BossBar corrupted for world " + WorldIdentity.key(world) + ", recreating: " + e.getMessage());
                }
                needsRecreation = true;
            }
        }

        if (needsRecreation) {
            // Safely remove old BossBar if it exists
            if (bossBar != null) {
                try {
                    bossBar.removeAll();
                } catch (Exception ignored) {}
                worldBossBars.remove(world.getUID());
            }

            try {
                // Create new BossBar with validated config
                BarColor barColor;
                BarStyle barStyle;

                try {
                    barColor = BarColor.valueOf(plugin.getConfigManager().getBossBarColor());
                } catch (Exception e) {
                    plugin.getLogger().warning("Invalid boss bar color, using default BLUE");
                    barColor = BarColor.BLUE;
                }

                try {
                    barStyle = BarStyle.valueOf(plugin.getConfigManager().getBossBarStyle());
                } catch (Exception e) {
                    plugin.getLogger().warning("Invalid boss bar style, using default SOLID");
                    barStyle = BarStyle.SOLID;
                }

                bossBar = Bukkit.createBossBar("", barColor, barStyle);
                worldBossBars.put(world.getUID(), bossBar);

                if (plugin.getConfigManager().isDebugMode()) {
                    plugin.getLogger().info("Created new BossBar for world " + WorldIdentity.key(world));
                }
            } catch (Exception e) {
                plugin.getLogger().severe("Failed to create BossBar for world " + WorldIdentity.key(world) + ": " + e.getMessage());
                return;
            }
        }

        WorldData worldData = worldDataMap.get(world.getUID());

        if (worldData == null || worldData.getVotes().isEmpty()) {
            // Hide BossBar if no votes
            try {
                bossBar.setVisible(false);
                bossBar.removeAll();
            } catch (Exception e) {
                if (plugin.getConfigManager().isDebugMode()) {
                    plugin.getLogger().warning("Error hiding BossBar: " + e.getMessage());
                }
            }
        } else {
            int currentVotes = getCurrentVotes(world);
            int requiredVotes = getRequiredVotes(world);
            if (currentVotes <= 0 || requiredVotes <= 0) {
                try {
                    bossBar.setVisible(false);
                    bossBar.removeAll();
                } catch (Exception e) {
                    if (plugin.getConfigManager().isDebugMode()) {
                        plugin.getLogger().warning("Error hiding BossBar: " + e.getMessage());
                    }
                }
                return;
            }

            try {
                String title = plugin.getMessageManager().getBossBarTitle(currentVotes, requiredVotes);
                bossBar.setTitle(title);
                bossBar.setProgress(Math.min((double) currentVotes / requiredVotes, 1.0));
                bossBar.setVisible(true);

                // Synchronize players in BossBar with real (non-NPC) world players
                Set<Player> bossBarPlayers = new HashSet<>(bossBar.getPlayers());
                Set<Player> worldPlayers = new HashSet<>(getRealPlayers(world));

                // Add missing players
                for (Player player : worldPlayers) {
                    if (!bossBarPlayers.contains(player)) {
                        try {
                            bossBar.addPlayer(player);
                            if (plugin.getConfigManager().isDebugMode()) {
                                plugin.getLogger().info("Added missing player " + player.getName() + " to BossBar");
                            }
                        } catch (Exception e) {
                            if (plugin.getConfigManager().isDebugMode()) {
                                plugin.getLogger().warning("Failed to add player " + player.getName() + " to BossBar: " + e.getMessage());
                            }
                        }
                    }
                }

                // Remove players no longer in the world
                for (Player player : bossBarPlayers) {
                    if (!worldPlayers.contains(player)) {
                        try {
                            bossBar.removePlayer(player);
                            if (plugin.getConfigManager().isDebugMode()) {
                                plugin.getLogger().info("Removed player " + player.getName() + " from BossBar (not in world)");
                            }
                        } catch (Exception e) {
                            if (plugin.getConfigManager().isDebugMode()) {
                                plugin.getLogger().warning("Failed to remove player " + player.getName() + " from BossBar: " + e.getMessage());
                            }
                        }
                    }
                }

            } catch (Exception e) {
                plugin.getLogger().warning("Error updating BossBar for world " + WorldIdentity.key(world) + ": " + e.getMessage());

                // On repeated errors, remove corrupted BossBar
                worldBossBars.remove(world.getUID());
                try {
                    bossBar.removeAll();
                } catch (Exception ignored) {}
            }
        }
    }

    /**
     * Specific method to synchronize BossBars after config reload
     */
    public void synchronizeBossBarSettings() {
        if (plugin.getConfigManager().isDebugMode()) {
            plugin.getLogger().info("Synchronizing BossBar settings after configuration reload...");
        }

        // Update all existing BossBars
        for (UUID worldUUID : new HashSet<>(worldBossBars.keySet())) {
            World world = Bukkit.getWorld(worldUUID);
            if (world != null) {
                updateBossBar(world);
            } else {
                // World no longer exists, remove BossBar
                BossBar bossBar = worldBossBars.remove(worldUUID);
                if (bossBar != null) {
                    try {
                        bossBar.removeAll();
                    } catch (Exception ignored) {}
                }
            }
        }

        if (plugin.getConfigManager().isDebugMode()) {
            plugin.getLogger().info("BossBar synchronization completed");
        }
    }

    private void sendVoteMessage(World world) {
        WorldData worldData = worldDataMap.get(world.getUID());
        if (worldData == null) return;

        int currentVotes = getCurrentVotes(world);
        int requiredVotes = getRequiredVotes(world);
        if (currentVotes <= 0 || requiredVotes <= 0) {
            return;
        }

        Map<String, String> placeholders = Map.of(
                "current", String.valueOf(currentVotes),
                "required", String.valueOf(requiredVotes),
                "remaining", String.valueOf(Math.max(0, requiredVotes - currentVotes))
        );

        if (!plugin.getConfigManager().isClickableVoteMessageEnabled()) {
            plugin.getMessageManager().sendWorldMessage(world, "vote-cast", placeholders);
            return;
        }

        for (Player player : getRealPlayers(world)) {
            if (!worldData.hasPlayerVoted(player.getUniqueId()) && !isExemptByRule(player)) {
                plugin.getMessageManager().sendClickableMessage(
                        player, "vote-cast", placeholders, "/sleep", "vote-cast-hover");
            } else {
                plugin.getMessageManager().sendMessage(player, "vote-cast", placeholders);
            }
        }
    }

    private void playVoteEffects(World world, Player voter) {
        // Use the effects manager
        plugin.getEffectsManager().playVoteEffects(world, voter);

        // Send action bar to all players in the world showing who voted
        if (plugin.getConfigManager().isActionBarEnabled()) {
            WorldData worldData = worldDataMap.get(world.getUID());
            if (worldData == null) return;

            int currentVotes = getCurrentVotes(world);
            int requiredVotes = getRequiredVotes(world);
            if (currentVotes <= 0 || requiredVotes <= 0) {
                return;
            }

            for (Player player : getRealPlayers(world)) {
                plugin.getMessageManager().sendActionBar(player, "vote-cast-actionbar",
                        Map.of("player", voter.getName(),
                                "current", String.valueOf(currentVotes),
                                "required", String.valueOf(requiredVotes),
                                "remaining", String.valueOf(requiredVotes - currentVotes)));
            }
        }
    }

    public void clearVotes(World world) {
        worldDataMap.remove(world.getUID());
        updateBossBar(world);
        cancelSkipTask(world);
        cancelVoteTimeoutTask(world);
        cancelNightCheckTask(world);
    }

    public void unloadWorld(World world) {
        if (world == null) {
            return;
        }
        clearVotes(world);
        BossBar bossBar = worldBossBars.remove(world.getUID());
        if (bossBar != null) {
            try {
                bossBar.removeAll();
            } catch (Exception ignored) {
                // Ignore boss bar cleanup error on unloaded world
            }
        }
    }

    private void cancelSkipTask(World world) {
        BukkitTask task = skipTasks.remove(world.getUID());
        if (task != null && !task.isCancelled()) {
            task.cancel();
        }
    }

    private void cancelVoteTimeoutTask(World world) {
        BukkitTask task = voteTimeoutTasks.remove(world.getUID());
        if (task != null && !task.isCancelled()) {
            task.cancel();
        }
    }

    private void cancelNightCheckTask(World world) {
        BukkitTask task = nightCheckTasks.remove(world.getUID());
        if (task != null && !task.isCancelled()) {
            task.cancel();
        }
    }

    // Public getters for API
    public WorldData getWorldData(World world) {
        return worldDataMap.get(world.getUID());
    }

    public boolean hasPlayerVoted(Player player) {
        WorldData data = worldDataMap.get(player.getWorld().getUID());
        return data != null && data.hasPlayerVoted(player.getUniqueId());
    }

    public int getCurrentVotes(World world) {
        WorldData data = worldDataMap.get(world.getUID());
        return data != null ? getEligibleVotes(world, data).size() : 0;
    }

    private List<SleepVote> getEligibleVotes(World world, WorldData worldData) {
        List<SleepVote> votes = new ArrayList<>();

        for (SleepVote vote : worldData.getVotes().values()) {
            Player voter = Bukkit.getPlayer(vote.getPlayerUUID());
            if (voter != null && voter.isOnline() && voter.getWorld().equals(world) && !isPlayerExempt(voter)) {
                votes.add(vote);
            }
        }

        return votes;
    }

    public int getRequiredVotes(World world) {
        int onlinePlayers = getEligiblePlayerCount(world);
        if (onlinePlayers <= 0) {
            return 0;
        }

        double percentage = plugin.getConfigManager().getVotePercentage(world);
        int required = (int) Math.ceil(onlinePlayers * percentage);

        int minimum = plugin.getConfigManager().getMinimumPlayers();
        int maximum = plugin.getConfigManager().getMaximumPlayers();

        required = Math.max(required, minimum);
        if (maximum > 0) {
            required = Math.min(required, maximum);
        }

        return Math.max(1, Math.min(required, onlinePlayers));
    }

    public void forceSkip(World world, Player initiator) {
        forceSkip(world, (CommandSender) initiator);
    }

    public void forceSkip(World world, CommandSender initiator) {
        if (!plugin.getConfigManager().isWorldEnabled(world)) {
            plugin.getMessageManager().sendMessage(initiator, "world-not-enabled");
            return;
        }

        if (plugin.getDawnAnimationManager().isAnimating(world)) {
            plugin.getMessageManager().sendMessage(initiator, "dawn-animation-active");
            return;
        }

        if (!canSleep(world)) {
            plugin.getMessageManager().sendMessage(initiator, "cannot-sleep-now");
            return;
        }

        // Clear any existing votes before forcing skip
        clearVotes(world);

        UUID initiatorUuid = initiator instanceof Player p ? p.getUniqueId() : new UUID(0L, 0L);
        Location initiatorLoc = initiator instanceof Player p ? p.getLocation() : world.getSpawnLocation();
        List<SleepVote> fakeVotes = List.of(new SleepVote(
                initiatorUuid,
                initiator.getName(),
                LocalDateTime.now(),
                initiatorLoc
        ));

        boolean shouldAnimate = plugin.getConfigManager().isDawnAnimationEnabled() &&
                isNight(world) &&
                plugin.getConfigManager().isNightSkipAllowed();

        if (shouldAnimate) {
            plugin.getDawnAnimationManager().startDawnAnimation(world, () -> {
                performSkipActions(world, fakeVotes, false);
                Bukkit.getPluginManager().callEvent(new NightSkipEvent(world, fakeVotes));
            });
        } else {
            performSkipActions(world, fakeVotes, true);
            Bukkit.getPluginManager().callEvent(new NightSkipEvent(world, fakeVotes));
        }

        if (plugin.getConfigManager().isDatabaseEnabled()) {
            plugin.getDatabaseManager().saveSkipEvent(world, fakeVotes);
        }

        plugin.getMessageManager().sendWorldMessage(world, "force-skip-by-admin",
                Map.of("admin", initiator.getName()));
    }

    /**
     * Event handlers for player connections and world changes
     */
    public void handlePlayerJoin(Player player) {
        if (plugin.getHooksManager() != null && plugin.getHooksManager().isNpc(player)) {
            return;
        }
        World world = player.getWorld();

        plugin.getPlatformAdapter().runTaskLater(() -> {
            if (!player.isOnline()) {
                return;
            }
            reevaluateVotes(world);
            addPlayerToBossBar(world, player);

            if (plugin.getDawnAnimationManager() != null) {
                plugin.getDawnAnimationManager().handlePlayerJoin(player);
            }
        }, 20L);
    }

    /**
     * Handles player quitting from the server
     */
    public void handlePlayerQuit(Player player) {
        lastVoteTimes.remove(player.getUniqueId());
        World world = player.getWorld();
        removeVoteFromWorld(player, world, false);

        // Re-evaluate after 1 tick so world.getPlayers() no longer includes the quitting player
        plugin.getPlatformAdapter().runTaskLater(() -> reevaluateVotes(world), 1L);

        // Handle dawn animation player quit
        if (plugin.getDawnAnimationManager() != null) {
            plugin.getDawnAnimationManager().handlePlayerQuit();
        }
    }

    /**
     * Handles player changing worlds
     */
    public void handlePlayerChangeWorld(Player player, World fromWorld, World toWorld) {
        if (plugin.getHooksManager() != null && plugin.getHooksManager().isNpc(player)) {
            return;
        }
        removeVoteFromWorld(player, fromWorld, false);

        plugin.getPlatformAdapter().runTaskLater(() -> {
            reevaluateVotes(fromWorld);
            reevaluateVotes(toWorld);
            if (player.isOnline() && player.getWorld().equals(toWorld)) {
                addPlayerToBossBar(toWorld, player);
            }
        }, 1L);
    }

    private void addPlayerToBossBar(World world, Player player) {
        if (plugin.getHooksManager() != null && plugin.getHooksManager().isNpc(player)) {
            return;
        }
        BossBar bossBar = worldBossBars.get(world.getUID());
        if (bossBar != null && bossBar.isVisible() && !bossBar.getPlayers().contains(player)) {
            bossBar.addPlayer(player);
        }
    }

    private double getMaxHealth(Player player) {
        AttributeInstance maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
        return maxHealth != null ? maxHealth.getValue() : 20.0;
    }

    public void shutdown() {
        // Cancel all tasks
        skipTasks.values().forEach(task -> {
            if (!task.isCancelled()) task.cancel();
        });
        voteTimeoutTasks.values().forEach(task -> {
            if (!task.isCancelled()) task.cancel();
        });
        nightCheckTasks.values().forEach(task -> {
            if (!task.isCancelled()) task.cancel();
        });

        // Remove all boss bars
        worldBossBars.values().forEach(BossBar::removeAll);

        // Clear data
        worldDataMap.clear();
        worldBossBars.clear();
        skipTasks.clear();
        voteTimeoutTasks.clear();
        nightCheckTasks.clear();
        lastVoteTimes.clear();
    }
}