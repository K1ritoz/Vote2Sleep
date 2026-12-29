package com.github.k1ritoz.vote2Sleep.commands;

import com.github.k1ritoz.vote2Sleep.Vote2Sleep;
import com.github.k1ritoz.vote2Sleep.utils.PluginMetadata;
import com.github.k1ritoz.vote2Sleep.utils.WorldIdentity;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class SleepCommand implements CommandExecutor, TabCompleter {

    private final Vote2Sleep plugin;

    public SleepCommand(Vote2Sleep plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {

        if (args.length == 0) {
            if (sender instanceof Player) {
                handleVoteCommand(sender);
            } else {
                sendHelpMessage(sender);
            }
            return true;
        }

        String subCommand = args[0].toLowerCase();

        switch (subCommand) {
            case "vote":
            case "v":
                return handleVoteCommand(sender);

            case "unvote":
            case "leave":
            case "remove":
                return handleUnvoteCommand(sender);

            case "status":
            case "s":
                return handleStatusCommand(sender, label, args);

            case "enable":
                return handleEnableCommand(sender, label, args);

            case "disable":
                return handleDisableCommand(sender, label, args);

            case "reload":
                return handleReloadCommand(sender);

            case "stats":
                return handleStatsCommand(sender);

            case "debug":
                return handleDebugCommand(sender, args);

            case "help":
            case "?":
                sendHelpMessage(sender);
                return true;

            case "cancel":
                return handleCancelCommand(sender, label, args);

            case "force":
                return handleForceCommand(sender, label, args);

            case "config":
                return handleConfigCommand(sender, label, args);

            case "language":
            case "lang":
                return handleLanguageCommand(sender, label, args);

            default:
                sendHelpMessage(sender);
                return true;
        }
    }

    private boolean handleVoteCommand(CommandSender sender) {
        Player player = requirePlayer(sender);
        if (player == null) {
            return true;
        }

        plugin.getVoteManager().startSleepVote(player);
        return true;
    }

    private boolean handleUnvoteCommand(CommandSender sender) {
        Player player = requirePlayer(sender);
        if (player == null) {
            return true;
        }

        plugin.getVoteManager().unvotePlayer(player);
        return true;
    }

    private Player requirePlayer(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("This command can only be used by players!");
            return null;
        }
        return player;
    }

    private World resolveWorld(CommandSender sender, String label, String[] args, String subCommand) {
        if (args.length >= 2) {
            World target = WorldIdentity.findWorld(args[1]);
            if (target == null) {
                sender.sendMessage("§cWorld not found: §e" + args[1]);
            }
            return target;
        }

        if (sender instanceof Player player) {
            return player.getWorld();
        }

        sender.sendMessage("§cUsage from console: /" + label + " " + subCommand + " <world>");
        return null;
    }

    private void sendLocalizedMessage(CommandSender sender, String key) {
        if (sender instanceof Player player) {
            plugin.getMessageManager().sendMessage(player, key);
        } else {
            plugin.getMessageManager().sendMessage(sender, key);
        }
    }

    private void sendLocalizedMessage(CommandSender sender, String key, Map<String, String> placeholders) {
        plugin.getMessageManager().sendMessage(sender, key, placeholders);
    }

    private boolean handleLanguageCommand(CommandSender sender, String label, String[] args) {
        if (!sender.hasPermission("vote2sleep.admin")) {
            sendLocalizedMessage(sender, "no-permission");
            return true;
        }

        List<String> available = plugin.getMessageManager().getAvailableLanguages();
        String joined = String.join(", ", available);

        if (args.length < 2) {
            sender.sendMessage("§7Current language: §e" + plugin.getMessageManager().getCurrentLanguage());
            sender.sendMessage("§7Available languages: §a" + joined);
            sender.sendMessage("§7Usage: §e/" + label + " language <" + String.join("|", available) + ">");
            return true;
        }

        String newLanguage = args[1].trim().toLowerCase().replace('-', '_');
        if (!newLanguage.matches("[a-z0-9_]+") || !available.contains(newLanguage)) {
            sender.sendMessage("§cInvalid language! Available: " + joined);
            return true;
        }

        if (plugin.getMessageManager().changeLanguage(newLanguage)) {
            sender.sendMessage("§aLanguage changed to: " + newLanguage);
            sender.sendMessage("§7Note: This change is temporary. Update config.yml to make it permanent.");
        } else {
            sender.sendMessage("§cFailed to change language to: " + newLanguage);
        }

        return true;
    }

    private boolean handleStatusCommand(CommandSender sender, String label, String[] args) {
        World world = resolveWorld(sender, label, args, "status");
        if (world == null) {
            return true;
        }

        if (!plugin.getConfigManager().isWorldEnabled(world)) {
            sendLocalizedMessage(sender, "world-not-enabled");
            return true;
        }

        int currentVotes = plugin.getApi().getCurrentVotes(world);
        int requiredVotes = plugin.getApi().getRequiredVotes(world);
        boolean canSleep = plugin.getApi().canSleep(world);
        double progress = plugin.getApi().getVoteProgress(world);

        sender.sendMessage(plugin.getMessageManager().getMessage("status.header"));
        sender.sendMessage(plugin.getMessageManager().getMessage("status.world",
                Map.of("world", WorldIdentity.key(world))));
        sender.sendMessage(plugin.getMessageManager().getMessage("status.current-votes",
                Map.of("current", String.valueOf(currentVotes), "required", String.valueOf(requiredVotes))));

        if (sender instanceof Player player) {
            boolean hasVoted = plugin.getApi().hasPlayerVoted(player);
            sender.sendMessage(plugin.getMessageManager().getMessage("status.you-voted",
                    Map.of("status", hasVoted ? plugin.getMessageManager().getMessage("status-yes") :
                            plugin.getMessageManager().getMessage("status-no"))));
        }

        sender.sendMessage(plugin.getMessageManager().getMessage("status.can-sleep",
                Map.of("status", canSleep ? plugin.getMessageManager().getMessage("status-yes") :
                        plugin.getMessageManager().getMessage("status-no"))));
        sender.sendMessage(plugin.getMessageManager().getMessage("status.progress",
                Map.of("progress", String.valueOf(Math.round(progress * 100)))));

        return true;
    }

    private boolean handleEnableCommand(CommandSender sender, String label, String[] args) {
        if (!sender.hasPermission("vote2sleep.enable")) {
            sendLocalizedMessage(sender, "no-permission");
            return true;
        }

        World world = resolveWorld(sender, label, args, "enable");
        if (world == null) {
            return true;
        }

        if (plugin.getConfigManager().isWorldEnabled(world)) {
            sendLocalizedMessage(sender, "already-enabled");
        } else {
            plugin.getConfigManager().enableWorld(world);
            sendLocalizedMessage(sender, "world-enabled", Map.of("world", WorldIdentity.key(world)));
        }

        return true;
    }

    private boolean handleDisableCommand(CommandSender sender, String label, String[] args) {
        if (!sender.hasPermission("vote2sleep.disable")) {
            sendLocalizedMessage(sender, "no-permission");
            return true;
        }

        World world = resolveWorld(sender, label, args, "disable");
        if (world == null) {
            return true;
        }

        if (!plugin.getConfigManager().isWorldEnabled(world)) {
            sendLocalizedMessage(sender, "already-disabled");
        } else {
            plugin.getConfigManager().disableWorld(world);
            plugin.getVoteManager().clearVotes(world);
            sendLocalizedMessage(sender, "world-disabled", Map.of("world", WorldIdentity.key(world)));
        }

        return true;
    }

    private boolean handleReloadCommand(CommandSender sender) {
        if (!sender.hasPermission("vote2sleep.reload")) {
            sendLocalizedMessage(sender, "no-permission");
            return true;
        }

        plugin.reloadPlugin();
        plugin.getVoteManager().synchronizeBossBarSettings();

        sendLocalizedMessage(sender, "reload-success");
        return true;
    }

    private boolean handleStatsCommand(CommandSender sender) {
        if (!sender.hasPermission("vote2sleep.stats")) {
            sendLocalizedMessage(sender, "no-permission");
            return true;
        }

        sender.sendMessage(plugin.getMessageManager().getMessage("stats.header"));
        sender.sendMessage(plugin.getMessageManager().getMessage("stats.plugin-version",
                Map.of("version", PluginMetadata.getVersion(plugin))));
        sender.sendMessage(plugin.getMessageManager().getMessage("stats.platform",
                Map.of("platform", plugin.getPlatformAdapter().getPlatformName())));
        sender.sendMessage(plugin.getMessageManager().getMessage("stats.enabled-worlds",
                Map.of("count", String.valueOf(plugin.getConfigManager().getEnabledWorlds().size()))));

        double[] tps = plugin.getPlatformAdapter().getTPS();
        sender.sendMessage(plugin.getMessageManager().getMessage("stats.server-tps",
                Map.of("tps", String.format("%.2f", tps[0]))));

        String dbStatus = plugin.getConfigManager().isDatabaseEnabled() ?
                plugin.getMessageManager().getMessage("status-yes") :
                plugin.getMessageManager().getMessage("status-no");
        sender.sendMessage(plugin.getMessageManager().getMessage("stats.database-status",
                Map.of("status", dbStatus)));

        return true;
    }

    private boolean handleDebugCommand(CommandSender sender, String[] args) {
        if (!sender.hasPermission("vote2sleep.admin")) {
            sendLocalizedMessage(sender, "no-permission");
            return true;
        }

        Player target = null;
        if (args.length >= 2) {
            target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                target = Bukkit.getPlayer(args[1]);
            }
            if (target == null) {
                sender.sendMessage("§cPlayer not found or offline: §e" + args[1]);
                return true;
            }
        } else if (sender instanceof Player player) {
            target = player;
        }

        plugin.getMessageManager().sendRawMessage(sender, "&b&l=== Vote2Sleep Diagnostics ===");
        plugin.getMessageManager().sendRawMessage(sender,
                "&7Version: &e" + PluginMetadata.getVersion(plugin) +
                " &8| &7Platform: &e" + plugin.getPlatformAdapter().getPlatformName());
        plugin.getMessageManager().sendRawMessage(sender,
                "&7PAPI: " + (plugin.getHooksManager().isPlaceholderAPIHooked() ? "&aON" : "&cOFF") +
                " &8| &7Citizens: " + (plugin.getHooksManager().isCitizensHooked() ? "&aON" : "&cOFF") +
                " &8| &7AFK Hooks: &e" + plugin.getHooksManager().getAfkHookNames());

        if (target != null) {
            World world = target.getWorld();
            plugin.getMessageManager().sendRawMessage(sender,
                    "&7World: &e" + WorldIdentity.key(world) +
                    " &8| &7Enabled: " + (plugin.getConfigManager().isWorldEnabled(world) ? "&aYES" : "&cNO") +
                    " &8| &7CanSleep: " + (plugin.getVoteManager().canSleep(world) ? "&aYES" : "&cNO"));
            plugin.getMessageManager().sendRawMessage(sender,
                    "&7Votes: &a" + plugin.getVoteManager().getCurrentVotes(world) +
                    "&7/&a" + plugin.getVoteManager().getRequiredVotes(world) +
                    " &8| &7Eligible: &e" + plugin.getVoteManager().getEligiblePlayerCount(world) +
                    " &8| &7Time: &e" + world.getTime() + " &7(full: &e" + world.getFullTime() + "&7)");
            plugin.getMessageManager().sendRawMessage(sender,
                    "&7Player &e" + target.getName() + "&7 (&f" + target.getGameMode().name() + "&7)" +
                    " &8| &7ExemptByRule: " + (plugin.getVoteManager().isExemptByRule(target) ? "&eYES" : "&aNO") +
                    " &8| &7Voted: " + (plugin.getVoteManager().hasPlayerVoted(target) ? "&aYES" : "&7NO"));

            for (String line : plugin.getHooksManager().getAfkDiagnostics(target)) {
                plugin.getMessageManager().sendRawMessage(sender, line);
            }
        } else {
            plugin.getMessageManager().sendRawMessage(sender, "&7Tip: Pass a player name for per-player AFK/NPC/vanish checks.");
        }

        return true;
    }

    private boolean handleCancelCommand(CommandSender sender, String label, String[] args) {
        if (!sender.hasPermission("vote2sleep.cancel")) {
            sendLocalizedMessage(sender, "no-permission");
            return true;
        }

        World world = resolveWorld(sender, label, args, "cancel");
        if (world == null) {
            return true;
        }

        plugin.getVoteManager().clearVotes(world);
        plugin.getMessageManager().sendWorldMessage(world, "votes-cancelled-by-admin",
                Map.of("admin", sender.getName()));

        return true;
    }

    private boolean handleForceCommand(CommandSender sender, String label, String[] args) {
        if (!sender.hasPermission("vote2sleep.force")) {
            sendLocalizedMessage(sender, "no-permission");
            return true;
        }

        World world = resolveWorld(sender, label, args, "force");
        if (world == null) {
            return true;
        }

        plugin.getVoteManager().forceSkip(world, sender);
        return true;
    }

    private boolean handleConfigCommand(CommandSender sender, String label, String[] args) {
        if (!sender.hasPermission("vote2sleep.config")) {
            sendLocalizedMessage(sender, "no-permission");
            return true;
        }

        if (args.length < 2) {
            sender.sendMessage("§cUsage: /" + label + " config <setting> [value]");
            sender.sendMessage("§7Available settings: vote-percentage, min-players, max-players");
            return true;
        }

        Player player = requirePlayer(sender);
        if (player == null) {
            return true;
        }

        World world = player.getWorld();
        String setting = args[1].toLowerCase();

        if (args.length == 2) {
            switch (setting) {
                case "vote-percentage":
                    double percentage = plugin.getConfigManager().getVotePercentage(world);
                    sender.sendMessage("§7Vote percentage for §e" + WorldIdentity.key(world) + "§7: §a" + (percentage * 100) + "%");
                    break;
                case "min-players":
                    int min = plugin.getConfigManager().getMinimumPlayers();
                    sender.sendMessage("§7Minimum players: §a" + min);
                    break;
                case "max-players":
                    int max = plugin.getConfigManager().getMaximumPlayers();
                    sender.sendMessage("§7Maximum players: §a" + (max == -1 ? "unlimited" : max));
                    break;
                default:
                    sender.sendMessage("§cUnknown setting: " + setting);
                    break;
            }
        } else {
            String value = args[2];
            switch (setting) {
                case "vote-percentage":
                    try {
                        double percentage = Double.parseDouble(value);
                        if (percentage < 0.1 || percentage > 1.0) {
                            sender.sendMessage("§cVote percentage must be between 0.1 and 1.0");
                            return true;
                        }
                        plugin.getConfigManager().setVotePercentage(world, percentage);
                        sender.sendMessage("§aVote percentage for §e" + WorldIdentity.key(world) + "§a set to §e" + (percentage * 100) + "%");
                    } catch (NumberFormatException e) {
                        sender.sendMessage("§cInvalid number: " + value);
                    }
                    break;
                default:
                    sender.sendMessage("§cSetting §e" + setting + "§c cannot be modified in-game");
                    break;
            }
        }

        return true;
    }

    private void sendHelpMessage(CommandSender sender) {
        sender.sendMessage(plugin.getMessageManager().getMessage("help.header"));
        sender.sendMessage(plugin.getMessageManager().getMessage("help.vote"));
        sender.sendMessage(plugin.getMessageManager().getMessage("help.unvote"));
        sender.sendMessage(plugin.getMessageManager().getMessage("help.status"));

        if (sender.hasPermission("vote2sleep.enable")) {
            sender.sendMessage(plugin.getMessageManager().getMessage("help.enable"));
        }

        if (sender.hasPermission("vote2sleep.disable")) {
            sender.sendMessage(plugin.getMessageManager().getMessage("help.disable"));
        }

        if (sender.hasPermission("vote2sleep.reload")) {
            sender.sendMessage(plugin.getMessageManager().getMessage("help.reload"));
        }

        if (sender.hasPermission("vote2sleep.stats")) {
            sender.sendMessage(plugin.getMessageManager().getMessage("help.stats"));
        }

        if (sender.hasPermission("vote2sleep.cancel")) {
            sender.sendMessage(plugin.getMessageManager().getMessage("help.cancel"));
        }

        if (sender.hasPermission("vote2sleep.force")) {
            sender.sendMessage(plugin.getMessageManager().getMessage("help.force"));
        }

        if (sender.hasPermission("vote2sleep.admin")) {
            sender.sendMessage(plugin.getMessageManager().getMessage("help.debug"));
            String langs = String.join("|", plugin.getMessageManager().getAvailableLanguages());
            sender.sendMessage("§e/sleep language <" + langs + "> §7- Change language");
        }

        sender.sendMessage(plugin.getMessageManager().getMessage("help.help"));
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                      @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            List<String> subCommands = new ArrayList<>(Arrays.asList("vote", "unvote", "status", "help"));

            if (sender.hasPermission("vote2sleep.enable")) {
                subCommands.add("enable");
            }
            if (sender.hasPermission("vote2sleep.disable")) {
                subCommands.add("disable");
            }
            if (sender.hasPermission("vote2sleep.reload")) {
                subCommands.add("reload");
            }
            if (sender.hasPermission("vote2sleep.stats")) {
                subCommands.add("stats");
            }
            if (sender.hasPermission("vote2sleep.cancel")) {
                subCommands.add("cancel");
            }
            if (sender.hasPermission("vote2sleep.force")) {
                subCommands.add("force");
            }
            if (sender.hasPermission("vote2sleep.config")) {
                subCommands.add("config");
            }
            if (sender.hasPermission("vote2sleep.admin")) {
                subCommands.add("debug");
                subCommands.add("language");
            }

            return subCommands.stream()
                    .filter(s -> s.toLowerCase().startsWith(args[0].toLowerCase()))
                    .collect(Collectors.toList());
        }

        String sub = args[0].toLowerCase();
        String prefix = args[1].toLowerCase();

        if (args.length == 2) {
            if (sub.equals("config") && sender.hasPermission("vote2sleep.config")) {
                return Stream.of("vote-percentage", "min-players", "max-players")
                        .filter(s -> s.startsWith(prefix))
                        .collect(Collectors.toList());
            }

            if ((sub.equals("language") || sub.equals("lang")) && sender.hasPermission("vote2sleep.admin")) {
                return plugin.getMessageManager().getAvailableLanguages().stream()
                        .filter(lang -> lang.toLowerCase().startsWith(prefix))
                        .collect(Collectors.toList());
            }

            if (sub.equals("debug") && sender.hasPermission("vote2sleep.admin")) {
                return Bukkit.getOnlinePlayers().stream()
                        .map(Player::getName)
                        .filter(name -> name.toLowerCase().startsWith(prefix))
                        .collect(Collectors.toList());
            }

            if (sub.equals("status")
                    || (sub.equals("enable") && sender.hasPermission("vote2sleep.enable"))
                    || (sub.equals("disable") && sender.hasPermission("vote2sleep.disable"))
                    || (sub.equals("cancel") && sender.hasPermission("vote2sleep.cancel"))
                    || (sub.equals("force") && sender.hasPermission("vote2sleep.force"))) {
                return Bukkit.getWorlds().stream()
                        .map(WorldIdentity::key)
                        .filter(key -> key.toLowerCase().startsWith(prefix))
                        .collect(Collectors.toList());
            }
        }

        return new ArrayList<>();
    }
}
