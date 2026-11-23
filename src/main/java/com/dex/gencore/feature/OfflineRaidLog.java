package com.dex.gencore.feature;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * "While you were offline" (Pika, owner 23/11/2026): what raiders did to a player who was offline (generators taken
 * or shattered, cube cores of the clan broken) is kept as finished chat lines and shown, under a header, a moment
 * after the next join. Kept in {@code data/offline-raids.yml} (written at most every few seconds and at shutdown).
 */
public final class OfflineRaidLog implements Listener {

    /** Lines kept per player; older ones are counted in the "and N more" line. */
    private static final int KEEP = 40;

    private final GenCorePlugin plugin;
    private final Map<UUID, List<String>> lines = new HashMap<>();
    private final Map<UUID, Integer> dropped = new HashMap<>();
    private boolean dirty;

    public OfflineRaidLog(GenCorePlugin plugin) {
        this.plugin = plugin;
        load();
        Bukkit.getScheduler().runTaskTimer(plugin, this::saveIfDirty, 100L, 100L);
    }

    private File file() {
        return new File(plugin.getDataFolder(), "data/offline-raids.yml");
    }

    /** Records a message (messages.yml key, placeholders filled now) for a player who is offline. */
    public void add(UUID player, String key, Object... placeholders) {
        if (player == null || Bukkit.getPlayer(player) != null) return;
        String line = plugin.messages().text(key, placeholders);
        if (line.isBlank()) return;
        List<String> list = lines.computeIfAbsent(player, k -> new ArrayList<>());
        list.add(line);
        if (list.size() > KEEP) {
            list.remove(0);
            dropped.merge(player, 1, Integer::sum);
        }
        dirty = true;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        if (!lines.containsKey(id)) return;
        // after the join messages / MOTD, like Pika
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Player p = Bukkit.getPlayer(id);
            if (p == null) return;
            List<String> list = lines.remove(id);
            int more = dropped.getOrDefault(id, 0);
            dropped.remove(id);
            if (list == null || list.isEmpty()) return;
            dirty = true;
            send(p, plugin.messages().text("offline-raid-header"));
            for (String l : list) send(p, l);
            if (more > 0) send(p, plugin.messages().text("offline-raid-more", "count", more));
            plugin.sounds().error(p);
        }, 40L);
    }

    private static void send(Player p, String text) {
        if (text == null || text.isBlank()) return;
        for (String l : text.split("\n")) p.sendMessage(Text.color(l));
    }

    /** Map reset / end of season: the old raids no longer matter. */
    public void clear() {
        lines.clear();
        dropped.clear();
        dirty = true;
        saveIfDirty();
    }

    private void saveIfDirty() {
        if (dirty) save();
    }

    public void save() {
        dirty = false;
        YamlConfiguration y = new YamlConfiguration();
        for (var e : lines.entrySet()) {
            y.set(e.getKey() + ".lines", e.getValue());
            Integer more = dropped.get(e.getKey());
            if (more != null && more > 0) y.set(e.getKey() + ".more", more);
        }
        try {
            file().getParentFile().mkdirs();
            y.save(file());
        } catch (Exception ex) {
            plugin.getLogger().warning("Could not save offline-raids.yml: " + ex.getMessage());
        }
    }

    private void load() {
        File f = file();
        if (!f.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        for (String k : y.getKeys(false)) {
            try {
                UUID id = UUID.fromString(k);
                List<String> l = new ArrayList<>(y.getStringList(k + ".lines"));
                if (!l.isEmpty()) lines.put(id, l);
                int more = y.getInt(k + ".more", 0);
                if (more > 0) dropped.put(id, more);
            } catch (IllegalArgumentException ignored) {
                // not a player id
            }
        }
    }
}
