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

/** Kills and deaths (lifetime stats). Potion cooldowns are GenCombat's. */
public final class StatsListener implements Listener {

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

}
