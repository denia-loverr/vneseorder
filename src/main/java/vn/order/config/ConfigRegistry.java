package vn.order.config;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.Material;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class ConfigRegistry {

    private static final List<String> RESOURCE_PATHS = List.of(
            "config.yml",
            "database.yml",
            "sounds.yml",
            "prices.yml",
            "message/message_en.yml",
            "message/message_vi.yml",
            "guis/en/orders-main.yml",
            "guis/en/your-orders.yml",
            "guis/en/new-order.yml",
            "guis/en/select-item.yml",
            "guis/en/edit-order.yml",
            "guis/en/collect-items.yml",
            "guis/en/deliver-items.yml",
            "guis/en/confirm-delivery.yml",
            "guis/en/cancel-order-confirm.yml",
            "guis/en/confirm-sell.yml",
            "guis/en/pick-enchants.yml",
            "guis/vi/orders-main.yml",
            "guis/vi/your-orders.yml",
            "guis/vi/new-order.yml",
            "guis/vi/select-item.yml",
            "guis/vi/edit-order.yml",
            "guis/vi/collect-items.yml",
            "guis/vi/deliver-items.yml",
            "guis/vi/confirm-delivery.yml",
            "guis/vi/cancel-order-confirm.yml",
            "guis/vi/confirm-sell.yml",
            "guis/vi/pick-enchants.yml"
    );

    private final JavaPlugin plugin;
    private final Map<String, YamlConfiguration> cache = new java.util.concurrent.ConcurrentHashMap<>();

    public ConfigRegistry(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void loadAll() {
        for (String path : RESOURCE_PATHS) {
            load(path);
        }
    }

    public YamlConfiguration get(String path) {
        return Objects.requireNonNull(cache.get(path), "Missing config: " + path);
    }

    public void load(String path) {
        File file = new File(plugin.getDataFolder(), path);
        if (!file.exists()) {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            plugin.saveResource(path, false);
        }
        YamlConfiguration current = YamlConfiguration.loadConfiguration(file);
        try (InputStreamReader reader = new InputStreamReader(Objects.requireNonNull(plugin.getResource(path)), StandardCharsets.UTF_8)) {
            YamlConfiguration defaults = YamlConfiguration.loadConfiguration(reader);
            boolean changed = false;
            for (String key : defaults.getKeys(true)) {
                if (!current.contains(key)) {
                    current.set(key, defaults.get(key));
                    changed = true;
                }
            }
            if (changed) {
                current.save(file);
            }
            if ("prices.yml".equals(path)) {
                importMissingVanillaItems(current, file);
            }
            cache.put(path, current);
        } catch (IOException ex) {
            throw new IllegalStateException("Unable to load config " + path, ex);
        }
    }

    private void importMissingVanillaItems(YamlConfiguration configuration, File file) throws IOException {
        double defaultPrice = configuration.getDouble("prices.default", 1.0D);
        if (defaultPrice <= 0D) {
            defaultPrice = 1.0D;
        }

        List<String> priceKeys = new ArrayList<>(configuration.getStringList("prices"));
        Set<String> usedKeys = new HashSet<>(priceKeys);
        Set<Material> configuredMaterials = EnumSet.noneOf(Material.class);
        int nextItemId = 0;

        for (String key : priceKeys) {
            if (key != null && key.startsWith("item_")) {
                try {
                    nextItemId = Math.max(nextItemId, Integer.parseInt(key.substring("item_".length())) + 1);
                } catch (NumberFormatException ignored) {
                }
            }

            String typeName = configuration.getString(key + ".item.type", configuration.getString(key + ".item.id"));
            if (typeName != null && typeName.startsWith("minecraft:")) {
                typeName = typeName.substring("minecraft:".length());
            }
            Material material = typeName == null ? null : Material.matchMaterial(typeName);
            if (material != null) {
                configuredMaterials.add(material);
            }
        }

        int imported = 0;
        for (Material material : Material.values()) {
            if (!material.isItem() || material.isAir() || configuredMaterials.contains(material)) {
                continue;
            }

            String key;
            do {
                key = "item_" + nextItemId++;
            } while (usedKeys.contains(key));

            priceKeys.add(key);
            usedKeys.add(key);
            configuredMaterials.add(material);
            configuration.set(key + ".item.type", material.name());
            configuration.set(key + ".price", defaultPrice);
            configuration.set(key + ".aliases", new ArrayList<String>());
            configuration.set(key + ".category", "UNSET");
            imported++;
        }

        if (imported > 0) {
            configuration.set("prices", priceKeys);
            configuration.save(file);
            plugin.getLogger().info("Imported " + imported + " missing vanilla item order price entries into prices.yml.");
        }
    }

    public Lang messages() {
        String locale = get("config.yml").getString("language", "en");
        return new Lang(get("message/message_" + locale + ".yml"));
    }

    public YamlConfiguration gui(String name) {
        String locale = get("config.yml").getString("language", "en");
        return get("guis/" + locale + "/" + name + ".yml");
    }

    public YamlConfiguration sounds() {
        return get("sounds.yml");
    }

    public record Lang(YamlConfiguration config) {
        public String get(String path) {
            Object value = config.get(path);
            return value == null ? path : String.valueOf(value);
        }

        public List<String> getStringList(String path) {
            return config.getStringList(path);
        }
    }
}
