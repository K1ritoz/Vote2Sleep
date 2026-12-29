package com.github.k1ritoz.vote2Sleep.listeners;

import com.github.k1ritoz.vote2Sleep.Vote2Sleep;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.weather.ThunderChangeEvent;
import org.bukkit.event.weather.WeatherChangeEvent;

public class WeatherChangeListener implements Listener {

    private final Vote2Sleep plugin;

    public WeatherChangeListener(Vote2Sleep plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onWeatherChange(WeatherChangeEvent event) {
        if (event.isCancelled() || event.toWeatherState()) {
            return;
        }

        World world = event.getWorld();
        if (!plugin.getConfigManager().isWorldEnabled(world)) {
            return;
        }

        // Weather is clearing; if it's not thundering either, sky will be completely clear
        if (!world.isThundering()) {
            handleWeatherClear(world);
        }
    }

    @EventHandler
    public void onThunderChange(ThunderChangeEvent event) {
        if (event.isCancelled() || event.toThunderState()) {
            return;
        }

        World world = event.getWorld();
        if (!plugin.getConfigManager().isWorldEnabled(world)) {
            return;
        }

        // Thunder is stopping; if it's not raining either, sky will be completely clear
        if (!world.hasStorm()) {
            handleWeatherClear(world);
        }
    }

    private void handleWeatherClear(World world) {
        boolean isNight = world.getTime() >= 12542 && world.getTime() <= 23459;

        // If it's daytime and there are active storm votes, cancel them when weather clears
        if (!isNight && plugin.getVoteManager().getCurrentVotes(world) > 0) {
            plugin.getVoteManager().clearVotes(world);
            plugin.getMessageManager().sendWorldMessage(world, "weather-cleared-votes-cancelled");
        }
    }
}
