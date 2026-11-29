package com.dex.gencore.listener;

import com.dex.gencore.GenCorePlugin;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

import java.util.List;

/** Per-world rules (owner 29/11/2026): no hunger in the {@code worlds.no-hunger} worlds. */
public final class WorldRulesListener implements Listener {

    private final GenCorePlugin plugin;

    public WorldRulesListener(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    private boolean listed(String path, List<String> def, World w) {
        if (w == null) return false;
        List<String> worlds = plugin.cfg().list(path);
        if (worlds.isEmpty() && !plugin.cfg().has(path)) worlds = def;
        for (String n : worlds) if (n.equalsIgnoreCase(w.getName())) return true;
        return false;
    }

    private boolean noHunger(World w) {
        return listed("worlds.no-hunger", List.of("Main", "Outpost2", "Treasure"), w);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFood(FoodLevelChangeEvent event) {
        if (!(event.getEntity() instanceof Player p) || !noHunger(p.getWorld())) return;
        if (event.getFoodLevel() < p.getFoodLevel()) event.setCancelled(true);
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent event) {
        fill(event.getPlayer());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        fill(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawnFill(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        plugin.getServer().getScheduler().runTask(plugin, () -> fill(p));
    }

    private void fill(Player p) {
        if (!p.isOnline() || !noHunger(p.getWorld())) return;
        p.setFoodLevel(20);
        p.setSaturation(Math.max(p.getSaturation(), 5f));
    }
}
