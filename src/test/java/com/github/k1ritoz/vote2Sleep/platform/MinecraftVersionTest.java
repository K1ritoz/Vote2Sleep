package com.github.k1ritoz.vote2Sleep.platform;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MinecraftVersionTest {

    @Test
    void supportsMinecraft261AndNewer() {
        assertTrue(MinecraftVersion.isSupportedVersion("26.1"));
        assertTrue(MinecraftVersion.isSupportedVersion("26.1.2"));
        assertTrue(MinecraftVersion.isSupportedVersion("26.2"));
        assertTrue(MinecraftVersion.isSupportedVersion("26.3"));
        assertTrue(MinecraftVersion.isSupportedVersion("26.4.1"));
    }

    @Test
    void rejectsOlderVersions() {
        assertFalse(MinecraftVersion.isSupportedVersion("1.21.11"));
        assertFalse(MinecraftVersion.isSupportedVersion("1.21.4"));
        assertFalse(MinecraftVersion.isSupportedVersion("26.0"));
        assertFalse(MinecraftVersion.isSupportedVersion(""));
    }
}
