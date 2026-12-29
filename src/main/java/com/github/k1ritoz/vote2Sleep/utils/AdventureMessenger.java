package com.github.k1ritoz.vote2Sleep.utils;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.time.Duration;

/**
 * Paper/Purpur/Folia Adventure + MiniMessage implementation.
 * Only ever loaded by {@link TextMessenger} after confirming Adventure APIs exist on the classpath.
 */
final class AdventureMessenger {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final LegacyComponentSerializer LEGACY_SECTION = LegacyComponentSerializer.builder()
            .character(LegacyComponentSerializer.SECTION_CHAR)
            .hexColors()
            .useUnusualXRepeatedCharacterHexFormat()
            .build();

    private AdventureMessenger() {
    }

    static Component parse(String input) {
        String normalized = TextMessenger.convertLegacyToMiniMessage(input);
        return MINI_MESSAGE.deserialize(normalized);
    }

    static void sendMessage(CommandSender sender, String input) {
        sender.sendMessage(parse(input));
    }

    static void sendClickableMessage(CommandSender sender, String input, String command, String hoverText) {
        Component component = parse(input);
        if (command != null && !command.isBlank()) {
            component = component.clickEvent(ClickEvent.runCommand(command));
        }
        if (hoverText != null && !hoverText.isBlank()) {
            component = component.hoverEvent(HoverEvent.showText(parse(hoverText)));
        }
        sender.sendMessage(component);
    }

    static void sendActionBar(Player player, String input) {
        player.sendActionBar(parse(input));
    }

    static void sendTitle(Player player, String title, String subtitle, int fadeInTicks, int stayTicks, int fadeOutTicks) {
        Title.Times times = Title.Times.times(
                Duration.ofMillis(Math.max(0, fadeInTicks) * 50L),
                Duration.ofMillis(Math.max(0, stayTicks) * 50L),
                Duration.ofMillis(Math.max(0, fadeOutTicks) * 50L)
        );
        player.showTitle(Title.title(parse(title), parse(subtitle), times));
    }

    static String toLegacySection(String input) {
        return LEGACY_SECTION.serialize(parse(input));
    }
}
