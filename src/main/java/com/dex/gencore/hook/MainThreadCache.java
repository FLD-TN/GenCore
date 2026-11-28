package com.dex.gencore.hook;

import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;

/**
 * PlaceholderAPI values computed on the main thread only. TAB (and other plugins) ask for placeholders from their
 * own threads while the main thread changes the plugins' maps; asked off the main thread, the last value is returned
 * and the placeholder is computed again on the main thread within a second.
 */
public final class MainThreadCache {

    private final BiFunction<OfflinePlayer, String, String> compute;
    private final Map<String, String> values = new ConcurrentHashMap<>();
    private final Set<String> wanted = ConcurrentHashMap.newKeySet();
    private final BukkitTask task;

    public MainThreadCache(Plugin plugin, BiFunction<OfflinePlayer, String, String> compute) {
        this(plugin, compute, 20L);
    }

    /** {@code periodTicks}: how often the asked values are computed again (live scoreboards: a few ticks). */
    public MainThreadCache(Plugin plugin, BiFunction<OfflinePlayer, String, String> compute, long periodTicks) {
        this.compute = compute;
        long period = Math.max(1L, periodTicks);
        this.task = Bukkit.getScheduler().runTaskTimer(plugin, this::refresh, period, period);
    }

    private static String key(OfflinePlayer p, String params) {
        return (p == null ? "-" : p.getUniqueId().toString()) + "|" + params;
    }

    public String get(OfflinePlayer p, String params) {
        String key = key(p, params);
        if (Bukkit.isPrimaryThread()) {
            String v = compute.apply(p, params);
            if (v == null) values.remove(key);
            else values.put(key, v);
            return v;
        }
        wanted.add(key);
        return values.getOrDefault(key, "");
    }

    private void refresh() {
        for (String key : Set.copyOf(wanted)) {
            int bar = key.indexOf('|');
            String who = key.substring(0, bar);
            String params = key.substring(bar + 1);
            OfflinePlayer p = null;
            if (!who.equals("-")) {
                p = Bukkit.getPlayer(UUID.fromString(who));
                if (p == null) {
                    // offline: not asked any more
                    wanted.remove(key);
                    values.remove(key);
                    continue;
                }
            }
            try {
                String v = compute.apply(p, params);
                if (v == null) values.remove(key);
                else values.put(key, v);
            } catch (RuntimeException ignored) {
                // keep the old value
            }
        }
    }

    public void stop() {
        task.cancel();
        values.clear();
        wanted.clear();
    }
}
