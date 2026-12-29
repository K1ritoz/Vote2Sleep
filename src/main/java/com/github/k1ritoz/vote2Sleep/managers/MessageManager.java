package com.github.k1ritoz.vote2Sleep.managers;

import com.github.k1ritoz.vote2Sleep.Vote2Sleep;
import com.github.k1ritoz.vote2Sleep.config.AutoConfigUpdater;
import com.github.k1ritoz.vote2Sleep.utils.TextMessenger;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class MessageManager {

    public static final List<String> BUNDLED_LANGUAGES = List.of("en", "pt_br", "de", "es", "fr", "pl");

    private final Vote2Sleep plugin;
    private FileConfiguration messages;
    private File messagesFile;
    private String prefix;
    private String currentLanguage;
    private final AutoConfigUpdater autoUpdater;

    public MessageManager(Vote2Sleep plugin) {
        this.plugin = plugin;
        this.autoUpdater = new AutoConfigUpdater(plugin);
    }

    public static String normalizeLanguageCode(String raw) {
        if (raw == null || raw.isBlank()) {
            return "en";
        }
        return raw.trim().toLowerCase(Locale.ROOT).replace('-', '_');
    }

    public List<String> getAvailableLanguages() {
        Set<String> languages = new LinkedHashSet<>(BUNDLED_LANGUAGES);
        File dataFolder = plugin.getDataFolder();
        if (dataFolder != null && dataFolder.isDirectory()) {
            File[] files = dataFolder.listFiles((dir, name) -> name.startsWith("messages_") && name.endsWith(".yml"));
            if (files != null) {
                for (File file : files) {
                    String code = file.getName()
                            .substring("messages_".length(), file.getName().length() - ".yml".length());
                    if (code.matches("[a-z0-9_]+")) {
                        languages.add(code);
                    }
                }
            }
        }
        return new ArrayList<>(languages);
    }

    public void loadMessages() {
        this.currentLanguage = normalizeLanguageCode(plugin.getConfigManager().getLanguage());

        ensureMessagesFile();

        // Update BEFORE populating fallback defaults so AutoConfigUpdater handles migrations & dead-key removal cleanly
        autoUpdater.updateMessagesIfNeeded(currentLanguage);

        this.messages = loadUtf8Yaml(messagesFile);
        setDefaults();

        this.prefix = getRawMessage("prefix");
        plugin.getLogger().info("Loaded messages for language: " + currentLanguage);
    }

    private FileConfiguration loadUtf8Yaml(File file) {
        try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            return YamlConfiguration.loadConfiguration(reader);
        } catch (IOException e) {
            return YamlConfiguration.loadConfiguration(file);
        }
    }

    private void ensureMessagesFile() {
        String fileName = "messages_" + currentLanguage + ".yml";
        this.messagesFile = new File(plugin.getDataFolder(), fileName);

        if (!messagesFile.exists()) {
            try {
                try (InputStream resourceStream = plugin.getResource(fileName)) {
                    if (resourceStream != null) {
                        Files.createDirectories(plugin.getDataFolder().toPath());
                        Files.copy(resourceStream, messagesFile.toPath());
                        plugin.getLogger().info("Created " + fileName + " from template");
                        return;
                    }
                }

                plugin.getLogger().warning("Language file " + fileName + " not found, falling back to English");
                this.currentLanguage = "en";
                fileName = "messages_en.yml";
                this.messagesFile = new File(plugin.getDataFolder(), fileName);

                if (!messagesFile.exists()) {
                    try (InputStream enStream = plugin.getResource(fileName)) {
                        if (enStream != null) {
                            Files.createDirectories(plugin.getDataFolder().toPath());
                            Files.copy(enStream, messagesFile.toPath());
                        } else {
                            createDefaultMessagesFile();
                        }
                    }
                }
            } catch (IOException e) {
                plugin.getLogger().severe("Could not create messages file: " + e.getMessage());
                createDefaultMessagesFile();
            }
        }
    }

    private void createDefaultMessagesFile() {
        try {
            Files.createDirectories(plugin.getDataFolder().toPath());
            if (!messagesFile.exists() && !messagesFile.createNewFile()) {
                plugin.getLogger().warning("Default messages file was not created because it already exists");
            }
            this.messages = loadUtf8Yaml(messagesFile);
            setDefaultMessages();
            saveMessages();
            plugin.getLogger().info("Created default messages file");
        } catch (IOException e) {
            plugin.getLogger().severe("Could not create default messages file: " + e.getMessage());
        }
    }

    private void setDefaults() {
        if (messages.getKeys(false).isEmpty()) {
            setDefaultMessages();
            saveMessages();
        }
    }

    private void setDefaultMessages() {
        if (!messages.contains("prefix")) messages.set("prefix", "&8[&bVote2Sleep&8] &r");
        if (!messages.contains("world-not-enabled")) messages.set("world-not-enabled", "&cVote2Sleep is not enabled in this world!");
        if (!messages.contains("player-exempt")) messages.set("player-exempt", "&cYou are exempt from sleep voting!");
        if (!messages.contains("player-afk")) messages.set("player-afk", "&cYou are marked as AFK and are excluded from sleep voting!");
        if (!messages.contains("cannot-sleep-now")) messages.set("cannot-sleep-now", "&cYou can only vote for sleep during night or storms!");
        if (!messages.contains("already-voted")) messages.set("already-voted", "&cYou have already voted for sleep!");
        if (!messages.contains("vote-cooldown")) messages.set("vote-cooldown", "&cYou can vote again in &e{seconds} &cseconds!");
        if (!messages.contains("vote-removed")) messages.set("vote-removed", "&aYour sleep vote has been removed!");
        if (!messages.contains("not-voted")) messages.set("not-voted", "&cYou haven't voted for sleep yet!");
        if (!messages.contains("vote-cast")) messages.set("vote-cast", "&a{current}&7/&a{required} &7players voted for sleep! &8(&c{remaining} &7remaining)");
        if (!messages.contains("vote-cast-hover")) messages.set("vote-cast-hover", "&aClick to vote for sleep (&e/sleep&a)");
        if (!messages.contains("skip-countdown")) messages.set("skip-countdown", "&eNight will be skipped in &a{seconds} &eseconds...");
        if (!messages.contains("storm-skip-countdown")) messages.set("storm-skip-countdown", "&eStorm will be cleared in &a{seconds} &eseconds...");
        if (!messages.contains("vote-timeout")) messages.set("vote-timeout", "&cSleep vote has timed out!");
        if (!messages.contains("night-skipped")) messages.set("night-skipped", "&aThe night has been skipped! Good morning, sunshine! &f✨");
        if (!messages.contains("storm-skipped")) messages.set("storm-skipped", "&aThe storm has been cleared! The sun is shining again! &e☀");
        if (!messages.contains("boss-bar-title")) messages.set("boss-bar-title", "Sleep Vote: {current}/{required}");
        if (!messages.contains("world-enabled")) messages.set("world-enabled", "&aVote2Sleep enabled for world &e{world}&a!");
        if (!messages.contains("world-disabled")) messages.set("world-disabled", "&cVote2Sleep disabled for world &e{world}&c!");
        if (!messages.contains("already-enabled")) messages.set("already-enabled", "&cVote2Sleep is already enabled in this world!");
        if (!messages.contains("already-disabled")) messages.set("already-disabled", "&cVote2Sleep is already disabled in this world!");
        if (!messages.contains("no-permission")) messages.set("no-permission", "&cYou don't have permission to use this command!");
        if (!messages.contains("bed-interaction-disabled")) messages.set("bed-interaction-disabled", "&cBed interaction is disabled! Use /sleep instead to vote.");
        if (!messages.contains("reload-success")) messages.set("reload-success", "&aVote2Sleep configuration reloaded successfully!");
        if (!messages.contains("votes-cancelled-by-admin")) messages.set("votes-cancelled-by-admin", "&c{admin} &ehas cancelled all sleep votes!");
        if (!messages.contains("force-skip-by-admin")) messages.set("force-skip-by-admin", "&e{admin} &ahas forced the night to be skipped!");
        if (!messages.contains("weather-cleared-votes-cancelled")) messages.set("weather-cleared-votes-cancelled", "&eWeather has cleared! Sleep votes have been cancelled.");

        // Status messages
        if (!messages.contains("status.header")) messages.set("status.header", "&b&l=== Vote2Sleep Status ===");
        if (!messages.contains("status.world")) messages.set("status.world", "&7World: &e{world}");
        if (!messages.contains("status.current-votes")) messages.set("status.current-votes", "&7Current Votes: &a{current}&7/&a{required}");
        if (!messages.contains("status.you-voted")) messages.set("status.you-voted", "&7You Voted: {status}");
        if (!messages.contains("status.can-sleep")) messages.set("status.can-sleep", "&7Can Sleep: {status}");
        if (!messages.contains("status.progress")) messages.set("status.progress", "&7Progress: &e{progress}%");
        if (!messages.contains("status-yes")) messages.set("status-yes", "&aYes");
        if (!messages.contains("status-no")) messages.set("status-no", "&cNo");

        // Stats messages
        if (!messages.contains("stats.header")) messages.set("stats.header", "&b&l=== Vote2Sleep Statistics ===");
        if (!messages.contains("stats.plugin-version")) messages.set("stats.plugin-version", "&7Plugin Version: &e{version}");
        if (!messages.contains("stats.platform")) messages.set("stats.platform", "&7Platform: &e{platform}");
        if (!messages.contains("stats.enabled-worlds")) messages.set("stats.enabled-worlds", "&7Enabled Worlds: &e{count}");
        if (!messages.contains("stats.server-tps")) messages.set("stats.server-tps", "&7Server TPS: &e{tps}");
        if (!messages.contains("stats.database-status")) messages.set("stats.database-status", "&7Database: {status}");

        // Command help
        if (!messages.contains("help.header")) messages.set("help.header", "&b&l=== Vote2Sleep Help ===");
        if (!messages.contains("help.vote")) messages.set("help.vote", "&e/sleep &7- Vote to skip night or storm");
        if (!messages.contains("help.unvote")) messages.set("help.unvote", "&e/sleep unvote &7- Remove your sleep vote");
        if (!messages.contains("help.status")) messages.set("help.status", "&e/sleep status &7- Check current vote status");
        if (!messages.contains("help.enable")) messages.set("help.enable", "&e/sleep enable &7- Enable plugin in current world");
        if (!messages.contains("help.disable")) messages.set("help.disable", "&e/sleep disable &7- Disable plugin in current world");
        if (!messages.contains("help.reload")) messages.set("help.reload", "&e/sleep reload &7- Reload configuration");
        if (!messages.contains("help.stats")) messages.set("help.stats", "&e/sleep stats &7- View plugin statistics");
        if (!messages.contains("help.cancel")) messages.set("help.cancel", "&e/sleep cancel &7- Cancel current votes");
        if (!messages.contains("help.force")) messages.set("help.force", "&e/sleep force &7- Force skip night/storm");
        if (!messages.contains("help.debug")) messages.set("help.debug", "&e/sleep debug [player] &7- Inspect AFK/NPC/vanish & vote diagnostics");
        if (!messages.contains("help.help")) messages.set("help.help", "&e/sleep help &7- Show this help message");

        // Action bar & Title messages
        if (!messages.contains("vote-cast-actionbar")) messages.set("vote-cast-actionbar", "&a{player} &7voted for sleep! &8(&a{current}&7/&a{required}&8)");
        if (!messages.contains("skip-title")) messages.set("skip-title", "&a&lNight Skipped!");
        if (!messages.contains("skip-subtitle")) messages.set("skip-subtitle", "&eGood morning, sunshine! &f✨");
        if (!messages.contains("storm-skip-title")) messages.set("storm-skip-title", "&a&lStorm Cleared!");
        if (!messages.contains("storm-skip-subtitle")) messages.set("storm-skip-subtitle", "&eThe sun is shining again! &e☀");
    }

    public String getRawMessage(String key) {
        return messages.getString(key, key);
    }

    public String getRawMessage(String key, Map<String, String> placeholders) {
        String message = getRawMessage(key);
        if (placeholders != null) {
            for (Map.Entry<String, String> entry : placeholders.entrySet()) {
                message = message.replace("{" + entry.getKey() + "}", entry.getValue());
            }
        }
        return message;
    }

    public String getMessage(String key) {
        return TextMessenger.formatLegacy(getRawMessage(key));
    }

    public String getMessage(String key, Map<String, String> placeholders) {
        return TextMessenger.formatLegacy(getRawMessage(key, placeholders));
    }

    public String processPlaceholders(Player player, String message) {
        if (plugin.getHooksManager() != null) {
            return plugin.getHooksManager().applyPlaceholders(player, message);
        }
        return message;
    }

    public void sendMessage(CommandSender sender, String key) {
        sendMessage(sender, key, null);
    }

    public void sendMessage(CommandSender sender, String key, Map<String, String> placeholders) {
        String raw = getRawMessage(key, placeholders);
        if (!raw.isEmpty() && !raw.equals(key)) {
            if (sender instanceof Player player) {
                raw = processPlaceholders(player, raw);
            }
            TextMessenger.sendMessage(sender, prefix + raw);
        }
    }

    public void sendMessage(Player player, String key) {
        sendMessage((CommandSender) player, key, null);
    }

    public void sendMessage(Player player, String key, Map<String, String> placeholders) {
        sendMessage((CommandSender) player, key, placeholders);
    }

    public void sendWorldMessage(World world, String key) {
        sendWorldMessage(world, key, null);
    }

    public void sendWorldMessage(World world, String key, Map<String, String> placeholders) {
        String raw = getRawMessage(key, placeholders);
        if (!raw.isEmpty() && !raw.equals(key)) {
            for (Player player : world.getPlayers()) {
                if (plugin.getHooksManager() != null && plugin.getHooksManager().isNpc(player)) {
                    continue;
                }
                String processedMessage = processPlaceholders(player, raw);
                TextMessenger.sendMessage(player, prefix + processedMessage);
            }
        }
    }

    public void sendClickableMessage(Player player, String key, Map<String, String> placeholders,
                                     String clickCommand, String hoverKey) {
        String raw = getRawMessage(key, placeholders);
        if (!raw.isEmpty() && !raw.equals(key)) {
            raw = processPlaceholders(player, raw);
            String hover = getRawMessage(hoverKey);
            if (hover.equals(hoverKey)) {
                hover = "";
            }
            TextMessenger.sendClickableMessage(player, prefix + raw, clickCommand, hover);
        }
    }

    public String getBossBarTitle(int current, int required) {
        String title = getRawMessage("boss-bar-title", Map.of(
                "current", String.valueOf(current),
                "required", String.valueOf(required)
        ));

        if (plugin.getHooksManager() != null) {
            title = plugin.getHooksManager().applyPlaceholders(null, title);
        }

        return TextMessenger.formatLegacy(title);
    }

    public void sendActionBar(Player player, String key, Map<String, String> placeholders) {
        if (!plugin.getConfigManager().isActionBarEnabled()) return;

        String raw = getRawMessage(key, placeholders);
        if (!raw.isEmpty() && !raw.equals(key)) {
            raw = processPlaceholders(player, raw);
            TextMessenger.sendActionBar(player, raw);
        }
    }

    public void sendTitle(Player player, String titleKey, String subtitleKey, int fadeInTicks, int stayTicks, int fadeOutTicks) {
        String title = processPlaceholders(player, getRawMessage(titleKey));
        String subtitle = processPlaceholders(player, getRawMessage(subtitleKey));
        TextMessenger.sendTitle(player, title, subtitle, fadeInTicks, stayTicks, fadeOutTicks);
    }

    public void sendRawMessage(CommandSender sender, String message) {
        TextMessenger.sendMessage(sender, message);
    }

    private void saveMessages() {
        try {
            Files.writeString(messagesFile.toPath(), messages.saveToString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save messages file: " + e.getMessage());
        }
    }

    public void reload() {
        loadMessages();
    }

    public String getCurrentLanguage() {
        return currentLanguage;
    }

    public boolean changeLanguage(String rawLanguage) {
        String newLanguage = normalizeLanguageCode(rawLanguage);
        if (!newLanguage.matches("[a-z0-9_]+")) {
            return false;
        }

        String oldLanguage = this.currentLanguage;
        this.currentLanguage = newLanguage;

        try {
            String fileName = "messages_" + newLanguage + ".yml";
            File newMessagesFile = new File(plugin.getDataFolder(), fileName);

            if (!newMessagesFile.exists()) {
                try (InputStream resourceStream = plugin.getResource(fileName)) {
                    if (resourceStream != null) {
                        Files.createDirectories(plugin.getDataFolder().toPath());
                        Files.copy(resourceStream, newMessagesFile.toPath());
                        plugin.getLogger().info("Created " + fileName + " from template");
                    } else {
                        plugin.getLogger().warning("Language file " + fileName + " not found in resources");
                        this.currentLanguage = oldLanguage;
                        return false;
                    }
                }
            }

            this.messagesFile = newMessagesFile;
            autoUpdater.updateMessagesIfNeeded(newLanguage);
            this.messages = loadUtf8Yaml(messagesFile);
            setDefaults();
            this.prefix = getRawMessage("prefix");

            plugin.getLogger().info("Changed language from " + oldLanguage + " to " + newLanguage);
            return true;
        } catch (Exception e) {
            plugin.getLogger().warning("Failed to change language to " + newLanguage + ", reverting to " + oldLanguage + ": " + e.getMessage());
            this.currentLanguage = oldLanguage;
            try {
                loadMessages();
            } catch (Exception revertError) {
                plugin.getLogger().severe("Failed to revert to old language: " + revertError.getMessage());
            }
            return false;
        }
    }
}
