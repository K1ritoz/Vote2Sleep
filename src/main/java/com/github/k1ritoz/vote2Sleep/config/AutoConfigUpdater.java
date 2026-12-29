package com.github.k1ritoz.vote2Sleep.config;

import com.github.k1ritoz.vote2Sleep.Vote2Sleep;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.logging.Level;

public class AutoConfigUpdater {

    private static final int MAX_BACKUPS_PER_FILE = 5;
    private static final String BACKUP_FOLDER_NAME = "backups";
    private static final String CONFIG_VERSION_KEY = "config-version";
    private static final String MESSAGE_VERSION_KEY = "message-version";

    private final Vote2Sleep plugin;

    public AutoConfigUpdater(Vote2Sleep plugin) {
        this.plugin = plugin;
    }

    /**
     * Automatically updates config.yml: preserves user values, adds new keys,
     * removes obsolete legacy keys, and keeps comments/structure intact.
     */
    public boolean updateConfigIfNeeded() {
        try {
            File userConfigFile = new File(plugin.getDataFolder(), "config.yml");
            if (!userConfigFile.exists()) {
                return false;
            }

            return updateResourceFileIfNeeded(userConfigFile, "config.yml", CONFIG_VERSION_KEY, "config.yml");
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Error updating configuration", e);
            return false;
        }
    }

    /**
     * Automatically updates messages_<language>.yml.
     * For custom user languages (not bundled in the jar), falls back to messages_en.yml
     * to append missing keys without overwriting custom translations or layout.
     */
    public boolean updateMessagesIfNeeded(String language) {
        try {
            String fileName = "messages_" + language + ".yml";
            File userMessagesFile = new File(plugin.getDataFolder(), fileName);
            if (!userMessagesFile.exists()) {
                return false;
            }

            if (hasResource(fileName)) {
                return updateResourceFileIfNeeded(userMessagesFile, fileName, MESSAGE_VERSION_KEY, fileName);
            }

            return updateCustomMessagesFileIfNeeded(userMessagesFile, language);
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Error updating messages for " + language, e);
            return false;
        }
    }

