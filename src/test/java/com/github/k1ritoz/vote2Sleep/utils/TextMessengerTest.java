package com.github.k1ritoz.vote2Sleep.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TextMessengerTest {

    @Test
    void convertsLegacyAmpersandCodesToMiniMessage() {
        assertEquals("<green><bold>Hello", TextMessenger.convertLegacyToMiniMessage("&a&lHello"));
        assertEquals("<dark_gray>[<aqua>Vote2Sleep<dark_gray>] <reset>",
                TextMessenger.convertLegacyToMiniMessage("&8[&bVote2Sleep&8] &r"));
    }

    @Test
    void convertsHexCodesAndPreservesMiniMessageTags() {
        assertEquals("<#12abEF>Custom <gradient:#ff0000:#00ff00>text</gradient>",
                TextMessenger.convertLegacyToMiniMessage("&#12abEFCustom <gradient:#ff0000:#00ff00>text</gradient>"));
    }

    @Test
    void preservesLiteralAmpersands() {
        assertEquals("Night & Storm", TextMessenger.convertLegacyToMiniMessage("Night & Storm"));
        assertEquals("https://example.com?a=1&b=2", TextMessenger.convertLegacyToMiniMessage("https://example.com?a=1&b=2"));
    }

    @Test
    void spigotFallbackStripsMiniMessageTagsAndTranslatesLegacyAndHex() {
        String formatted = TextMessenger.formatSpigotLegacy("<gradient:#ff0000:#00ff00>&aHello &#112233World</gradient>");
        assertFalse(formatted.contains("<gradient"));
        assertTrue(formatted.contains("§aHello "));
        assertTrue(formatted.contains("§x§1§1§2§2§3§3World"));
    }
}
