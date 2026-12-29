package com.github.k1ritoz.vote2Sleep.managers;

import com.github.k1ritoz.vote2Sleep.Vote2Sleep;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;

public class HooksManager {

    private static final String[] AFK_METHOD_NAMES = {"isAfk", "isAFK", "getAfk", "getAFK"};
    private static final String[] VANISH_METHOD_NAMES = {"isVanished", "isHidden", "getVanished"};
    private static final String[] AFK_METADATA_KEYS = {"afk", "AFK", "isAfk", "is_afk", "essentials_afk", "cmi_afk"};
    private static final String[] GENERIC_AFK_METHOD_NAMES = {
            "isAfk", "isAFK", "isPlayerAfk", "isPlayerAFK",
            "getAfk", "getAFK", "getPlayerAfk", "getPlayerAFK"
    };
    private static final String[] GENERIC_TARGET_METHOD_NAMES = {
            "getAPI", "getApi", "getAfkManager", "getAFKManager", "getPlayerManager", "getUserManager"
    };
    private static final String[] GENERIC_USER_METHOD_NAMES = {"getUser", "getPlayerData", "getAfkPlayer", "getAFKPlayer"};

    private final Vote2Sleep plugin;
    private final List<AfkHook> afkHooks = new CopyOnWriteArrayList<>();
    private final ConcurrentMap<UUID, Long> lastActivityByPlayer = new ConcurrentHashMap<>();
    private final ConcurrentMap<Class<?>, Optional<Method>> afkMethodCache = new ConcurrentHashMap<>();
    private final ConcurrentMap<Class<?>, Optional<Method>> vanishMethodCache = new ConcurrentHashMap<>();
    private final ThreadLocal<Boolean> resolvingPlaceholderAfk = ThreadLocal.withInitial(() -> false);

    private volatile boolean placeholderAPIHooked = false;
    private volatile Vote2SleepPlaceholders placeholderExpansion = null;
    private volatile Method placeholderApiSetMethod = null;

    private volatile boolean citizensHooked = false;
    private volatile Method citizensGetNpcRegistryMethod = null;
    private volatile Method citizensIsNpcMethod = null;

    private volatile Plugin essentialsPlugin = null;
    private volatile Method essentialsGetUserByPlayer = null;
    private volatile Method essentialsGetUserByName = null;

    private volatile Plugin cmiPlugin = null;
    private volatile Method cmiGetInstanceMethod = null;
    private volatile Method cmiGetPlayerManagerMethod = null;
    private volatile Method cmiGetUserByUuid = null;
    private volatile Method cmiGetUserByPlayer = null;
    private volatile Method cmiGetUserByName = null;

    public HooksManager(Vote2Sleep plugin) {
        this.plugin = plugin;
    }

    public void initializeHooks() {
        initializePlaceholderAPI();
        initializeNpcHooks();
        initializeAfkHooks();

        plugin.getLogger().info("Hooks initialized - PlaceholderAPI: " + placeholderAPIHooked +
                ", Citizens: " + citizensHooked +
                ", AFK hooks: " + getAfkHookNames());
    }

    private void initializeNpcHooks() {
        citizensHooked = false;
        citizensGetNpcRegistryMethod = null;
        citizensIsNpcMethod = null;

        if (!plugin.getConfigManager().shouldIgnoreNpcs()) {
            return;
        }

        Plugin citizens = getEnabledPlugin("Citizens");
        if (citizens == null) {
            return;
        }

        try {
            Class<?> citizensApiClass = Class.forName("net.citizensnpcs.api.CitizensAPI");
            Method getRegistry = citizensApiClass.getMethod("getNPCRegistry");
            Class<?> npcRegistryClass = Class.forName("net.citizensnpcs.api.npc.NPCRegistry");
            Method isNpc = npcRegistryClass.getMethod("isNPC", Entity.class);
            this.citizensGetNpcRegistryMethod = getRegistry;
            this.citizensIsNpcMethod = isNpc;
            this.citizensHooked = true;
            plugin.getLogger().info("Citizens NPC hook enabled");
        } catch (ReflectiveOperationException e) {
            if (plugin.getConfigManager().isDebugMode()) {
                plugin.getLogger().warning("Could not hook into Citizens API, falling back to NPC metadata: " + e.getMessage());
            }
        }
    }

