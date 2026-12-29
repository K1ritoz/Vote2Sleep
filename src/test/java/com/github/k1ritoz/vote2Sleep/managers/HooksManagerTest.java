package com.github.k1ritoz.vote2Sleep.managers;

import com.github.k1ritoz.vote2Sleep.Vote2Sleep;
import com.github.k1ritoz.vote2Sleep.config.ConfigurationManager;
import org.bukkit.entity.Player;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HooksManagerTest {

    @Test
    void detectsNpcAndVanishedViaMetadataAndGeneratesDiagnostics() {
        Vote2Sleep plugin = mock(Vote2Sleep.class);
        ConfigurationManager config = mock(ConfigurationManager.class);
        Plugin metaOwner = mock(Plugin.class);

        when(plugin.getConfigManager()).thenReturn(config);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("Vote2SleepTest"));
        when(config.shouldIgnoreNpcs()).thenReturn(true);
        when(config.shouldIgnoreVanished()).thenReturn(true);
        when(config.isAfkDetectionEnabled()).thenReturn(true);
        when(config.isInternalAfkDetectionEnabled()).thenReturn(true);
        when(config.getInternalAfkTimeoutSeconds()).thenReturn(300);

        HooksManager hooks = new HooksManager(plugin);

        Player npc = mock(Player.class);
        when(npc.hasMetadata("NPC")).thenReturn(true);
        assertTrue(hooks.isNpc(npc));
        assertFalse(hooks.isVanished(npc)); // NPCs never count as vanished

        Player vanished = mock(Player.class);
        when(vanished.getUniqueId()).thenReturn(UUID.randomUUID());
        when(vanished.hasMetadata("NPC")).thenReturn(false);
        when(vanished.hasMetadata("vanished")).thenReturn(true);
        when(vanished.getMetadata("vanished")).thenReturn(List.of(new FixedMetadataValue(metaOwner, true)));
        assertTrue(hooks.isVanished(vanished));

        Player visible = mock(Player.class);
        when(visible.hasMetadata("NPC")).thenReturn(false);
        when(visible.hasMetadata("vanished")).thenReturn(false);
        assertFalse(hooks.isVanished(visible));
        assertEquals(1, hooks.getVanishedPlayerCount(List.of(npc, vanished, visible)));

        List<String> diagnostics = hooks.getAfkDiagnostics(vanished);
        assertFalse(diagnostics.isEmpty());
        assertTrue(diagnostics.get(0).contains("Vanished: &eYES"));
    }
}
