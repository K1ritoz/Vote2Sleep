package com.github.k1ritoz.vote2Sleep.platform;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MinecraftVersionTest {

    @Test
    void supportsMinecraft1214AndNewer() {
        assertTrue(MinecraftVersion.isSupportedVersion("1.21.4"));
        assertTrue(MinecraftVersion.isSupportedVersion("1.21.10"));
        assertTrue(MinecraftVersion.isSupportedVersion("1.21.11"));
        assertTrue(MinecraftVersion.isSupportedVersion("26.1.2"));
    }

    @Test
    void rejectsOlderVersions() {
        assertFalse(MinecraftVersion.isSupportedVersion("1.21.3"));
        assertFalse(MinecraftVersion.isSupportedVersion("1.20.6"));
        assertFalse(MinecraftVersion.isSupportedVersion(""));
    }
}
