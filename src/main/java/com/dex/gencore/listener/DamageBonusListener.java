package com.dex.gencore.listener;

import com.dex.gencore.GenCorePlugin;
import com.dex.gencore.api.GenMenuApi;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

/**
 * Every % damage bonus of the other plugins ({@link GenMenuApi#addDamageBonus}: outposts, set boosts) added up once
 * a hit and capped (owner 22/11/2026: together, at most 30%).
 */
public final class DamageBonusListener implements Listener {

    private final GenCorePlugin plugin;

    public DamageBonusListener(GenCorePlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (GenMenuApi.damageBonuses().isEmpty() || !(event.getEntity() instanceof LivingEntity victim)) return;
        Player attacker = event.getDamager() instanceof Player p ? p
                : event.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Player p2 ? p2 : null;
        double dealt = 0;
        double taken = 0;
        for (GenMenuApi.DamageBonus b : GenMenuApi.damageBonuses()) {
            if (attacker != null) dealt += b.dealt(attacker, victim);
            if (victim instanceof Player vp && attacker != null) taken += b.taken(vp, attacker);
        }
        dealt = Math.max(0, Math.min(plugin.cfg().num("damage-bonus.max-dealt", 30), dealt));
        taken = Math.max(0, Math.min(plugin.cfg().num("damage-bonus.max-taken", 30), taken));
        double mult = 1 + dealt / 100.0 - taken / 100.0;
        if (mult != 1) event.setDamage(event.getDamage() * Math.max(0, mult));
    }
}
