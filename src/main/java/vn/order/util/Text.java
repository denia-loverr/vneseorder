package vn.order.util;

import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Text {

    private static final Pattern HEX_PATTERN = Pattern.compile("&#([A-Fa-f0-9]{6})");
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacySection();

    private Text() {
    }

    public static String color(String input) {
        if (input == null) {
            return "";
        }
        Matcher matcher = HEX_PATTERN.matcher(input);
        StringBuilder builder = new StringBuilder();
        while (matcher.find()) {
            String hex = matcher.group(1);
            matcher.appendReplacement(builder, ChatColor.COLOR_CHAR + "x"
                    + ChatColor.COLOR_CHAR + hex.charAt(0)
                    + ChatColor.COLOR_CHAR + hex.charAt(1)
                    + ChatColor.COLOR_CHAR + hex.charAt(2)
                    + ChatColor.COLOR_CHAR + hex.charAt(3)
                    + ChatColor.COLOR_CHAR + hex.charAt(4)
                    + ChatColor.COLOR_CHAR + hex.charAt(5));
        }
        matcher.appendTail(builder);
        return ChatColor.translateAlternateColorCodes('&', builder.toString());
    }

    public static Component component(String input) {
        return LEGACY.deserialize(color(input));
    }

    public static List<String> color(List<String> input) {
        List<String> out = new ArrayList<>();
        if (input == null) {
            return out;
        }
        for (String line : input) {
            out.add(color(line));
        }
        return out;
    }

    public static void send(CommandSender sender, String input) {
        if (sender == null || isEffectivelyEmpty(input)) {
            return;
        }
        var msg=component(input);
        sender.sendMessage(msg);
        if(sender instanceof org.bukkit.entity.Player p)p.sendActionBar(msg);
    }

    public static boolean isEffectivelyEmpty(String input) {
        if (input == null) {
            return true;
        }
        String trimmed = input.trim();
        return trimmed.isEmpty() || trimmed.equals("\"\"") || trimmed.equals("''") || trimmed.equals("[]");
    }

    public static ItemStack item(ItemStack stack, String name, List<String> lore) {
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return stack;
        }
        var italic=net.kyori.adventure.text.format.TextDecoration.ITALIC;
        meta.displayName(component(name).decoration(italic,false));
        meta.lore(lore.stream().map(line->component(line).decoration(italic,false)).toList());
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
        stack.setItemMeta(meta);
        return stack;
    }
}