    boolean updateResourceFileIfNeeded(File userFile, String resourceName, String versionKey, String backupBaseName) throws IOException {
        FileConfiguration userConfig = loadUtf8Yaml(userFile);
        FileConfiguration defaultConfig = loadResourceYaml(resourceName);
        if (defaultConfig == null) {
            plugin.getLogger().warning("Could not load default resource '" + resourceName + "' for comparison");
            return false;
        }

        String userVersion = getVersion(userConfig, versionKey);
        String defaultVersion = getVersion(defaultConfig, versionKey);
        Set<String> missingKeys = findMissingKeys(userConfig, defaultConfig);
        Set<String> obsoleteKeys = findObsoleteKeys(userConfig, defaultConfig);
        int versionComparison = compareVersions(userVersion, defaultVersion);
        boolean versionBehind = versionComparison < 0;

        if (versionComparison > 0) {
            plugin.getLogger().warning(backupBaseName + " version " + userVersion +
                    " is newer than bundled version " + defaultVersion + ". Skipping auto-update to avoid downgrading.");
            return false;
        }

        if (!versionBehind && missingKeys.isEmpty() && obsoleteKeys.isEmpty()) {
            return false;
        }

        if (missingKeys.isEmpty() && obsoleteKeys.isEmpty()) {
            userConfig.set(versionKey, defaultVersion);
            saveUtf8Yaml(userConfig, userFile);
            plugin.getLogger().info(backupBaseName + " version updated from " + userVersion + " to " + defaultVersion);
            return true;
        }

        plugin.getLogger().info("Updating " + backupBaseName + " from version " + userVersion + " to " + defaultVersion +
                " (+" + missingKeys.size() + " new, -" + obsoleteKeys.size() + " legacy)");

        File backupFile = backupFile(userFile, backupBaseName);
        plugin.getLogger().info("Backed up " + backupBaseName + " to: " + backupFile.getName());

        // Copy bundled template to preserve comments/structure, apply user values, set version once
        File tempFile = File.createTempFile("vote2sleep-update-", ".yml");
        try {
            try (InputStream defaultStream = plugin.getResource(resourceName)) {
                if (defaultStream == null) {
                    throw new IOException("Default resource not found: " + resourceName);
                }
                Files.copy(defaultStream, tempFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }

            FileConfiguration cleanConfig = loadUtf8Yaml(tempFile);
            transferUserValues(userConfig, cleanConfig);
            cleanConfig.set(versionKey, defaultVersion);
            saveUtf8Yaml(cleanConfig, userFile);
        } finally {
            deleteTempFile(tempFile);
        }

        if (!missingKeys.isEmpty()) {
            plugin.getLogger().info(backupBaseName + " added: " + missingKeys);
        }
        if (!obsoleteKeys.isEmpty()) {
            plugin.getLogger().info(backupBaseName + " removed legacy: " + obsoleteKeys);
        }
        return true;
    }

    private boolean updateCustomMessagesFileIfNeeded(File userFile, String language) throws IOException {
        FileConfiguration defaultEn = loadResourceYaml("messages_en.yml");
        if (defaultEn == null) {
            return false;
        }

        FileConfiguration userMessages = loadUtf8Yaml(userFile);
        Set<String> missingKeys = findMissingKeys(userMessages, defaultEn);
        String userVersion = getVersion(userMessages, MESSAGE_VERSION_KEY);
        String defaultVersion = getVersion(defaultEn, MESSAGE_VERSION_KEY);

        if (missingKeys.isEmpty() && compareVersions(userVersion, defaultVersion) >= 0) {
            return false;
        }

        File backupFile = backupFile(userFile, userFile.getName());
        plugin.getLogger().info("Backed up custom language '" + language + "' to: " + backupFile.getName());

        for (String key : missingKeys) {
            userMessages.set(key, defaultEn.get(key));
        }
        if (compareVersions(userVersion, defaultVersion) < 0) {
            userMessages.set(MESSAGE_VERSION_KEY, defaultVersion);
        }
        saveUtf8Yaml(userMessages, userFile);

        if (!missingKeys.isEmpty()) {
            plugin.getLogger().info("Custom language '" + language + "' received missing fallback keys: " + missingKeys);
        }
        return true;
    }

    private boolean hasResource(String resourceName) {
        try (InputStream stream = plugin.getResource(resourceName)) {
            return stream != null;
        } catch (IOException e) {
            return false;
        }
    }

    private FileConfiguration loadResourceYaml(String resourceName) {
        try (InputStream stream = plugin.getResource(resourceName)) {
            if (stream == null) return null;
            return YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return null;
        }
    }

    private FileConfiguration loadUtf8Yaml(File file) throws IOException {
        try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            return YamlConfiguration.loadConfiguration(reader);
        }
    }

    private void saveUtf8Yaml(FileConfiguration config, File file) throws IOException {
        Files.writeString(file.toPath(), config.saveToString(), StandardCharsets.UTF_8);
    }

    private String getVersion(FileConfiguration config, String key) {
        Object version = config.get(key);
        return version == null ? "1.0" : String.valueOf(version);
    }

    int compareVersions(String currentVersion, String defaultVersion) {
        int[] currentParts = parseVersion(currentVersion);
        int[] defaultParts = parseVersion(defaultVersion);
        int maxLength = Math.max(currentParts.length, defaultParts.length);

        for (int i = 0; i < maxLength; i++) {
            int current = i < currentParts.length ? currentParts[i] : 0;
            int latest = i < defaultParts.length ? defaultParts[i] : 0;
            if (current != latest) {
                return Integer.compare(current, latest);
            }
        }
        return 0;
    }