    public boolean isNpc(Player player) {
        if (player == null || !plugin.getConfigManager().shouldIgnoreNpcs()) {
            return false;
        }

        if (player.hasMetadata("NPC")) {
            return true;
        }

        if (citizensHooked && citizensGetNpcRegistryMethod != null && citizensIsNpcMethod != null) {
            try {
                Object registry = citizensGetNpcRegistryMethod.invoke(null);
                if (registry != null && Boolean.TRUE.equals(citizensIsNpcMethod.invoke(registry, player))) {
                    return true;
                }
            } catch (ReflectiveOperationException e) {
                if (plugin.getConfigManager().isDebugMode()) {
                    plugin.getLogger().warning("Citizens NPC check failed for " + player.getName() + ": " + e.getMessage());
                }
            }
        }

        return false;
    }

    @SuppressWarnings("deprecation")
    public boolean isVanished(Player player) {
        if (player == null || !plugin.getConfigManager().shouldIgnoreVanished() || isNpc(player)) {
            return false;
        }

        // Standard metadata flag used by SuperVanish, PremiumVanish, EssentialsX, CMI, VanishNoPacket, etc.
        if (player.hasMetadata("vanished")) {
            for (MetadataValue meta : player.getMetadata("vanished")) {
                if (meta != null && meta.asBoolean()) {
                    return true;
                }
            }
        }

        if (essentialsPlugin != null) {
            Object user = getEssentialsUser(player);
            if (Boolean.TRUE.equals(invokeCachedBoolean(user, vanishMethodCache, VANISH_METHOD_NAMES).orElse(false))) {
                return true;
            }
        }

        if (cmiPlugin != null) {
            Object user = getCmiUser(player);
            if (Boolean.TRUE.equals(invokeCachedBoolean(user, vanishMethodCache, VANISH_METHOD_NAMES).orElse(false))) {
                return true;
            }
        }

        return false;
    }

    public int getVanishedPlayerCount(Iterable<Player> players) {
        int count = 0;
        for (Player player : players) {
            if (!isNpc(player) && isVanished(player)) {
                count++;
            }
        }
        return count;
    }

    public void handlePluginEnable(String pluginName) {
        if (pluginName == null || pluginName.equalsIgnoreCase(plugin.getName())) {
            return;
        }

        Set<String> watched = new HashSet<>(Set.of(
                "PlaceholderAPI", "Essentials", "CMI", "Citizens", "FancyNpcs", "ZNPCsPlus",
                "SuperVanish", "PremiumVanish"
        ));
        for (String genericName : plugin.getConfigManager().getGenericAfkPluginNames()) {
            if (genericName != null && !genericName.isBlank()) {
                watched.add(genericName);
            }
        }

        boolean matched = watched.stream().anyMatch(name -> name.equalsIgnoreCase(pluginName));
        if (matched) {
            plugin.getLogger().info("Detected late-loading plugin '" + pluginName + "', reinitializing hooks...");
            reinitializeHooks();
        }
    }

    private void initializePlaceholderAPI() {
        placeholderApiSetMethod = null;
        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") == null) {
            plugin.getLogger().info("PlaceholderAPI not found");
            return;
        }

