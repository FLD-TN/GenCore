package com.dex.gencore.feature;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.profile.Stats;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.entity.ThrownPotion;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;

/** Kills and deaths (lifetime stats) and the potion cooldown (Pika: 2 minutes between potions). */
public final class StatsListener implements Listener {

    private static final Material[] POTIONS = {Material.POTION, Material.SPLASH_POTION, Material.LINGERING_POTION};

    private final GenCorePlugin plugin;

    public StatsListener(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        // duels (GenEvents) have their own stats
        if (victim.hasMetadata("genpvp-duel")) return;
        plugin.stats().add(victim.getUniqueId(), Stats.DEATHS, 1);
        Player killer = victim.getKiller();
        if (killer != null && !killer.equals(victim)) plugin.stats().add(killer.getUniqueId(), Stats.KILLS, 1);
    }

    private void cooldown(Player p) {
        int seconds = plugin.loadoutCfg().integer("potions.cooldown-seconds", 120);
        if (seconds <= 0) return;
        for (Material m : POTIONS) p.setCooldown(m, seconds * 20);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrink(PlayerItemConsumeEvent event) {
        if (event.getItem().getType() == Material.POTION) cooldown(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onThrow(ProjectileLaunchEvent event) {
        if (event.getEntity() instanceof ThrownPotion && event.getEntity().getShooter() instanceof Player p) cooldown(p);
    }
}
