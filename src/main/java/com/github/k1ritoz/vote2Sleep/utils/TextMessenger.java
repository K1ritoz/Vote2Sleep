package com.github.k1ritoz.vote2Sleep.utils;

import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cross-platform text formatter and sender.
 * Uses Paper Adventure/MiniMessage when available, with a safe legacy fallback for Spigot/Bukkit.
 * Supports both MiniMessage tags and legacy '&amp;' / '&amp;#RRGGBB' color codes.
 */
public final class TextMessenger {

    private static final Pattern LEGACY_HEX_PATTERN = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final Pattern SECTION_HEX_PATTERN = Pattern.compile("§x(§[0-9a-fA-F]){6}");
    private static final Pattern URL_PATTERN = Pattern.compile("https?://\\S+");
    private static final Pattern MINI_TAG_PATTERN = Pattern.compile("<[^>]+>");

    private static final Map<Character, String> LEGACY_TO_MINI_TAG = Map.ofEntries(
            Map.entry('0', "<black>"),
            Map.entry('1', "<dark_blue>"),
            Map.entry('2', "<dark_green>"),
            Map.entry('3', "<dark_aqua>"),
            Map.entry('4', "<dark_red>"),
            Map.entry('5', "<dark_purple>"),
            Map.entry('6', "<gold>"),
            Map.entry('7', "<gray>"),
            Map.entry('8', "<dark_gray>"),
            Map.entry('9', "<blue>"),
            Map.entry('a', "<green>"),
            Map.entry('b', "<aqua>"),
            Map.entry('c', "<red>"),
            Map.entry('d', "<light_purple>"),
            Map.entry('e', "<yellow>"),
            Map.entry('f', "<white>"),
            Map.entry('k', "<obfuscated>"),
            Map.entry('l', "<bold>"),
            Map.entry('m', "<strikethrough>"),
            Map.entry('n', "<underlined>"),
            Map.entry('o', "<italic>"),
            Map.entry('r', "<reset>")
    );

    private static final boolean ADVENTURE_AVAILABLE = detectAdventure();

    private TextMessenger() {
    }

    public static boolean isAdventureAvailable() {
        return ADVENTURE_AVAILABLE;
    }

    private static boolean detectAdventure() {
        try {
            Class<?> componentClass = Class.forName("net.kyori.adventure.text.Component");
            Class.forName("net.kyori.adventure.text.minimessage.MiniMessage");
            Class.forName("net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer");
            Class.forName("net.kyori.adventure.title.Title");
            Player.class.getMethod("sendActionBar", componentClass);
            CommandSender.class.getMethod("sendMessage", componentClass);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Converts legacy '&amp;' / '&amp;#RRGGBB' (and '§') formatting codes into MiniMessage tags
     * while preserving existing MiniMessage tags and literal '&amp;' characters (e.g. "A &amp; B", URLs).
     */
    public static String convertLegacyToMiniMessage(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }

        // Preserve URLs verbatim so query params like ?a=1&b=2 are not treated as color codes
        Matcher urlMatcher = URL_PATTERN.matcher(input);
        StringBuilder out = new StringBuilder(input.length() + 16);
        int lastEnd = 0;
        while (urlMatcher.find()) {
            out.append(convertSegmentToMiniMessage(input.substring(lastEnd, urlMatcher.start())));
            out.append(urlMatcher.group());
            lastEnd = urlMatcher.end();
        }
        out.append(convertSegmentToMiniMessage(input.substring(lastEnd)));
        return out.toString();
    }

    private static String convertSegmentToMiniMessage(String input) {
        if (input.isEmpty()) {
            return "";
        }

        // Convert &#RRGGBB -> <#RRGGBB>
        String step1 = LEGACY_HEX_PATTERN.matcher(input).replaceAll("<#$1>");

        // Convert §x§R§R§G§G§B§B -> <#RRGGBB>
        Matcher sectionHexMatcher = SECTION_HEX_PATTERN.matcher(step1);
        StringBuilder hexResolved = new StringBuilder(step1.length());
        while (sectionHexMatcher.find()) {
            String seq = sectionHexMatcher.group();
            StringBuilder hex = new StringBuilder(6);
            for (int i = 3; i < seq.length(); i += 2) {
                hex.append(seq.charAt(i));
            }
            sectionHexMatcher.appendReplacement(hexResolved, "<#" + hex + ">");
        }
        sectionHexMatcher.appendTail(hexResolved);

        String source = hexResolved.toString();
        StringBuilder result = new StringBuilder(source.length() + 16);

        for (int i = 0; i < source.length(); i++) {
            char c = source.charAt(i);
            if ((c == '&' || c == '§') && i + 1 < source.length()) {
                char code = Character.toLowerCase(source.charAt(i + 1));
                String tag = LEGACY_TO_MINI_TAG.get(code);
                if (tag != null) {
                    result.append(tag);
                    i++;
                    continue;
                }
            }
            result.append(c);
        }

        return result.toString();
    }

    /**
     * Formats text into a legacy section-formatted string for Spigot fallback or Bukkit BossBar titles.
     */
    public static String formatLegacy(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }

        if (ADVENTURE_AVAILABLE) {
            return AdventureMessenger.toLegacySection(input);
        }

        return formatSpigotLegacy(input);
    }

