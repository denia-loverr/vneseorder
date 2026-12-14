package vn.order.service;

import vn.order.OrderPlugin;
import org.bukkit.Sound;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class SoundService {

    private final OrderPlugin plugin;
    private final Map<UUID, String> lastSoundKey = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastSoundAt = new ConcurrentHashMap<>();

    public SoundService(OrderPlugin plugin) {
        this.plugin = plugin;
    }

    public void play(Player player, String path) {
        long now = System.currentTimeMillis();
        UUID uniqueId = player.getUniqueId();
        String previousKey = lastSoundKey.get(uniqueId);
        Long previousAt = lastSoundAt.get(uniqueId);
        boolean bypass = path.equals("button-click") || path.equals("page-turn") || path.equals("refresh");
        long repeatCooldownMs = plugin.getConfigRegistry().get("config.yml").getLong("sound.repeat-cooldown-ms", 180L);
        if (!bypass && path.equals(previousKey) && previousAt != null && (now - previousAt) <= repeatCooldownMs) {
            return;
        }

        YamlConfiguration sounds = plugin.getConfigRegistry().sounds();
        String name = sounds.getString(path + ".sound", "UI_BUTTON_CLICK");
        float volume = (float) sounds.getDouble(path + ".volume", 1.0D);
        float pitch = (float) sounds.getDouble(path + ".pitch", 1.0D);
        try {
            Sound sound = Sound.valueOf(name.toUpperCase(Locale.ROOT).replace('.', '_'));
            player.playSound(player.getLocation(), sound, volume, pitch);
            lastSoundKey.put(uniqueId, path);
            lastSoundAt.put(uniqueId, now);
        } catch (IllegalArgumentException ignored) {
        }
    }
}
