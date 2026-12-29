package com.github.k1ritoz.vote2Sleep.managers;

import com.github.k1ritoz.vote2Sleep.Vote2Sleep;
import com.github.k1ritoz.vote2Sleep.api.events.SleepVoteEvent;
import com.github.k1ritoz.vote2Sleep.config.ConfigurationManager;
import com.github.k1ritoz.vote2Sleep.platform.PlatformAdapter;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.scheduler.BukkitTask;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SleepVoteManagerTest {

    private Vote2Sleep plugin;
    private ConfigurationManager config;
    private HooksManager hooks;
    private MessageManager messages;
    private EffectsManager effects;
    private DawnAnimationManager dawn;
    private PlatformAdapter platform;
    private PluginManager pluginManager;
    private World world;
    private MockedStatic<org.bukkit.Bukkit> bukkitMock;
    private SleepVoteManager manager;

    @BeforeEach
    void setUp() {
        plugin = mock(Vote2Sleep.class);
        config = mock(ConfigurationManager.class);
        hooks = mock(HooksManager.class);
        messages = mock(MessageManager.class);
        effects = mock(EffectsManager.class);
        dawn = mock(DawnAnimationManager.class);
        platform = mock(PlatformAdapter.class);
        pluginManager = mock(PluginManager.class);
        world = mock(World.class);

        when(plugin.getConfigManager()).thenReturn(config);
        when(plugin.getHooksManager()).thenReturn(hooks);
        when(plugin.getMessageManager()).thenReturn(messages);
        when(plugin.getEffectsManager()).thenReturn(effects);
        when(plugin.getDawnAnimationManager()).thenReturn(dawn);
        when(plugin.getPlatformAdapter()).thenReturn(platform);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("Vote2SleepTest"));

        when(config.isWorldEnabled(world)).thenReturn(true);
        when(config.isNightSkipAllowed()).thenReturn(true);
        when(config.isStormSkipAllowed()).thenReturn(true);
        when(config.isAfkDetectionEnabled()).thenReturn(true);
        when(config.shouldPreventAfkVoting()).thenReturn(true);
        when(config.getVotePercentage(world)).thenReturn(0.5);
        when(config.getMinimumPlayers()).thenReturn(1);
        when(config.getMaximumPlayers()).thenReturn(-1);
        when(config.getVoteCooldownSeconds()).thenReturn(10);
        when(config.getSkipDelaySeconds()).thenReturn(3);
        when(config.getVoteTimeoutSeconds()).thenReturn(60);
        when(config.getExemptGameModes()).thenReturn(List.of("SPECTATOR", "CREATIVE"));
        when(config.getExemptPermissions()).thenReturn(List.of("vote2sleep.exempt"));
        when(config.isBossBarEnabled()).thenReturn(false);
        when(config.isActionBarEnabled()).thenReturn(false);

        when(dawn.isAnimating(world)).thenReturn(false);
        when(world.getUID()).thenReturn(UUID.randomUUID());
        when(world.getName()).thenReturn("world");
        when(world.getTime()).thenReturn(14000L);
        when(world.getKey()).thenReturn(NamespacedKey.minecraft("overworld"));

        BukkitTask fakeTask = mock(BukkitTask.class);
        when(fakeTask.isCancelled()).thenReturn(false);
        when(platform.runTaskLater(any(Runnable.class), anyLong())).thenReturn(fakeTask);
        when(platform.runTaskTimerForWorld(eq(world), any(), anyLong(), anyLong())).thenReturn(fakeTask);

        bukkitMock = mockStatic(org.bukkit.Bukkit.class);
        Server server = mock(Server.class);
        bukkitMock.when(org.bukkit.Bukkit::getServer).thenReturn(server);
        bukkitMock.when(org.bukkit.Bukkit::getPluginManager).thenReturn(pluginManager);

        manager = new SleepVoteManager(plugin);
    }

    @AfterEach
    void tearDown() {
        bukkitMock.close();
    }

    private Player mockPlayer(String name, GameMode mode, boolean npc, boolean afk) {
        Player p = mock(Player.class);
        UUID id = UUID.randomUUID();
        when(p.getUniqueId()).thenReturn(id);
        when(p.getName()).thenReturn(name);
        when(p.getWorld()).thenReturn(world);
        when(p.getLocation()).thenReturn(new org.bukkit.Location(world, 0, 64, 0));
        when(p.getGameMode()).thenReturn(mode);
        when(p.isOnline()).thenReturn(true);
        when(p.hasPermission(anyString())).thenReturn(false);
        when(hooks.isNpc(p)).thenReturn(npc);
        when(hooks.isPlayerAfk(p)).thenReturn(afk);
        bukkitMock.when(() -> org.bukkit.Bukkit.getPlayer(id)).thenReturn(p);
        return p;
    }

    @Test
    void excludesNpcsAfkAndExemptPlayersFromRequiredVotes() {
        Player active1 = mockPlayer("Alice", GameMode.SURVIVAL, false, false);
        Player active2 = mockPlayer("Bob", GameMode.SURVIVAL, false, false);
        Player npc = mockPlayer("ShopNPC", GameMode.SURVIVAL, true, false);
        Player afk = mockPlayer("Idle", GameMode.SURVIVAL, false, true);
        Player creative = mockPlayer("Builder", GameMode.CREATIVE, false, false);

        when(world.getPlayers()).thenReturn(List.of(active1, active2, npc, afk, creative));

        assertEquals(2, manager.getRealPlayers(world).contains(npc) ? -1 : manager.getEligiblePlayerCount(world));
        assertEquals(1, manager.getRequiredVotes(world)); // ceil(2 * 0.5) = 1
    }

    @Test
    void checksRuleExemptionBeforeAfkMessage() {
        Player creativeAndAfk = mockPlayer("Builder", GameMode.CREATIVE, false, true);
        when(world.getPlayers()).thenReturn(List.of(creativeAndAfk));

        manager.startSleepVote(creativeAndAfk);

        verify(messages).sendMessage(creativeAndAfk, "player-exempt");
        verify(messages, never()).sendMessage(creativeAndAfk, "player-afk");
    }

    @Test
    void enforcesCooldownOnRevoteWithoutBlockingUnvote() {
        Player p1 = mockPlayer("Alice", GameMode.SURVIVAL, false, false);
        Player p2 = mockPlayer("Bob", GameMode.SURVIVAL, false, false);
        Player p3 = mockPlayer("Charlie", GameMode.SURVIVAL, false, false);
        when(world.getPlayers()).thenReturn(List.of(p1, p2, p3));

        manager.startSleepVote(p1);
        assertTrue(manager.hasPlayerVoted(p1));

        // Removing vote must NOT be blocked by cooldown
        manager.removeSleepVote(p1);
        assertFalse(manager.hasPlayerVoted(p1));

        // Re-voting immediately MUST be blocked by cooldown
        manager.startSleepVote(p1);
        assertFalse(manager.hasPlayerVoted(p1));
        verify(messages).sendMessage(eq(p1), eq("vote-cooldown"), anyMap());
    }

    @Test
    void doesNotResetSkipCountdownOnAdditionalVotes() {
        Player p1 = mockPlayer("Alice", GameMode.SURVIVAL, false, false);
        Player p2 = mockPlayer("Bob", GameMode.SURVIVAL, false, false);
        when(world.getPlayers()).thenReturn(List.of(p1, p2));

        manager.startSleepVote(p1); // Meets 50% (1/2) -> schedules skip once
        manager.startSleepVote(p2); // Already counting down -> must NOT reschedule

        // scheduleNightSkip schedules 2 delayed tasks (the skip task + the 1-tick countdown message)
        verify(platform, times(2)).runTaskLater(any(Runnable.class), anyLong());
    }

    @Test
    void reevaluatesVotesWhenNonVoterLeaves() {
        Player p1 = mockPlayer("Alice", GameMode.SURVIVAL, false, false);
        Player p2 = mockPlayer("Bob", GameMode.SURVIVAL, false, false);
        Player p3 = mockPlayer("Charlie", GameMode.SURVIVAL, false, false);
        when(world.getPlayers()).thenReturn(List.of(p1, p2, p3));

        manager.startSleepVote(p1); // 1/2 required (ceil(3*0.5)=2) -> no skip yet
        verify(platform, never()).runTaskLater(any(Runnable.class), eq(60L));

        // Non-voter leaves -> only 2 eligible remain, 1/1 required -> skip should now schedule!
        when(world.getPlayers()).thenReturn(List.of(p1, p2));
        manager.reevaluateVotes(world);
        verify(platform, times(1)).runTaskLater(any(Runnable.class), eq(60L));
    }

    @Test
    void excludesVanishedPlayersFromEligibilityAndVisibleCount() {
        Player visible1 = mockPlayer("Alice", GameMode.SURVIVAL, false, false);
        Player visible2 = mockPlayer("Bob", GameMode.SURVIVAL, false, false);
        Player vanished = mockPlayer("Admin", GameMode.SURVIVAL, false, false);
        when(hooks.isVanished(vanished)).thenReturn(true);
        when(world.getPlayers()).thenReturn(List.of(visible1, visible2, vanished));

        assertEquals(2, manager.getEligiblePlayerCount(world));
        assertEquals(2, manager.getVisibleRealPlayers(world).size());
        assertEquals(1, manager.getRequiredVotes(world));
    }

    @Test
    void firesSleepVoteEventWhenVoteIsCast() {
        Player p1 = mockPlayer("Alice", GameMode.SURVIVAL, false, false);
        Player p2 = mockPlayer("Bob", GameMode.SURVIVAL, false, false);
        when(world.getPlayers()).thenReturn(List.of(p1, p2));

        manager.startSleepVote(p1);

        verify(pluginManager, atLeastOnce()).callEvent(any(SleepVoteEvent.class));
    }

    @Test
    void skipsNightOnlyIfStillCanSleepWhenCountdownEnds() {
        Player p1 = mockPlayer("Alice", GameMode.SURVIVAL, false, false);
        when(world.getPlayers()).thenReturn(List.of(p1));
        when(world.getTime()).thenReturn(14000L);

        ArgumentCaptor<Runnable> runnableCaptor = ArgumentCaptor.forClass(Runnable.class);
        manager.startSleepVote(p1);
        verify(platform).runTaskLater(runnableCaptor.capture(), eq(60L));

        // Dawn breaks naturally before the countdown expires
        when(world.getTime()).thenReturn(1000L);
        when(world.hasStorm()).thenReturn(false);
        when(world.isThundering()).thenReturn(false);

        runnableCaptor.getValue().run();

        assertEquals(0, manager.getCurrentVotes(world));
        verify(world, never()).setFullTime(anyLong());
    }

    @Test
    void unvotePlayerHandlesNotVotedAndVotedStates() {
        Player p1 = mockPlayer("Alice", GameMode.SURVIVAL, false, false);
        Player p2 = mockPlayer("Bob", GameMode.SURVIVAL, false, false);
        Player p3 = mockPlayer("Charlie", GameMode.SURVIVAL, false, false);
        when(world.getPlayers()).thenReturn(List.of(p1, p2, p3));

        manager.unvotePlayer(p1);
        verify(messages).sendMessage(p1, "not-voted");

        manager.startSleepVote(p1);
        assertTrue(manager.hasPlayerVoted(p1));
        manager.unvotePlayer(p1);
        assertFalse(manager.hasPlayerVoted(p1));
    }

    @Test
    @SuppressWarnings("unchecked")
    void unloadWorldRemovesBossBarReference() throws Exception {
        BossBar bar = mock(BossBar.class);
        Field field = SleepVoteManager.class.getDeclaredField("worldBossBars");
        field.setAccessible(true);
        Map<UUID, BossBar> bossBars = (Map<UUID, BossBar>) field.get(manager);
        bossBars.put(world.getUID(), bar);

        manager.unloadWorld(world);

        assertFalse(bossBars.containsKey(world.getUID()));
        verify(bar, atLeastOnce()).removeAll();
    }
}
