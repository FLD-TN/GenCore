package com.dex.gencore.season;

import com.dex.gencore.GenCorePlugin;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.util.UUID;

/**
 * After the base world was restored from its template, players keep their saved position (player data is kept),
 * which points at the old map: on their first join after the restore, players in the base world go to spawn
 * ({@code weekly-reset.spawn-command}, or the world spawn without Essentials).
 */
public final class RestoreSpawn implements Listener {

    static final String SEEN = "restore-seen";

    private final GenCorePlugin plugin;
    private final long restoredAt;

    public RestoreSpawn(GenCorePlugin plugin, long restoredAt) {
        this.plugin = plugin;
        this.restoredAt = restoredAt;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        if (restoredAt <= 0 || !plugin.cfg().bool("weekly-reset.spawn-after-restore", true)) return;
        Player p = event.getPlayer();
        UUID u = p.getUniqueId();
        if (plugin.profiles().getLong(u, SEEN, 0) >= restoredAt) return;
        plugin.profiles().set(u, SEEN, restoredAt);
        if (!p.getWorld().getName().equalsIgnoreCase(plugin.settings().baseWorld())) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) toSpawn(p);
        }, 2L);
    }

    private void toSpawn(Player p) {
        String cmd = plugin.cfg().str("weekly-reset.spawn-command", "spawn %player%").trim();
        if (cmd.startsWith("/")) cmd = cmd.substring(1);
        if (!cmd.isEmpty() && Bukkit.getPluginManager().isPluginEnabled("Essentials")) {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd.replace("%player%", p.getName()));
            return;
        }
        World w = Bukkit.getWorld(plugin.settings().baseWorld());
        if (w != null) p.teleport(w.getSpawnLocation());
    }
}