    @SuppressWarnings("deprecation")
    public static String formatSpigotLegacy(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }

        String stripped = MINI_TAG_PATTERN.matcher(input).replaceAll("");
        Matcher matcher = LEGACY_HEX_PATTERN.matcher(stripped);
        StringBuilder sb = new StringBuilder(stripped.length() + 16);
        while (matcher.find()) {
            String hex = matcher.group(1);
            StringBuilder replacement = new StringBuilder("§x");
            for (char ch : hex.toCharArray()) {
                replacement.append('§').append(ch);
            }
            matcher.appendReplacement(sb, replacement.toString());
        }
        matcher.appendTail(sb);
        return ChatColor.translateAlternateColorCodes('&', sb.toString());
    }

    public static void sendMessage(CommandSender sender, String input) {
        if (sender == null || input == null || input.isEmpty()) {
            return;
        }

        if (ADVENTURE_AVAILABLE) {
            AdventureMessenger.sendMessage(sender, input);
        } else {
            sender.sendMessage(formatSpigotLegacy(input));
        }
    }

    public static void sendClickableMessage(CommandSender sender, String input, String command, String hoverText) {
        if (sender == null || input == null || input.isEmpty()) {
            return;
        }

        if (ADVENTURE_AVAILABLE) {
            AdventureMessenger.sendClickableMessage(sender, input, command, hoverText);
        } else {
            sender.sendMessage(formatSpigotLegacy(input));
        }
    }

    @SuppressWarnings("deprecation")
    public static void sendActionBar(Player player, String input) {
        if (player == null || input == null || input.isEmpty()) {
            return;
        }

        if (ADVENTURE_AVAILABLE) {
            AdventureMessenger.sendActionBar(player, input);
            return;
        }

        String legacy = formatSpigotLegacy(input);
        try {
            player.spigot().sendMessage(
                    net.md_5.bungee.api.ChatMessageType.ACTION_BAR,
                    net.md_5.bungee.api.chat.TextComponent.fromLegacyText(legacy)
            );
        } catch (Exception e) {
            player.sendMessage(legacy);
        }
    }

    @SuppressWarnings("deprecation")
    public static void sendTitle(Player player, String title, String subtitle, int fadeInTicks, int stayTicks, int fadeOutTicks) {
        if (player == null) {
            return;
        }

        String safeTitle = title == null ? "" : title;
        String safeSubtitle = subtitle == null ? "" : subtitle;

        if (ADVENTURE_AVAILABLE) {
            AdventureMessenger.sendTitle(player, safeTitle, safeSubtitle, fadeInTicks, stayTicks, fadeOutTicks);
        } else {
            player.sendTitle(formatSpigotLegacy(safeTitle), formatSpigotLegacy(safeSubtitle),
                    Math.max(0, fadeInTicks), Math.max(0, stayTicks), Math.max(0, fadeOutTicks));
        }
    }
}