        try {
            if (!Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
                plugin.getLogger().info("PlaceholderAPI found but not enabled");
                return;
            }

            Class.forName("me.clip.placeholderapi.expansion.PlaceholderExpansion");
            Class<?> placeholderAPIClass = Class.forName("me.clip.placeholderapi.PlaceholderAPI");
            placeholderApiSetMethod = placeholderAPIClass.getMethod("setPlaceholders", Player.class, String.class);

            placeholderExpansion = new Vote2SleepPlaceholders(plugin);
            if (placeholderExpansion.register()) {
                placeholderAPIHooked = true;
                plugin.getLogger().info("Successfully hooked into PlaceholderAPI");
            } else {
                plugin.getLogger().warning("Failed to register PlaceholderAPI expansion");
            }
        } catch (ClassNotFoundException e) {
            plugin.getLogger().warning("PlaceholderAPI classes not found: " + e.getMessage());
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Failed to hook into PlaceholderAPI", e);
        }
    }

    public String applyPlaceholders(Player player, String text) {
        if (!placeholderAPIHooked || placeholderApiSetMethod == null || text == null || text.isEmpty()) {
            return text;
        }

        try {
            Object result = placeholderApiSetMethod.invoke(null, player, text);
            return result instanceof String s ? s : text;
        } catch (ReflectiveOperationException e) {
            if (plugin.getConfigManager().isDebugMode()) {
                plugin.getLogger().warning("Error processing PlaceholderAPI placeholders: " + e.getMessage());
            }
            return text;
        }
    }

    private void initializeAfkHooks() {
        afkHooks.clear();
        clearPluginHandles();

        // Always cache Essentials/CMI handles when present (used for both AFK and vanish checks)
        Plugin essentials = getEnabledPlugin("Essentials");
        if (essentials != null) {
            this.essentialsPlugin = essentials;
            this.essentialsGetUserByPlayer = findMethod(essentials.getClass(), "getUser", Player.class);
            this.essentialsGetUserByName = findMethod(essentials.getClass(), "getUser", String.class);
        }

        Plugin cmi = getEnabledPlugin("CMI");
        if (cmi != null) {
            this.cmiPlugin = cmi;
            try {
                Class<?> cmiClass = Class.forName("com.Zrips.CMI.CMI");
                this.cmiGetInstanceMethod = findMethod(cmiClass, "getInstance");
            } catch (ClassNotFoundException ignored) {
                this.cmiGetInstanceMethod = null;
            }
            Object cmiInstance = resolveCmiInstance();
            if (cmiInstance != null) {
                this.cmiGetPlayerManagerMethod = findMethod(cmiInstance.getClass(), "getPlayerManager");
            }
            if (this.cmiGetPlayerManagerMethod == null) {
                this.cmiGetPlayerManagerMethod = findMethod(cmi.getClass(), "getPlayerManager");
            }
            Object playerManager = resolveCmiPlayerManager();
            if (playerManager != null) {
                this.cmiGetUserByUuid = findMethod(playerManager.getClass(), "getUser", UUID.class);
                this.cmiGetUserByPlayer = findMethod(playerManager.getClass(), "getUser", Player.class);
                this.cmiGetUserByName = findMethod(playerManager.getClass(), "getUser", String.class);
            }
        }

        if (!plugin.getConfigManager().isAfkDetectionEnabled()) {
            plugin.getLogger().info("AFK detection disabled in configuration");
            return;
        }

        if (plugin.getConfigManager().areAfkHooksEnabled()) {
            registerExternalAfkHooks();
        }

        if (plugin.getConfigManager().isInternalAfkDetectionEnabled()) {
            Bukkit.getOnlinePlayers().forEach(this::recordPlayerActivity);
            plugin.getLogger().info("Internal AFK detector enabled (fallback after " +
                    plugin.getConfigManager().getInternalAfkTimeoutSeconds() + " seconds)");
        }

        if (afkHooks.isEmpty() && !plugin.getConfigManager().isInternalAfkDetectionEnabled()) {
            plugin.getLogger().warning("AFK detection is enabled, but no external hooks or internal fallback are active");
        }
    }

    private void registerExternalAfkHooks() {
        if (plugin.getConfigManager().isEssentialsAfkHookEnabled() && essentialsPlugin != null) {
            afkHooks.add(new EssentialsAfkHook());
            plugin.getLogger().info("Essentials AFK hook enabled");
        }

        if (plugin.getConfigManager().isCmiAfkHookEnabled() && cmiPlugin != null) {
            afkHooks.add(new CmiAfkHook());
            plugin.getLogger().info("CMI AFK hook enabled");
        }

        if (plugin.getConfigManager().isPlaceholderApiAfkHookEnabled() && placeholderAPIHooked) {
            afkHooks.add(new PlaceholderApiAfkHook());
            plugin.getLogger().info("PlaceholderAPI AFK hook enabled");
        }

        for (String pluginName : plugin.getConfigManager().getGenericAfkPluginNames()) {
            Plugin genericPlugin = getEnabledPlugin(pluginName);
            if (genericPlugin != null) {
                afkHooks.add(new GenericPluginAfkHook(genericPlugin));
                plugin.getLogger().info(pluginName + " generic AFK hook enabled");
            }
        }

        if (plugin.getConfigManager().isMetadataAfkHookEnabled()) {
            afkHooks.add(new MetadataAfkHook());
            plugin.getLogger().info("Generic metadata AFK hook enabled");
        }

        if (plugin.getConfigManager().isSleepingIgnoredAfkHookEnabled()) {
            afkHooks.add(new SleepingIgnoredAfkHook());
            plugin.getLogger().info("Bukkit sleeping-ignored AFK hook enabled");
        }
    }

    private Plugin getEnabledPlugin(String pluginName) {
        Plugin hookedPlugin = Bukkit.getPluginManager().getPlugin(pluginName);
        if (hookedPlugin != null && Bukkit.getPluginManager().isPluginEnabled(pluginName)) {
            return hookedPlugin;
        }
        return null;
    }

    private void clearPluginHandles() {
        essentialsPlugin = null;
        essentialsGetUserByPlayer = null;
        essentialsGetUserByName = null;
        cmiPlugin = null;
        cmiGetInstanceMethod = null;
        cmiGetPlayerManagerMethod = null;
        cmiGetUserByUuid = null;
        cmiGetUserByPlayer = null;
        cmiGetUserByName = null;
        afkMethodCache.clear();
        vanishMethodCache.clear();
    }

    /**
     * Re-initialize hooks (useful for plugin reloads)
     */
    public void reinitializeHooks() {
        unregisterPlaceholderExpansion();

        placeholderAPIHooked = false;
        placeholderExpansion = null;
        placeholderApiSetMethod = null;
        citizensHooked = false;
        citizensGetNpcRegistryMethod = null;
        citizensIsNpcMethod = null;
        afkHooks.clear();
        clearPluginHandles();

        initializeHooks();
    }

    public boolean isPlayerAfk(Player player) {
        if (player == null || isNpc(player) || !plugin.getConfigManager().isAfkDetectionEnabled()) {
            return false;
        }

        boolean externalAnswered = false;
        for (AfkHook afkHook : afkHooks) {
            try {
                Optional<Boolean> status = afkHook.isAfk(player);
                if (status.isPresent()) {
                    externalAnswered = true;
                    if (status.get()) {
                        return true;
                    }
                }
            } catch (Exception e) {
                if (plugin.getConfigManager().isDebugMode()) {
                    plugin.getLogger().warning("AFK hook " + afkHook.getName() + " failed for " + player.getName() + ": " + e.getMessage());
                }
            }
        }

        if (!externalAnswered && plugin.getConfigManager().isInternalAfkDetectionEnabled()) {
            return isInternallyAfk(player);
        }

        return false;
    }

    public void recordPlayerActivity(Player player) {
        if (player == null || isNpc(player)) {
            return;
        }
        lastActivityByPlayer.put(player.getUniqueId(), System.currentTimeMillis());
    }

    public void forgetPlayerActivity(Player player) {
        if (player != null) {
            lastActivityByPlayer.remove(player.getUniqueId());
        }
    }

    public long getInactiveSeconds(Player player) {
        if (player == null) {
            return 0L;
        }
        Long lastActivity = lastActivityByPlayer.get(player.getUniqueId());
        if (lastActivity == null) {
            return 0L;
        }
        return Math.max(0L, (System.currentTimeMillis() - lastActivity) / 1000L);
    }

    public int getAfkPlayerCount(Iterable<Player> players) {
        int count = 0;
        for (Player player : players) {
            if (!isNpc(player) && !isVanished(player) && isPlayerAfk(player)) {
                count++;
            }
        }
        return count;
    }

    public List<String> getAfkHookNames() {
        if (afkHooks.isEmpty()) {
            return Collections.emptyList();
        }

        List<String> names = new ArrayList<>();
        for (AfkHook afkHook : afkHooks) {
            names.add(afkHook.getName());
        }
        return names;
    }

    /**
     * Generates per-hook diagnostic details for {@code /sleep debug [player]}.
     */
    public List<String> getAfkDiagnostics(Player player) {
        List<String> lines = new ArrayList<>();
        lines.add("&7NPC: " + (isNpc(player) ? "&eYES" : "&aNO") +
                " &8| &7Vanished: " + (isVanished(player) ? "&eYES" : "&aNO") +
                " &8| &7Final AFK: " + (isPlayerAfk(player) ? "&cYES" : "&aNO"));

        if (!plugin.getConfigManager().isAfkDetectionEnabled()) {
            lines.add("&7AFK Detection: &cDISABLED");
            return lines;
        }

        boolean externalAnswered = false;
        for (AfkHook hook : afkHooks) {
            try {
                Optional<Boolean> result = hook.isAfk(player);
                if (result.isPresent()) {
                    externalAnswered = true;
                    lines.add("&7  Hook &b" + hook.getName() + "&7: " + (result.get() ? "&cAFK (true)" : "&aACTIVE (false)"));
                } else {
                    lines.add("&7  Hook &b" + hook.getName() + "&7: &8no answer");
                }
            } catch (Exception e) {
                lines.add("&7  Hook &b" + hook.getName() + "&7: &cerror (" + e.getMessage() + ")");
            }
        }

        if (plugin.getConfigManager().isInternalAfkDetectionEnabled()) {
            long inactive = getInactiveSeconds(player);
            int timeout = plugin.getConfigManager().getInternalAfkTimeoutSeconds();
            boolean internalAfk = timeout > 0 && inactive >= timeout;
            String mode = externalAnswered ? "&8(skipped, external hook answered)" : (internalAfk ? "&cAFK" : "&aACTIVE");
            lines.add("&7  Internal fallback: &e" + inactive + "s&7/&e" + timeout + "s " + mode);
        }

        return lines;
    }

    private boolean isInternallyAfk(Player player) {
        long now = System.currentTimeMillis();
        long lastActivity = lastActivityByPlayer.computeIfAbsent(player.getUniqueId(), ignored -> now);
        long timeoutMillis = plugin.getConfigManager().getInternalAfkTimeoutSeconds() * 1000L;

        return timeoutMillis > 0 && now - lastActivity >= timeoutMillis;
    }

    private Object getEssentialsUser(Player player) {
        if (essentialsPlugin == null) {
            return null;
        }
        try {
            if (essentialsGetUserByPlayer != null) {
                Object user = essentialsGetUserByPlayer.invoke(essentialsPlugin, player);
                if (user != null) {
                    return user;
                }
            }
            if (essentialsGetUserByName != null) {
                return essentialsGetUserByName.invoke(essentialsPlugin, player.getName());
            }
        } catch (ReflectiveOperationException ignored) {
            // Ignore failed reflection invocation
        }
        return null;
    }

    private Object resolveCmiInstance() {
        if (cmiGetInstanceMethod != null) {
            try {
                Object instance = cmiGetInstanceMethod.invoke(null);
                if (instance != null) {
                    return instance;
                }
            } catch (ReflectiveOperationException ignored) {
                // Fall back to plugin instance
            }
        }
        return cmiPlugin;
    }

    private Object resolveCmiPlayerManager() {
        Object instance = resolveCmiInstance();
        if (cmiGetPlayerManagerMethod != null) {
            try {
                Object target = cmiGetPlayerManagerMethod.getDeclaringClass().isInstance(instance) ? instance : cmiPlugin;
                if (target != null) {
                    return cmiGetPlayerManagerMethod.invoke(target);
                }
            } catch (ReflectiveOperationException ignored) {
                // Fall back to uncached lookup below
            }
        }
        return invokeNoArgMethod(instance, "getPlayerManager");
    }

    private Object getCmiUser(Player player) {
        if (cmiPlugin == null) {
            return null;
        }
        Object playerManager = resolveCmiPlayerManager();
        if (playerManager == null) {
            return null;
        }
        // Populate user getter handles lazily if CMI hadn't initialized playerManager yet at hook time
        if (cmiGetUserByUuid == null && cmiGetUserByPlayer == null && cmiGetUserByName == null) {
            cmiGetUserByUuid = findMethod(playerManager.getClass(), "getUser", UUID.class);
            cmiGetUserByPlayer = findMethod(playerManager.getClass(), "getUser", Player.class);
            cmiGetUserByName = findMethod(playerManager.getClass(), "getUser", String.class);
        }
        try {
            if (cmiGetUserByUuid != null) {
                Object user = cmiGetUserByUuid.invoke(playerManager, player.getUniqueId());
                if (user != null) {
                    return user;
                }
            }
            if (cmiGetUserByPlayer != null) {
                Object user = cmiGetUserByPlayer.invoke(playerManager, player);
                if (user != null) {
                    return user;
                }
            }
            if (cmiGetUserByName != null) {
                return cmiGetUserByName.invoke(playerManager, player.getName());
            }
        } catch (ReflectiveOperationException ignored) {
            // Ignore failed reflection invocation
        }
        return null;
    }

    private Optional<Boolean> invokeCachedBoolean(Object target, Map<Class<?>, Optional<Method>> cache, String[] candidateNames) {
        if (target == null) {
            return Optional.empty();
        }
        Optional<Method> method = cache.computeIfAbsent(target.getClass(), clazz -> {
            for (String name : candidateNames) {
                Method m = findMethod(clazz, name);
                if (m != null && (m.getReturnType() == boolean.class || m.getReturnType() == Boolean.class)) {
                    return Optional.of(m);
                }
            }
            return Optional.empty();
        });
        if (method.isEmpty()) {
            return Optional.empty();
        }
        try {
            Object result = method.get().invoke(target);
            return result instanceof Boolean b ? Optional.of(b) : Optional.empty();
        } catch (ReflectiveOperationException ignored) {
            return Optional.empty();
        }
    }

    private Optional<Boolean> readAfkFlag(Object target) {
        return invokeCachedBoolean(target, afkMethodCache, AFK_METHOD_NAMES);
    }

    private Method findMethod(Class<?> clazz, String name, Class<?>... parameterTypes) {
        try {
            return clazz.getMethod(name, parameterTypes);
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private Optional<Boolean> invokeAfkMethod(Object target, String methodName, Player player) {
        Object result = invokeMethod(target, methodName, Player.class, player);
        if (result == null) {
            result = invokeMethod(target, methodName, UUID.class, player.getUniqueId());
        }
        if (result == null) {
            result = invokeMethod(target, methodName, String.class, player.getName());
        }

        if (result instanceof Boolean b) {
            return Optional.of(b);
        }

        return readAfkFlag(result);
    }

    private Object invokeMethod(Object target, String methodName, Class<?> parameterType, Object argument) {
        if (target == null) {
            return null;
        }

        Method method = findMethod(target.getClass(), methodName, parameterType);
        if (method == null) {
            return null;
        }
        try {
            return method.invoke(target, argument);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    private Object invokeNoArgMethod(Object target, String methodName) {
        if (target == null) {
            return null;
        }

        Method method = findMethod(target.getClass(), methodName);
        if (method == null) {
            return null;
        }
        try {
            return method.invoke(target);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    private Optional<Boolean> parseTextAfkValue(String rawValue, List<String> trueValues, List<String> falseValues) {
        String normalizedValue = normalizeAfkText(rawValue);
        if (normalizedValue.isEmpty()) {
            return Optional.empty();
        }

        if (matchesAfkValue(normalizedValue, trueValues)) {
            return Optional.of(true);
        }
        if (matchesAfkValue(normalizedValue, falseValues)) {
            return Optional.of(false);
        }

        return Optional.empty();
    }

    private boolean matchesAfkValue(String normalizedValue, List<String> expectedValues) {
        for (String expectedValue : expectedValues) {
            if (normalizedValue.equals(normalizeAfkText(expectedValue))) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("deprecation")
    private String normalizeAfkText(String value) {
        if (value == null) {
            return "";
        }

        return ChatColor.stripColor(value.replaceAll("(?i)&[0-9A-FK-ORX]", ""))
                .trim()
                .toLowerCase(Locale.ROOT);
    }

    public boolean isPlaceholderAPIHooked() {
        return placeholderAPIHooked;
    }

    public boolean isCitizensHooked() {
        return citizensHooked;
    }

    public void cleanup() {
        unregisterPlaceholderExpansion();
        citizensHooked = false;
        citizensGetNpcRegistryMethod = null;
        citizensIsNpcMethod = null;
        placeholderApiSetMethod = null;
        afkHooks.clear();
        clearPluginHandles();
        lastActivityByPlayer.clear();
    }

    private void unregisterPlaceholderExpansion() {
        if (placeholderExpansion != null) {
            try {
                placeholderExpansion.unregister();
                plugin.getLogger().info("PlaceholderAPI expansion unregistered");
            } catch (Exception e) {
                plugin.getLogger().warning("Error unregistering PlaceholderAPI expansion: " + e.getMessage());
            }
        }
    }

    private interface AfkHook {
        String getName();

        Optional<Boolean> isAfk(Player player);
    }

    private class EssentialsAfkHook implements AfkHook {
        @Override
        public String getName() {
            return "Essentials";
        }

        @Override
        public Optional<Boolean> isAfk(Player player) {
            return readAfkFlag(getEssentialsUser(player));
        }
    }

    private class CmiAfkHook implements AfkHook {
        @Override
        public String getName() {
            return "CMI";
        }

        @Override
        public Optional<Boolean> isAfk(Player player) {
            Object user = getCmiUser(player);
            Optional<Boolean> status = readAfkFlag(user);
            if (plugin.getConfigManager().isDebugMode()) {
                plugin.getLogger().info("CMI AFK check for " + player.getName() +
                        ": userFound=" + (user != null) + ", status=" + status.orElse(null));
            }
            return status;
        }
    }

    private class PlaceholderApiAfkHook implements AfkHook {
        @Override
        public String getName() {
            return "PlaceholderAPI";
        }

        @Override
        public Optional<Boolean> isAfk(Player player) {
            if (!placeholderAPIHooked || placeholderApiSetMethod == null || resolvingPlaceholderAfk.get()) {
                return Optional.empty();
            }

            List<String> placeholders = plugin.getConfigManager().getPlaceholderApiAfkPlaceholders();
            if (placeholders.isEmpty()) {
                return Optional.empty();
            }

            resolvingPlaceholderAfk.set(true);
            try {
                for (String placeholder : placeholders) {
                    if (placeholder == null || placeholder.isBlank() || isVote2SleepPlaceholder(placeholder)) {
                        continue;
                    }

                    String result = applyPlaceholders(player, placeholder);
                    if (result == null || placeholder.equals(result)) {
                        continue;
                    }

                    Optional<Boolean> status = parseTextAfkValue(
                            result,
                            plugin.getConfigManager().getPlaceholderApiAfkTrueValues(),
                            plugin.getConfigManager().getPlaceholderApiAfkFalseValues()
                    );
                    if (status.isPresent()) {
                        return status;
                    }
                }
            } finally {
                resolvingPlaceholderAfk.remove();
            }

            return Optional.empty();
        }

        private boolean isVote2SleepPlaceholder(String placeholder) {
            return placeholder.toLowerCase(Locale.ROOT).contains("%vote2sleep_");
        }
    }

    private class GenericPluginAfkHook implements AfkHook {
        private final Plugin hookedPlugin;

        private GenericPluginAfkHook(Plugin hookedPlugin) {
            this.hookedPlugin = hookedPlugin;
        }

        @Override
        public String getName() {
            return hookedPlugin.getName();
        }

        @Override
        public Optional<Boolean> isAfk(Player player) {
            for (Object target : getTargets()) {
                Optional<Boolean> directValue = readDirectAfkValue(target, player);
                if (directValue.isPresent()) {
                    return directValue;
                }

                Optional<Boolean> userValue = readAfkUserValue(target, player);
                if (userValue.isPresent()) {
                    return userValue;
                }
            }

            return Optional.empty();
        }

        private List<Object> getTargets() {
            List<Object> targets = new ArrayList<>();
            targets.add(hookedPlugin);

            for (String methodName : GENERIC_TARGET_METHOD_NAMES) {
                Object target = invokeNoArgMethod(hookedPlugin, methodName);
                if (target != null) {
                    targets.add(target);
                }
            }

            return targets;
        }

        private Optional<Boolean> readDirectAfkValue(Object target, Player player) {
            for (String methodName : GENERIC_AFK_METHOD_NAMES) {
                Optional<Boolean> value = invokeAfkMethod(target, methodName, player);
                if (value.isPresent()) {
                    return value;
                }
            }

            return Optional.empty();
        }

        private Optional<Boolean> readAfkUserValue(Object target, Player player) {
            for (String methodName : GENERIC_USER_METHOD_NAMES) {
                Object user = invokeMethod(target, methodName, UUID.class, player.getUniqueId());
                if (user == null) {
                    user = invokeMethod(target, methodName, Player.class, player);
                }
                if (user == null) {
                    user = invokeMethod(target, methodName, String.class, player.getName());
                }

                Optional<Boolean> value = readAfkFlag(user);
                if (value.isPresent()) {
                    return value;
                }
            }

            return Optional.empty();
        }
    }

    @SuppressWarnings("deprecation")
    private static class MetadataAfkHook implements AfkHook {
        @Override
        public String getName() {
            return "PlayerMetadata";
        }

        @Override
        public Optional<Boolean> isAfk(Player player) {
            for (String metadataKey : AFK_METADATA_KEYS) {
                if (!player.hasMetadata(metadataKey)) {
                    continue;
                }

                for (MetadataValue metadataValue : player.getMetadata(metadataKey)) {
                    Optional<Boolean> value = parseMetadataValue(metadataValue);
                    if (value.isPresent()) {
                        return value;
                    }
                }
            }

            return Optional.empty();
        }

        private Optional<Boolean> parseMetadataValue(MetadataValue metadataValue) {
            Object rawValue = metadataValue.value();
            if (rawValue instanceof Boolean b) {
                return Optional.of(b);
            }
            if (rawValue instanceof Number n) {
                return Optional.of(n.intValue() != 0);
            }

            String textValue = String.valueOf(rawValue);
            if ("true".equalsIgnoreCase(textValue) || "yes".equalsIgnoreCase(textValue) || "afk".equalsIgnoreCase(textValue)) {
                return Optional.of(true);
            }
            if ("false".equalsIgnoreCase(textValue) || "no".equalsIgnoreCase(textValue) || "active".equalsIgnoreCase(textValue)) {
                return Optional.of(false);
            }

            return Optional.empty();
        }
    }

    private static class SleepingIgnoredAfkHook implements AfkHook {
        @Override
        public String getName() {
            return "BukkitSleepingIgnored";
        }

        @Override
        public Optional<Boolean> isAfk(Player player) {
            try {
                Method method = player.getClass().getMethod("isSleepingIgnored");
                Object result = method.invoke(player);
                if (Boolean.TRUE.equals(result)) {
                    return Optional.of(true);
                }
            } catch (ReflectiveOperationException ignored) {
                return Optional.empty();
            }

            return Optional.empty();
        }
    }
}
