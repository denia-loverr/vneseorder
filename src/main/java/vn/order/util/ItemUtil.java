package vn.order.util;

import vn.order.model.OrderCategory;
import vn.order.model.OrderRecord;
import vn.order.util.ItemSerializer;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.block.ShulkerBox;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class ItemUtil {

    private ItemUtil() {
    }

    public static String displayName(ItemStack item) {
        if (item == null) return "Unknown";
        ItemMeta meta = item.getItemMeta();
        if (meta != null && meta.hasDisplayName()) {
            return ChatColor.stripColor(meta.getDisplayName());
        }
        String raw = item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
        String[] parts = raw.split(" ");
        StringBuilder builder = new StringBuilder();
        for (String part : parts) {
            if (!builder.isEmpty()) builder.append(' ');
            builder.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return builder.toString();
    }

    public static List<String> enchantLines(ItemStack item) {
        List<String> lore = new ArrayList<>();
        if (item == null) return lore;
        for (Map.Entry<Enchantment, Integer> entry : item.getEnchantments().entrySet()) {
            lore.add("&7" + prettyEnchantment(entry.getKey()) + " " + roman(entry.getValue()));
        }
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof EnchantmentStorageMeta storageMeta) {
            for (Map.Entry<Enchantment, Integer> entry : storageMeta.getStoredEnchants().entrySet()) {
                lore.add("&7" + prettyEnchantment(entry.getKey()) + " " + roman(entry.getValue()));
            }
        }
        return lore;
    }

    public static String prettyEnchantment(Enchantment enchantment) {
        if (enchantment == null) return "Unknown";
        return prettyEnchantment(enchantment.getKey().getKey());
    }

    public static String prettyEnchantment(String value) {
        String[] parts = value.replace('-', '_').split("_");
        StringBuilder builder = new StringBuilder();
        for (String part : parts) {
            if (!builder.isEmpty()) builder.append(' ');
            builder.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1).toLowerCase(Locale.ROOT));
        }
        return builder.toString();
    }

    public static String roman(int number) {
        if (number <= 0) return String.valueOf(number);
        int[] values = {1000,900,500,400,100,90,50,40,10,9,5,4,1};
        String[] numerals = {"M","CM","D","CD","C","XC","L","XL","X","IX","V","IV","I"};
        StringBuilder out = new StringBuilder();
        int n = number;
        for (int i = 0; i < values.length; i++) {
            while (n >= values[i]) {
                n -= values[i];
                out.append(numerals[i]);
            }
        }
        return out.toString();
    }

    public static OrderCategory categoryOf(Material material) {
        String name = material.name();
        if (material.isBlock()) {
            return OrderCategory.BLOCKS;
        }
        if ((material.getMaxDurability() > 0 || name.endsWith("_AXE") || name.endsWith("_PICKAXE")
                || name.endsWith("_HOE") || name.endsWith("_SHOVEL"))
                && !name.endsWith("_SWORD") && !name.contains("BOW") && !name.contains("CROSSBOW")
                && !name.contains("TRIDENT") && !name.contains("MACE") && !name.contains("SHIELD")) {
            return OrderCategory.TOOLS;
        }
        if (name.contains("APPLE") || name.contains("BEEF") || name.contains("BREAD") || name.contains("PORK")
                || name.contains("CARROT") || name.contains("POTATO") || name.contains("FISH") || name.contains("COOKED")
                || name.contains("STEW") || name.contains("COOKIE") || name.contains("MELON") || name.contains("PUMPKIN_PIE")
                || name.contains("CHICKEN") || name.contains("MUTTON") || name.contains("RABBIT") || name.contains("KELP")) {
            return OrderCategory.FOOD;
        }
        if (name.contains("HELMET") || name.contains("CHESTPLATE") || name.contains("LEGGINGS") || name.contains("BOOTS")
                || name.contains("SWORD") || name.contains("BOW") || name.contains("CROSSBOW") || name.contains("TRIDENT")
                || name.contains("MACE") || name.contains("ARROW") || name.contains("SHIELD")) {
            return OrderCategory.COMBAT;
        }
        if (name.contains("POTION") || name.contains("BREWING") || name.contains("CAULDRON") || name.contains("TIPPED_ARROW")) {
            return OrderCategory.POTIONS;
        }
        if (name.contains("BOOK")) {
            return OrderCategory.BOOKS;
        }
        if (name.contains("INGOT") || name.contains("NUGGET") || name.contains("DUST") || name.contains("SEED")
                || name.contains("WART") || name.contains("EYE") || name.contains("SHARD") || name.contains("CRYSTAL")
                || name.contains("STRING") || name.contains("LEATHER") || name.contains("ROD") || name.contains("POWDER")
                || name.contains("MEMBRANE") || name.contains("GUNPOWDER") || name.contains("QUARTZ") || name.contains("GEM")) {
            return OrderCategory.INGREDIENTS;
        }
        return OrderCategory.UTILITIES;
    }

    public static boolean matchesOrder(ItemStack item, OrderRecord order) {
        if (item == null || item.getType() == Material.AIR || !item.getType().name().equalsIgnoreCase(order.materialKey())) return false;
        try {
            ItemStack required = ItemSerializer.deserialize(order.itemBase64());
            return item.isSimilar(required);
        } catch (Exception ignored) {
            return false;
        }
    }

    public static boolean hasExactEnchants(ItemStack candidate, ItemStack required) {
        if (candidate == null || required == null) return false;
        return enchantKey(candidate).equals(enchantKey(required));
    }

    public static String enchantKey(ItemStack item) {
        java.util.TreeMap<String, Integer> values = new java.util.TreeMap<>();
        if (item == null) return "";
        for (Map.Entry<Enchantment, Integer> entry : item.getEnchantments().entrySet()) {
            values.put(entry.getKey().getKey().getKey(), entry.getValue());
        }
        ItemMeta meta = item.getItemMeta();
        if (meta instanceof EnchantmentStorageMeta storageMeta) {
            for (Map.Entry<Enchantment, Integer> entry : storageMeta.getStoredEnchants().entrySet()) {
                values.put(entry.getKey().getKey().getKey(), entry.getValue());
            }
        }
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String,Integer> e : values.entrySet()) {
            if (!out.isEmpty()) out.append(';');
            out.append(e.getKey()).append('=').append(e.getValue());
        }
        return out.toString();
    }

    public static boolean isEnchantPickRequired(ItemStack item) {
        return item != null && !applicableEnchantments(item).isEmpty();
    }

    public static List<Enchantment> applicableEnchantments(ItemStack item) {
        List<Enchantment> out = new ArrayList<>();
        if (item == null) return out;
        for (Enchantment enchantment : Enchantment.values()) {
            try {
                if (enchantment != null && enchantment.canEnchantItem(item)) out.add(enchantment);
            } catch (Throwable ignored) {
            }
        }
        out.sort(java.util.Comparator.comparing(enchantment -> enchantment.getKey().getKey()));
        return out;
    }

    public static ItemStack withOnlyEnchants(ItemStack base, Map<Enchantment, Integer> selected) {
        ItemStack copy = base.clone();
        ItemMeta meta = copy.getItemMeta();
        if (meta != null) {
            for (Enchantment existing : new ArrayList<>(meta.getEnchants().keySet())) meta.removeEnchant(existing);
            copy.setItemMeta(meta);
        }
        for (Map.Entry<Enchantment,Integer> entry : selected.entrySet()) {
            if (entry.getValue() != null && entry.getValue() > 0) copy.addUnsafeEnchantment(entry.getKey(), entry.getValue());
        }
        return copy;
    }

    public static DeliveryExtraction extractDeliverable(List<ItemStack> inputs, OrderRecord order) {
        List<ItemStack> deliverables = new ArrayList<>();
        List<ItemStack> returns = new ArrayList<>();
        long remaining = order.totalAmount() - order.deliveredAmount();
        for (ItemStack input : inputs) {
            if (input == null || input.getType() == Material.AIR) continue;
            ExtractionResult result = extractFromStack(input, order, remaining);
            remaining -= result.deliveredAmount();
            if (result.deliveredAmount() > 0L) {
                for (ItemStack stack : result.deliverables()) {
                    if (stack.getAmount() > 0) deliverables.add(stack);
                }
            }
            if (result.returnItem() != null && result.returnItem().getType() != Material.AIR && result.returnItem().getAmount() > 0) {
                returns.add(result.returnItem());
            }
        }
        return new DeliveryExtraction(deliverables, returns);
    }

    private static ExtractionResult extractFromStack(ItemStack original, OrderRecord order, long remaining) {
        if (remaining <= 0L) {
            return new ExtractionResult(List.of(), original.clone(), 0L);
        }
        if (matchesOrder(singleAmount(original), order)) {
            int deliverAmount = (int) Math.min(remaining, original.getAmount());
            ItemStack delivered = original.clone();
            delivered.setAmount(deliverAmount);
            if (deliverAmount == original.getAmount()) {
                return new ExtractionResult(List.of(delivered), null, deliverAmount);
            }
            ItemStack leftover = original.clone();
            leftover.setAmount(original.getAmount() - deliverAmount);
            return new ExtractionResult(List.of(delivered), leftover, deliverAmount);
        }
        ItemMeta meta = original.getItemMeta();
        if (meta instanceof BlockStateMeta blockStateMeta && blockStateMeta.getBlockState() instanceof ShulkerBox shulkerBox) {
            ItemStack shulkerReturn = original.clone();
            BlockStateMeta returnMeta = (BlockStateMeta) shulkerReturn.getItemMeta();
            ShulkerBox returnBox = (ShulkerBox) returnMeta.getBlockState();
            List<ItemStack> deliverables = new ArrayList<>();
            long deliveredAmount = 0L;
            for (int i = 0; i < shulkerBox.getInventory().getSize(); i++) {
                ItemStack nested = shulkerBox.getInventory().getItem(i);
                if (nested == null || nested.getType() == Material.AIR) continue;
                ExtractionResult nestedResult = extractFromStack(nested.clone(), order, remaining - deliveredAmount);
                deliveredAmount += nestedResult.deliveredAmount();
                deliverables.addAll(nestedResult.deliverables());
                returnBox.getInventory().setItem(i, nestedResult.returnItem());
            }
            returnMeta.setBlockState(returnBox);
            shulkerReturn.setItemMeta(returnMeta);
            return new ExtractionResult(deliverables, shulkerReturn, deliveredAmount);
        }
        return new ExtractionResult(List.of(), original.clone(), 0L);
    }

    private static ItemStack singleAmount(ItemStack item) {
        ItemStack copy = item.clone();
        copy.setAmount(1);
        return copy;
    }
    public record DeliveryExtraction(List<ItemStack> deliverables, List<ItemStack> returns) {
        public long totalAmount() {
            return deliverables.stream().mapToLong(ItemStack::getAmount).sum();
        }
    }

    private record ExtractionResult(List<ItemStack> deliverables, ItemStack returnItem, long deliveredAmount) {
    }
}
