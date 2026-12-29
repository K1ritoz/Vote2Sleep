package com.github.k1ritoz.vote2Sleep.config;

import com.github.k1ritoz.vote2Sleep.Vote2Sleep;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AutoConfigUpdaterTest {

    @TempDir
    Path tempDir;

    private Vote2Sleep mockPlugin() {
        Vote2Sleep plugin = mock(Vote2Sleep.class);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("AutoConfigUpdaterTest"));
        when(plugin.getDataFolder()).thenReturn(tempDir.toFile());
        when(plugin.getResource(anyString())).thenAnswer(inv -> {
            String name = inv.getArgument(0, String.class);
            return getClass().getClassLoader().getResourceAsStream(name);
        });
        // Simulate real first-boot state where ConfigurationManager exists but config has not loaded yet
        when(plugin.getConfigManager()).thenReturn(new ConfigurationManager(plugin));
        return plugin;
    }

    @Test
    void upgradesLegacyV3ConfigRemovesObsoleteKeysAndPreservesUserValues() throws Exception {
        File userConfig = tempDir.resolve("config.yml").toFile();
        Files.writeString(userConfig.toPath(), """
                config-version: "3"
                settings:
                  language: "de"
                  vote-percentage: 0.75
                  minimum-players: 2
                animation:
                  dawn:
                    enabled: true
                    animation-steps: 64
                afk-detection:
                  hooks:
                    sleeping-ignored: true
                """, StandardCharsets.UTF_8);

        AutoConfigUpdater updater = new AutoConfigUpdater(mockPlugin());
        assertTrue(updater.updateConfigIfNeeded());

        YamlConfiguration updated = YamlConfiguration.loadConfiguration(userConfig);
        assertEquals("4", updated.getString("config-version"));
        assertEquals("de", updated.getString("settings.language"));
        assertEquals(0.75, updated.getDouble("settings.vote-percentage"), 1e-9);
        assertEquals(2, updated.getInt("settings.minimum-players"));
        assertTrue(updated.getBoolean("animation.dawn.enabled"));
        assertTrue(updated.getBoolean("afk-detection.hooks.sleeping-ignored"));

        // New v4 keys added
        assertTrue(updated.contains("settings.vote-cooldown-seconds"));
        assertTrue(updated.contains("animation.dawn.target-time"));
        assertTrue(updated.contains("animation.dawn.easing"));
        assertTrue(updated.contains("display.clickable-vote-message"));
        assertTrue(updated.contains("advanced.ignore-npcs"));
        assertTrue(updated.contains("advanced.ignore-vanished"));

        // Obsolete legacy key removed
        assertFalse(updated.contains("animation.dawn.animation-steps"));

        // Backup created
        File backupDir = tempDir.resolve("backups").toFile();
        assertTrue(backupDir.isDirectory());
        File[] backups = backupDir.listFiles((dir, name) -> name.startsWith("config.yml.backup."));
        assertNotNull(backups);
        assertEquals(1, backups.length);

        // Second run is a clean no-op with no extra backup
        assertFalse(updater.updateConfigIfNeeded());
        File[] backupsAfter = backupDir.listFiles((dir, name) -> name.startsWith("config.yml.backup."));
        assertNotNull(backupsAfter);
        assertEquals(1, backupsAfter.length);
    }

    @Test
    void upgradesLegacyMessagesRemovesDeadKeysAndPreservesCustomText() throws Exception {
        File userMessages = tempDir.resolve("messages_en.yml").toFile();
        Files.writeString(userMessages.toPath(), """
                message-version: "3"
                prefix: "&8[&dCustomSleep&8] &r"
                statistics-cleared: "&aOld dead key"
                lightning-disabled: "&eOld dead key"
                status:
                  time-remaining: "&7Old dead key"
                stats:
                  total-skips: "&7Old dead key"
                """, StandardCharsets.UTF_8);

        AutoConfigUpdater updater = new AutoConfigUpdater(mockPlugin());
        assertTrue(updater.updateMessagesIfNeeded("en"));

        YamlConfiguration updated = YamlConfiguration.loadConfiguration(userMessages);
        assertEquals("4", updated.getString("message-version"));
        assertEquals("&8[&dCustomSleep&8] &r", updated.getString("prefix"));

        // New keys added
        assertTrue(updated.contains("vote-cooldown"));
        assertTrue(updated.contains("not-voted"));
        assertTrue(updated.contains("vote-cast-hover"));
        assertTrue(updated.contains("help.unvote"));
        assertTrue(updated.contains("help.debug"));

        // Dead legacy keys removed
        assertFalse(updated.contains("statistics-cleared"));
        assertFalse(updated.contains("lightning-disabled"));
        assertFalse(updated.contains("status.time-remaining"));
        assertFalse(updated.contains("stats.total-skips"));
    }
}
