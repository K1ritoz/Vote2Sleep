package com.github.k1ritoz.vote2Sleep.utils;

import org.bukkit.Bukkit;
import org.bukkit.World;

public final class WorldIdentity {

    public static final char CONFIG_PATH_SEPARATOR = '.';

    private WorldIdentity() {
    }

    public static String key(World world) {
        return world.getName();
    }

    public static String configPath(World world, String setting) {
        return "worlds" + CONFIG_PATH_SEPARATOR + key(world) + CONFIG_PATH_SEPARATOR + setting;
    }

    public static World findWorld(String query) {
        if (query == null || query.isBlank()) {
            return null;
        }
        String trimmed = query.trim();
        for (World world : Bukkit.getWorlds()) {
            if (world.getName().equalsIgnoreCase(trimmed) || world.getKey().asString().equalsIgnoreCase(trimmed)) {
                return world;
            }
        }
        return null;
    }
}
