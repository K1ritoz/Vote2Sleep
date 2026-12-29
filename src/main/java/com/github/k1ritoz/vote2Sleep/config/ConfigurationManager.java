package com.github.k1ritoz.vote2Sleep.config;

import com.github.k1ritoz.vote2Sleep.Vote2Sleep;
import com.github.k1ritoz.vote2Sleep.utils.WorldIdentity;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public class ConfigurationManager {

    private final Vote2Sleep plugin;
    private FileConfiguration config;
    private FileConfiguration worldConfig;
    private File worldsFile;
    private final AutoConfigUpdater autoUpdater;

    public ConfigurationManager(Vote2Sleep plugin) {
        this.plugin = plugin;
        this.autoUpdater = new AutoConfigUpdater(plugin);
    }

    public void loadConfig() {
        // 1. Create default config.yml only if missing
        plugin.saveDefaultConfig();

        // 2. Run auto-updater BEFORE reloading so comments/backups/obsolete key cleanup work properly
        autoUpdater.updateConfigIfNeeded();

        // 3. Reload the updated config.yml into memory
        plugin.reloadConfig();
        this.config = plugin.getConfig();

        // 4. Load worlds.yml
        loadWorldsConfig();
    }

    private void loadWorldsConfig() {
        this.worldsFile = new File(plugin.getDataFolder(), "worlds.yml");
        if (!worldsFile.exists()) {
            try {
                File parent = worldsFile.getParentFile();
                if (parent != null && !parent.exists()) {
                    parent.mkdirs();
                }
                if (!worldsFile.createNewFile()) {
                    plugin.getLogger().warning("worlds.yml was not created because it already exists");
                }
            } catch (IOException e) {
                plugin.getLogger().severe("Could not create worlds.yml file: " + e.getMessage());
            }
        }
        this.worldConfig = YamlConfiguration.loadConfiguration(worldsFile);
        this.worldConfig.options().pathSeparator(WorldIdentity.CONFIG_PATH_SEPARATOR);
    }

    // World Management
    public boolean isWorldEnabled(World world) {
        return worldConfig.getBoolean(WorldIdentity.configPath(world, "enabled"), false);
    }

    public void enableWorld(World world) {
        worldConfig.set(WorldIdentity.configPath(world, "enabled"), true);
        saveWorldsConfig();
    }

    public void disableWorld(World world) {
        worldConfig.set(WorldIdentity.configPath(world, "enabled"), false);
        saveWorldsConfig();
    }

    public Set<String> getEnabledWorlds() {
        ConfigurationSection worldsSection = worldConfig.getConfigurationSection("worlds");
        if (worldsSection == null) return Set.of();

        return worldsSection.getKeys(false).stream()
                .filter(worldKey -> worldConfig.getBoolean(
                        "worlds" + WorldIdentity.CONFIG_PATH_SEPARATOR + worldKey + WorldIdentity.CONFIG_PATH_SEPARATOR + "enabled",
                        false))
                .collect(Collectors.toSet());
    }

    // World-specific settings
    public double getVotePercentage(World world) {
        return worldConfig.getDouble(WorldIdentity.configPath(world, "vote-percentage"),
                config.getDouble("settings.vote-percentage", 0.5));
    }

    public void setVotePercentage(World world, double percentage) {
        worldConfig.set(WorldIdentity.configPath(world, "vote-percentage"), percentage);
        saveWorldsConfig();
    }

    // General getters (with explicit safe defaults)
    public String getLanguage() { return config.getString("settings.language", "en"); }
    public int getMinimumPlayers() { return config.getInt("settings.minimum-players", 1); }
    public int getMaximumPlayers() { return config.getInt("settings.maximum-players", -1); }
    public int getSkipDelaySeconds() { return Math.max(0, config.getInt("settings.skip-delay-seconds", 3)); }
    public int getVoteTimeoutSeconds() { return Math.max(1, config.getInt("settings.vote-timeout-seconds", 60)); }
    public int getVoteCooldownSeconds() { return Math.max(0, config.getInt("settings.vote-cooldown-seconds", 10)); }
    public boolean isStormSkipAllowed() { return config.getBoolean("settings.allow-storm-skip", true); }
    public boolean isNightSkipAllowed() { return config.getBoolean("settings.allow-night-skip", true); }
    public boolean shouldResetStatistics() { return config.getBoolean("settings.reset-statistics", true); }
    public boolean shouldHealPlayers() { return config.getBoolean("settings.heal-players", false); }
    public boolean shouldFeedPlayers() { return config.getBoolean("settings.feed-players", false); }
    public boolean shouldClearWeather() { return config.getBoolean("settings.clear-weather", true); }
    public boolean isBedInteractionEnabled() { return config.getBoolean("settings.bed-interaction", true); }

    // Display settings
    public boolean isBossBarEnabled() { return config.getBoolean("display.boss-bar.enabled", true); }
    public String getBossBarColor() { return config.getString("display.boss-bar.color", "BLUE"); }
    public String getBossBarStyle() { return config.getString("display.boss-bar.style", "SOLID"); }
    public boolean areTitlesEnabled() { return config.getBoolean("display.titles.enabled", true); }
    public int getTitleFadeIn() { return config.getInt("display.titles.fade-in", 10); }
    public int getTitleStay() { return config.getInt("display.titles.stay", 70); }
    public int getTitleFadeOut() { return config.getInt("display.titles.fade-out", 20); }
    public boolean areSoundsEnabled() { return config.getBoolean("display.sounds.enabled", true); }
    public String getVoteSound() { return config.getString("display.sounds.vote-sound", "minecraft:block.note_block.chime"); }
    public String getSkipSound() { return config.getString("display.sounds.skip-sound", "minecraft:entity.experience_orb.pickup"); }
    public boolean isActionBarEnabled() { return config.getBoolean("display.actionbar.enabled", true); }
    public boolean isClickableVoteMessageEnabled() { return config.getBoolean("display.clickable-vote-message", true); }

    // Effects settings
    public boolean isLightningOnSkipEnabled() { return config.getBoolean("effects.lightning-on-skip", false); }
    public double getLightningChance() { return config.getDouble("effects.lightning-chance", 0.3); }
    public boolean areParticleEffectsEnabled() { return config.getBoolean("effects.particle-effects", true); }

    // Dawn Animation settings
    public boolean isDawnAnimationEnabled() { return config.getBoolean("animation.dawn.enabled", false); }
    public int getDawnAnimationDuration() { return config.getInt("animation.dawn.duration-seconds", 3); }
    public long getDawnTargetTime() {
        long target = config.getLong("animation.dawn.target-time", 1000L);
        return Math.max(0L, Math.min(target, 12000L));
    }
    public String getDawnEasing() { return config.getString("animation.dawn.easing", "EASE_IN_OUT"); }
    public boolean isDawnTitleEnabled() { return config.getBoolean("animation.dawn.title.enabled", true); }
    public boolean isDawnBossBarEnabled() { return config.getBoolean("animation.dawn.boss-bar.enabled", true); }
    public String getDawnBossBarColor() { return config.getString("animation.dawn.boss-bar.color", "YELLOW"); }
    public String getDawnBossBarStyle() { return config.getString("animation.dawn.boss-bar.style", "SOLID"); }
    public boolean isDawnParticlesEnabled() { return config.getBoolean("animation.dawn.particles.enabled", true); }
    public String getDawnParticleType() { return config.getString("animation.dawn.particles.type", "ENCHANT"); }
    public String getDawnSound() { return config.getString("animation.dawn.sounds.animation-sound", "minecraft:block.amethyst_block.chime"); }
    public String getDawnFinalSound() { return config.getString("animation.dawn.sounds.final-sound", "minecraft:entity.experience_orb.pickup"); }

    // Advanced settings
    public boolean isDatabaseEnabled() { return config.getBoolean("advanced.database.enabled", false); }
    public String getDatabaseType() { return config.getString("advanced.database.type", "SQLITE"); }
    public boolean isUpdateCheckEnabled() { return config.getBoolean("advanced.update-checker", true); }
    public boolean isDebugMode() { return config != null && config.getBoolean("advanced.debug-mode", false); }
    public boolean isMetricsEnabled() { return config.getBoolean("advanced.metrics", true); }
    public boolean shouldIgnoreNpcs() { return config.getBoolean("advanced.ignore-npcs", true); }
    public boolean shouldIgnoreVanished() { return config.getBoolean("advanced.ignore-vanished", true); }
    public boolean isAfkDetectionEnabled() { return config.getBoolean("afk-detection.enabled", true); }
    public boolean shouldPreventAfkVoting() { return config.getBoolean("afk-detection.prevent-afk-voting", true); }
    public boolean areAfkHooksEnabled() { return config.getBoolean("afk-detection.hooks.enabled", true); }
    public boolean isEssentialsAfkHookEnabled() { return config.getBoolean("afk-detection.hooks.essentials", true); }
    public boolean isCmiAfkHookEnabled() { return config.getBoolean("afk-detection.hooks.cmi", true); }
    public boolean isPlaceholderApiAfkHookEnabled() { return config.getBoolean("afk-detection.hooks.placeholderapi.enabled", true); }
    public List<String> getPlaceholderApiAfkPlaceholders() {
        List<String> list = config.getStringList("afk-detection.hooks.placeholderapi.placeholders");
        return list.isEmpty() ? List.of("%essentials_afk%", "%cmi_user_afk%") : list;
    }
    public List<String> getPlaceholderApiAfkTrueValues() {
        List<String> list = config.getStringList("afk-detection.hooks.placeholderapi.true-values");
        return list.isEmpty() ? List.of("true", "yes", "sim", "afk", "1", "on") : list;
    }
    public List<String> getPlaceholderApiAfkFalseValues() {
        List<String> list = config.getStringList("afk-detection.hooks.placeholderapi.false-values");
        return list.isEmpty() ? List.of("false", "no", "nao", "active", "not afk", "0", "off") : list;
    }
    public List<String> getGenericAfkPluginNames() {
        return config.getStringList("afk-detection.hooks.generic-plugins");
    }
    public boolean isMetadataAfkHookEnabled() { return config.getBoolean("afk-detection.hooks.metadata", true); }
    public boolean isSleepingIgnoredAfkHookEnabled() { return config.getBoolean("afk-detection.hooks.sleeping-ignored", false); }
    public boolean isInternalAfkDetectionEnabled() { return config.getBoolean("afk-detection.internal.enabled", true); }
    public int getInternalAfkTimeoutSeconds() { return config.getInt("afk-detection.internal.timeout-seconds", 300); }
    public boolean shouldTrackAfkLookMovement() { return config.getBoolean("afk-detection.internal.track-look-movement", false); }
    public List<String> getExemptGameModes() {
        List<String> list = config.getStringList("advanced.exempt-gamemodes");
        return list.isEmpty() ? List.of("SPECTATOR", "CREATIVE") : list;
    }
    public List<String> getExemptPermissions() {
        List<String> list = config.getStringList("advanced.exempt-permissions");
        return list.isEmpty() ? List.of("vote2sleep.exempt") : list;
    }

    public void reload() {
        loadConfig();
    }

    private void saveWorldsConfig() {
        try {
            worldConfig.save(worldsFile);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save worlds.yml file!");
        }
    }
}