    private int[] parseVersion(String version) {
        String[] parts = version.split("\\.");
        int[] parsed = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            String numericPart = parts[i].replaceAll("[^0-9]", "");
            parsed[i] = numericPart.isEmpty() ? 0 : Integer.parseInt(numericPart);
        }
        return parsed;
    }

    Set<String> findMissingKeys(FileConfiguration userConfig, FileConfiguration defaultConfig) {
        Set<String> missingKeys = new TreeSet<>();
        Set<String> defaultKeys = getAllKeys(defaultConfig);
        Set<String> userKeys = getAllKeys(userConfig);

        for (String key : defaultKeys) {
            if (!userKeys.contains(key) && !isVersionKey(key)) {
                missingKeys.add(key);
            }
        }
        return missingKeys;
    }

    Set<String> findObsoleteKeys(FileConfiguration userConfig, FileConfiguration defaultConfig) {
        Set<String> obsoleteKeys = new TreeSet<>();
        Set<String> defaultKeys = getAllKeys(defaultConfig);
        Set<String> userKeys = getAllKeys(userConfig);

        for (String key : userKeys) {
            if (!defaultKeys.contains(key) && !isVersionKey(key)) {
                obsoleteKeys.add(key);
            }
        }
        return obsoleteKeys;
    }

    private boolean isVersionKey(String key) {
        return CONFIG_VERSION_KEY.equals(key) || MESSAGE_VERSION_KEY.equals(key);
    }

    private Set<String> getAllKeys(FileConfiguration config) {
        Set<String> keys = new HashSet<>();
        ConfigurationSection root = config.getRoot();
        if (root != null) {
            getAllKeysRecursive(root, "", keys);
        }
        return keys;
    }

    private void getAllKeysRecursive(ConfigurationSection section, String prefix, Set<String> keys) {
        for (String key : section.getKeys(false)) {
            String fullKey = prefix.isEmpty() ? key : prefix + "." + key;

            if (section.isConfigurationSection(key)) {
                ConfigurationSection childSection = section.getConfigurationSection(key);
                if (childSection != null) {
                    getAllKeysRecursive(childSection, fullKey, keys);
                }
            } else {
                keys.add(fullKey);
            }
        }
    }

    private void transferUserValues(FileConfiguration userConfig, FileConfiguration cleanConfig) {
        Set<String> userKeys = getAllKeys(userConfig);

        for (String key : userKeys) {
            if (!isVersionKey(key) && cleanConfig.contains(key)) {
                Object userValue = userConfig.get(key);
                cleanConfig.set(key, userValue);

                if (isDebugMode()) {
                    plugin.getLogger().info("Preserved user setting: " + key + " = " + userValue);
                }
            }
        }
    }

    private File backupFile(File sourceFile, String fileName) throws IOException {
        File backupDirectory = new File(plugin.getDataFolder(), BACKUP_FOLDER_NAME);
        Files.createDirectories(backupDirectory.toPath());

        File backupFile = new File(backupDirectory, fileName + ".backup." + System.currentTimeMillis());
        Files.copy(sourceFile.toPath(), backupFile.toPath(), StandardCopyOption.REPLACE_EXISTING);

        cleanupOldBackups(fileName);
        return backupFile;
    }

    private void cleanupOldBackups(String fileName) {
        List<File> backupFiles = findBackupFiles(fileName);
        backupFiles.sort(Comparator.comparingLong(File::lastModified).reversed());

        for (int i = MAX_BACKUPS_PER_FILE; i < backupFiles.size(); i++) {
            File oldBackup = backupFiles.get(i);
            try {
                Files.deleteIfExists(oldBackup.toPath());
                if (isDebugMode()) {
                    plugin.getLogger().info("Deleted old backup: " + oldBackup.getName());
                }
            } catch (IOException e) {
                plugin.getLogger().warning("Could not delete old backup " + oldBackup.getName() + ": " + e.getMessage());
            }
        }
    }

    private List<File> findBackupFiles(String fileName) {
        List<File> backupFiles = new ArrayList<>();
        String backupPrefix = fileName + ".backup.";

        collectBackupFiles(plugin.getDataFolder(), backupPrefix, backupFiles);
        collectBackupFiles(new File(plugin.getDataFolder(), BACKUP_FOLDER_NAME), backupPrefix, backupFiles);

        return backupFiles;
    }

    private void collectBackupFiles(File directory, String backupPrefix, List<File> backupFiles) {
        File[] files = directory.listFiles((dir, name) -> name.startsWith(backupPrefix));
        if (files != null) {
            backupFiles.addAll(Arrays.asList(files));
        }
    }

    private boolean isDebugMode() {
        try {
            return plugin.getConfigManager() != null && plugin.getConfigManager().isDebugMode();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private void deleteTempFile(File tempFile) {
        try {
            Files.deleteIfExists(tempFile.toPath());
        } catch (IOException e) {
            if (isDebugMode()) {
                plugin.getLogger().warning("Could not delete temporary file " + tempFile.getName() + ": " + e.getMessage());
            }
        }
    }
}
