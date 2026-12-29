package com.github.k1ritoz.vote2Sleep.utils;

import com.github.k1ritoz.vote2Sleep.Vote2Sleep;
import org.bukkit.Bukkit;
import org.bukkit.scheduler.BukkitTask;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class UpdateChecker {

    private final Vote2Sleep plugin;
    private final String githubApiUrl;

    private BukkitTask updateCheckTask;
    private volatile boolean hasNotifiedUpdate = false;

    // Check interval: 24 hours = 24 * 60 * 60 * 20 ticks = 1,728,000 ticks
    private static final long CHECK_INTERVAL = 24 * 60 * 60 * 20L;
    private static final String MODRINTH_API_BASE = "https://api.modrinth.com/v2/project/vote2sleep/version";
    private static final String GITHUB_DOWNLOAD_URL = "https://github.com/K1ritoz/Vote2Sleep/releases/latest";
    private static final String MODRINTH_DOWNLOAD_URL = "https://modrinth.com/plugin/vote2sleep";

    private static final Pattern MODRINTH_VERSION_PATTERN = Pattern.compile("\"version_number\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern MODRINTH_TYPE_PATTERN = Pattern.compile("\"version_type\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern GITHUB_TAG_PATTERN = Pattern.compile("\"tag_name\"\\s*:\\s*\"([^\"]+)\"");

    public UpdateChecker(Vote2Sleep plugin, String githubApiUrl) {
        this.plugin = plugin;
        this.githubApiUrl = githubApiUrl;
    }

    public void startPeriodicChecking() {
        stopPeriodicChecking();

        updateCheckTask = plugin.getPlatformAdapter().runTaskTimer(() ->
                plugin.getPlatformAdapter().runTaskAsync(() -> checkForUpdatesInternal(false)),
                CHECK_INTERVAL, CHECK_INTERVAL);

        if (plugin.getConfigManager().isDebugMode()) {
            plugin.getLogger().info("Started periodic update checking (every 24 hours)");
        }
    }

    public void stopPeriodicChecking() {
        if (updateCheckTask != null && !updateCheckTask.isCancelled()) {
            updateCheckTask.cancel();
            updateCheckTask = null;
        }
    }

    public void checkForUpdates() {
        plugin.getPlatformAdapter().runTaskAsync(() -> checkForUpdatesInternal(true));
    }

    private void checkForUpdatesInternal(boolean alwaysLog) {
        try {
            String currentVersion = PluginMetadata.getVersion(plugin);
            String latestVersion = getLatestVersion();

            if (latestVersion == null) {
                if (alwaysLog) {
                    plugin.getLogger().warning("Could not check for updates - Modrinth and GitHub APIs unavailable");
                }
                return;
            }

            if (!isNewerVersion(currentVersion, latestVersion)) {
                if (alwaysLog) {
                    plugin.getLogger().info("You are running the latest version (" + currentVersion + ")");
                }
                hasNotifiedUpdate = false;
                return;
            }

            boolean shouldNotify = !hasNotifiedUpdate || alwaysLog;
            if (shouldNotify) {
                plugin.getLogger().info("═══════════════════════════════════");
                plugin.getLogger().info("    UPDATE AVAILABLE!");
                plugin.getLogger().info("    Current: " + currentVersion);
                plugin.getLogger().info("    Latest:  " + latestVersion);
                plugin.getLogger().info("    Download (Modrinth): " + MODRINTH_DOWNLOAD_URL);
                plugin.getLogger().info("    Download (GitHub):   " + GITHUB_DOWNLOAD_URL);
                plugin.getLogger().info("═══════════════════════════════════");

                hasNotifiedUpdate = true;
            }
        } catch (Exception e) {
            if (alwaysLog) {
                plugin.getLogger().warning("Failed to check for updates: " + e.getMessage());
            }
            if (plugin.getConfigManager().isDebugMode()) {
                plugin.getLogger().log(Level.WARNING, "Update check error details", e);
            }
        }
    }

    /**
     * Queries Modrinth filtered by the server's Minecraft version first (branch-safe for 1.21.x vs 26.x),
     * falling back to GitHub Releases if Modrinth returns no match or is unreachable.
     */
    private String getLatestVersion() {
        String modrinthVersion = getLatestModrinthVersion();
        if (modrinthVersion != null) {
            return modrinthVersion;
        }
        return getLatestGitHubVersion();
    }

    private String getLatestModrinthVersion() {
        String mcVersion = getServerMinecraftVersion();
        if (mcVersion == null || mcVersion.isBlank()) {
            return null;
        }

        try {
            String filter = URLEncoder.encode("[\"" + mcVersion + "\"]", StandardCharsets.UTF_8);
            String url = MODRINTH_API_BASE + "?game_versions=" + filter;
            String json = fetchJson(url, "application/json");
            return extractLatestModrinthVersion(json);
        } catch (Exception e) {
            if (plugin.getConfigManager().isDebugMode()) {
                plugin.getLogger().warning("Modrinth update check failed, falling back to GitHub: " + e.getMessage());
            }
            return null;
        }
    }

    private String getLatestGitHubVersion() {
        try {
            String json = fetchJson(githubApiUrl, "application/vnd.github.v3+json");
            Matcher matcher = GITHUB_TAG_PATTERN.matcher(json);
            if (matcher.find()) {
                String tagName = matcher.group(1);
                return tagName.startsWith("v") ? tagName.substring(1) : tagName;
            }
        } catch (Exception e) {
            if (plugin.getConfigManager().isDebugMode()) {
                plugin.getLogger().warning("GitHub update check failed: " + e.getMessage());
            }
        }
        return null;
    }

    private String fetchJson(String targetUrl, String acceptHeader) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) URI.create(targetUrl).toURL().openConnection();
        try {
            connection.setRequestMethod("GET");
            connection.setRequestProperty("Accept", acceptHeader);
            connection.setRequestProperty("User-Agent", "Vote2Sleep-UpdateChecker/1.4.0");
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(8000);

            int responseCode = connection.getResponseCode();
            if (responseCode != 200) {
                throw new Exception("HTTP " + responseCode + " from " + targetUrl);
            }

            StringBuilder response = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    response.append(line);
                }
            }
            return response.toString();
        } finally {
            connection.disconnect();
        }
    }

    private String getServerMinecraftVersion() {
        try {
            return Bukkit.getMinecraftVersion();
        } catch (Throwable ignored) {
            try {
                return Bukkit.getBukkitVersion().split("-")[0];
            } catch (Throwable e) {
                return null;
            }
        }
    }

    /**
     * Parses a Modrinth versions JSON array and returns the highest stable {@code release} version number.
     * Tracks brace depth so nested objects (like {@code files} and {@code dependencies}) are handled cleanly.
     */
    static String extractLatestModrinthVersion(String jsonResponse) {
        if (jsonResponse == null || jsonResponse.isBlank()) {
            return null;
        }

        String bestRelease = null;
        int depth = 0;
        int objectStart = -1;
        boolean inString = false;
        boolean escaped = false;

        for (int i = 0; i < jsonResponse.length(); i++) {
            char c = jsonResponse.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '{') {
                if (depth == 0) {
                    objectStart = i;
                }
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0 && objectStart >= 0) {
                    String obj = jsonResponse.substring(objectStart, i + 1);
                    objectStart = -1;

                    Matcher versionMatcher = MODRINTH_VERSION_PATTERN.matcher(obj);
                    if (!versionMatcher.find()) {
                        continue;
                    }
                    Matcher typeMatcher = MODRINTH_TYPE_PATTERN.matcher(obj);
                    String versionType = typeMatcher.find() ? typeMatcher.group(1) : "release";
                    if (!"release".equalsIgnoreCase(versionType)) {
                        continue;
                    }
                    String normalized = normalizeVersion(versionMatcher.group(1));
                    if (bestRelease == null || isNewerVersion(bestRelease, normalized)) {
                        bestRelease = normalized;
                    }
                }
            }
        }

        return bestRelease;
    }

    private static String normalizeVersion(String version) {
        if (version == null) {
            return "";
        }
        String trimmed = version.trim();
        return trimmed.startsWith("v") ? trimmed.substring(1) : trimmed;
    }

    static boolean isNewerVersion(String current, String latest) {
        if (current == null || latest == null) {
            return false;
        }
        try {
            String cleanCurrent = normalizeVersion(current).split("-")[0];
            String cleanLatest = normalizeVersion(latest).split("-")[0];

            String[] currentParts = cleanCurrent.split("\\.");
            String[] latestParts = cleanLatest.split("\\.");

            int maxLength = Math.max(currentParts.length, latestParts.length);

            for (int i = 0; i < maxLength; i++) {
                int currentPart = i < currentParts.length ? parseVersionPart(currentParts[i]) : 0;
                int latestPart = i < latestParts.length ? parseVersionPart(latestParts[i]) : 0;

                if (latestPart > currentPart) {
                    return true;
                } else if (latestPart < currentPart) {
                    return false;
                }
            }

            return false;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static int parseVersionPart(String versionPart) {
        String numericPart = versionPart.replaceAll("[^0-9]", "");
        return numericPart.isEmpty() ? 0 : Integer.parseInt(numericPart);
    }
}
