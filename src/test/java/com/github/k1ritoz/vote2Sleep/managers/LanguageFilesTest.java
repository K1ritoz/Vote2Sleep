package com.github.k1ritoz.vote2Sleep.managers;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

class LanguageFilesTest {

    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\{[a-z_]+}");

    private YamlConfiguration loadResource(String lang) {
        String fileName = "messages_" + lang + ".yml";
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(fileName)) {
            assertNotNull(stream, "Missing bundled language file: " + fileName);
            return YamlConfiguration.loadConfiguration(new InputStreamReader(stream, StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new RuntimeException("Failed to load " + fileName, e);
        }
    }

    private Map<String, String> flattenLeafStrings(ConfigurationSection section, String prefix) {
        Map<String, String> map = new TreeMap<>();
        for (String key : section.getKeys(false)) {
            String fullKey = prefix.isEmpty() ? key : prefix + "." + key;
            if (section.isConfigurationSection(key)) {
                ConfigurationSection child = section.getConfigurationSection(key);
                if (child != null) {
                    map.putAll(flattenLeafStrings(child, fullKey));
                }
            } else {
                map.put(fullKey, String.valueOf(section.get(key)));
            }
        }
        return map;
    }

    private Set<String> extractPlaceholders(String text) {
        Set<String> tokens = new TreeSet<>();
        Matcher matcher = PLACEHOLDER_PATTERN.matcher(text);
        while (matcher.find()) {
            tokens.add(matcher.group());
        }
        return tokens;
    }

    @Test
    void allBundledLanguagesMatchEnglishKeysVersionAndPlaceholders() {
        YamlConfiguration en = loadResource("en");
        Map<String, String> enEntries = flattenLeafStrings(en, "");
        assertEquals("4", en.getString("message-version"));

        for (String lang : MessageManager.BUNDLED_LANGUAGES) {
            YamlConfiguration current = loadResource(lang);
            Map<String, String> currentEntries = flattenLeafStrings(current, "");

            assertEquals("4", current.getString("message-version"),
                    "message-version mismatch in messages_" + lang + ".yml");
            assertEquals(enEntries.keySet(), currentEntries.keySet(),
                    "Key set mismatch in messages_" + lang + ".yml");

            for (Map.Entry<String, String> entry : enEntries.entrySet()) {
                String key = entry.getKey();
                Set<String> expectedPlaceholders = extractPlaceholders(entry.getValue());
                Set<String> actualPlaceholders = extractPlaceholders(currentEntries.get(key));
                assertEquals(expectedPlaceholders, actualPlaceholders,
                        "Placeholder mismatch for key '" + key + "' in messages_" + lang + ".yml");
            }
        }
    }
}
